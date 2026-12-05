package com.cardsense.app.ui.transactions

import android.content.Context
import android.net.Uri
import com.cardsense.app.R
import com.cardsense.core.calc.SpendingRules
import com.cardsense.core.export.Cell
import com.cardsense.core.export.TableExport
import com.cardsense.core.model.Money
import com.cardsense.core.model.TransactionStatus
import com.cardsense.core.model.TransactionType
import com.cardsense.core.time.PeriodCalculator
import com.cardsense.data.repo.CardRepository
import com.cardsense.data.repo.CategoryRepository
import com.cardsense.data.repo.TransactionRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton

enum class ExportFormat(val mime: String, val extension: String) {
    XLSX("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "xlsx"),
    CSV("text/csv", "csv"),
}

/**
 * Writes every transaction to a file the user picked (Storage Access Framework):
 * nothing is shared, the file goes only where the user saves it.
 */
@Singleton
class TransactionExporter @Inject constructor(
    @ApplicationContext private val context: Context,
    private val transactions: TransactionRepository,
    private val cards: CardRepository,
    private val categories: CategoryRepository,
    private val periods: PeriodCalculator,
) {
    /** Returns the number of rows written. */
    suspend fun export(uri: Uri, format: ExportFormat): Int = withContext(Dispatchers.IO) {
        val res = context.resources
        val arabic = res.configuration.locales[0].language == "ar"
        val cardMap = cards.observeCards().first().associateBy { it.id }
        val catMap = categories.observeAll().first().associateBy { it.id }
        val txns = transactions.all()
        val dateFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd")
        val timeFmt = DateTimeFormatter.ofPattern("HH:mm")

        val header = listOf(
            R.string.export_col_date, R.string.export_col_time, R.string.export_col_merchant, R.string.export_col_type,
            R.string.export_col_category, R.string.export_col_card, R.string.export_col_amount, R.string.export_col_currency,
            R.string.export_col_amount_egp, R.string.export_col_counted, R.string.export_col_status, R.string.export_col_note,
        ).map { res.getString(it) }

        val rows = txns.map { t ->
            val local = t.occurredAt.atZone(periods.zone)
            val card = t.cardId?.let { cardMap[it] }
            val cat = t.categoryId?.let { catMap[it] }
            listOf(
                Cell.Text(dateFmt.format(local)),
                Cell.Text(timeFmt.format(local)),
                Cell.Text(t.merchantDisplay),
                Cell.Text(res.getString(typeRes(t.type))),
                cat?.let { Cell.Text(if (arabic && it.nameAr.isNotBlank()) it.nameAr else it.nameEn) } ?: Cell.Empty,
                card?.let { Cell.Text("${it.nickname} ••${it.last4.value}") } ?: Cell.Empty,
                Cell.Number(major(t.amount.minor, t.amount.currency)),
                Cell.Text(t.amount.currency),
                t.amountBaseMinor?.let { Cell.Number(major(it, "EGP")) } ?: Cell.Empty,
                Cell.Number(major(SpendingRules.contributionMinor(t), "EGP")),
                Cell.Text(res.getString(statusRes(t.status, t.excluded))),
                t.note?.let { Cell.Text(it) } ?: Cell.Empty,
            )
        }
        val bytes = when (format) {
            ExportFormat.CSV -> TableExport.csv(header, rows)
            ExportFormat.XLSX -> TableExport.xlsx(res.getString(R.string.tab_transactions), header, rows, rightToLeft = arabic)
        }
        context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) }
            ?: error("Could not open the file")
        rows.size
    }

    private fun major(minor: Long, currency: String): Double = Money(minor, currency).toMajor().toDouble()

    private fun typeRes(type: TransactionType): Int = when (type) {
        TransactionType.PURCHASE -> R.string.type_purchase
        TransactionType.ONLINE_PURCHASE -> R.string.type_online
        TransactionType.ATM_WITHDRAWAL -> R.string.type_atm
        TransactionType.REFUND -> R.string.type_refund
        TransactionType.REVERSAL -> R.string.type_reversal
        TransactionType.FEE -> R.string.type_fee
        TransactionType.TRANSFER_OUT -> R.string.type_transfer_out
        TransactionType.TRANSFER_IN -> R.string.type_transfer_in
        TransactionType.TRANSFER_OWN -> R.string.type_transfer_own
    }

    private fun statusRes(status: TransactionStatus, excluded: Boolean): Int = when {
        excluded -> R.string.status_excluded
        status == TransactionStatus.DECLINED -> R.string.status_declined
        status == TransactionStatus.REVERSED -> R.string.status_reversed
        status == TransactionStatus.PENDING_REVIEW -> R.string.status_review
        else -> R.string.status_ok
    }
}
