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
        CategoryEntity::class, TransactionEntity::class, MerchantRuleEntity::class,
        BudgetEntity::class, AlertStateEntity::class,
    ],
    version = 3,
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
