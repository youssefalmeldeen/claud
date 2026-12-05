package com.cardsense.data.db

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        BankEntity::class, CardEntity::class, ParseTemplateEntity::class, RawSmsEntity::class,
        CategoryEntity::class, TransactionEntity::class, MerchantRuleEntity::class, CardStatementEntity::class, IncomeSourceEntity::class,
        BudgetEntity::class, AlertStateEntity::class,
    ],
    version = 4,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class CardSenseDatabase : RoomDatabase() {
    abstract fun bankDao(): BankDao
    abstract fun cardDao(): CardDao
    abstract fun transactionDao(): TransactionDao
    abstract fun categoryDao(): CategoryDao
    abstract fun budgetDao(): BudgetDao
    abstract fun alertStateDao(): AlertStateDao
    abstract fun parseTemplateDao(): ParseTemplateDao
    abstract fun rawSmsDao(): RawSmsDao
    abstract fun merchantRuleDao(): MerchantRuleDao
    abstract fun statementDao(): StatementDao
    abstract fun incomeSourceDao(): IncomeSourceDao
    abstract fun backupDao(): BackupDao

    companion object {
        const val NAME = "cardsense.db"
    }
}

/** v1 -> v2: cards can be bank accounts; cards created from SMS are flagged; Transfers category. */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE cards ADD COLUMN kind TEXT NOT NULL DEFAULT 'CARD'")
        db.execSQL("ALTER TABLE cards ADD COLUMN autoAdded INTEGER NOT NULL DEFAULT 0")
        db.execSQL(
            "INSERT OR IGNORE INTO categories (id, nameEn, nameAr, colorArgb, builtin) " +
                "VALUES ('transfers', 'Transfers', 'تحويلات', ${0xFF8FA8FFL}, 1)"
        )
    }
}

/** v2 -> v3: InstaPay category, "Other bank" for cards found in unknown-bank SMS. Data only. */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "INSERT OR IGNORE INTO categories (id, nameEn, nameAr, colorArgb, builtin) " +
                "VALUES ('instapay', 'InstaPay', 'إنستاباي', ${0xFF7C5CFFL}, 1)"
        )
        db.execSQL(
            "INSERT OR IGNORE INTO banks (id, nameEn, nameAr, senderIds, enabled) " +
                "VALUES ('other', 'Other bank', 'بنك آخر', '', 1)"
        )
        // Before v3 only the instant-transfer (InstaPay) format carried a bank reference
        // number, so these rows are exactly the InstaPay sends recorded so far.
        db.execSQL(
            "UPDATE transactions SET categoryId = 'instapay' " +
                "WHERE dedupeKey LIKE 'ref:%' AND type = 'TRANSFER_OUT' AND categoryId = 'transfers'"
        )
    }
}

/** v3 -> v4: credit-card statements, income sources, "income" category. */
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `card_statements` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`cardId` INTEGER NOT NULL, `currency` TEXT NOT NULL, `totalMinor` INTEGER NOT NULL, `minDueMinor` INTEGER NOT NULL, " +
                "`dueEpochDay` INTEGER NOT NULL, `issuedAt` INTEGER NOT NULL, `paidMinor` INTEGER NOT NULL, `remindedMask` INTEGER NOT NULL, " +
                "FOREIGN KEY(`cardId`) REFERENCES `cards`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
        )
        db.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_card_statements_cardId_dueEpochDay` ON `card_statements` (`cardId`, `dueEpochDay`)"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `income_sources` (`key` TEXT NOT NULL, `label` TEXT NOT NULL, " +
                "`amountMinor` INTEGER, `isSalary` INTEGER NOT NULL, PRIMARY KEY(`key`))"
        )
        db.execSQL(
            "INSERT OR IGNORE INTO categories (id, nameEn, nameAr, colorArgb, builtin) " +
                "VALUES ('income', 'Income', 'دخل', ${0xFF2BD99FL}, 1)"
        )
    }
}

class Converters {
    // Sender IDs never contain newlines, so a newline-joined string is unambiguous.
    @TypeConverter
    fun fromList(list: List<String>): String = list.joinToString("\n")

    @TypeConverter
    fun toList(value: String): List<String> = if (value.isEmpty()) emptyList() else value.split("\n")
}

/** Seeds the banks and default categories when the DB is first created. */
object SeedCallback : RoomDatabase.Callback() {
    override fun onCreate(db: SupportSQLiteDatabase) {
        SeedData.banks.forEach { b ->
            db.insert("banks", SQLiteDatabase.CONFLICT_IGNORE, ContentValues().apply {
                put("id", b.id)
                put("nameEn", b.nameEn)
                put("nameAr", b.nameAr)
                put("senderIds", "")
                put("enabled", 1)
            })
        }
        SeedData.categories.forEach { c ->
            db.insert("categories", SQLiteDatabase.CONFLICT_IGNORE, ContentValues().apply {
                put("id", c.id)
                put("nameEn", c.nameEn)
                put("nameAr", c.nameAr)
                put("colorArgb", c.colorArgb)
                put("builtin", 1)
            })
        }
    }
}
