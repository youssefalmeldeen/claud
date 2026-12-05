package com.cardsense.app.ui.transactions

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.IconButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import com.cardsense.app.ui.common.ReviewBanner
import com.cardsense.core.model.TransactionSource
import com.cardsense.core.parse.ParseOutcome
import com.cardsense.data.sms.IngestResult
import com.cardsense.data.sms.SmsIngestor
import kotlinx.coroutines.launch
import java.time.Instant
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.cardsense.app.R
import com.cardsense.app.ui.common.EmptyState
import com.cardsense.app.ui.common.TransactionItem
import com.cardsense.app.ui.common.TransactionRow
import com.cardsense.app.ui.common.rememberDateFormatter
import com.cardsense.app.ui.common.rememberMoneyFormatter
import com.cardsense.app.ui.common.toItem
import com.cardsense.core.time.PeriodCalculator
import com.cardsense.data.repo.CardRepository
import com.cardsense.data.repo.TransactionRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate
import javax.inject.Inject

data class DayGroup(val date: LocalDate, val items: List<TransactionItem>)

data class TransactionsUiState(
    val loading: Boolean = true,
    val groups: List<DayGroup> = emptyList(),
    val query: String = "",
    val pendingReview: Int = 0,
)

@HiltViewModel
class TransactionsViewModel @Inject constructor(
    transactions: TransactionRepository,
    cards: CardRepository,
    periods: PeriodCalculator,
    private val ingestor: SmsIngestor,
    private val exporter: TransactionExporter,
) : ViewModel() {

    private val query = MutableStateFlow("")

    // Prototype: latest 500. Phase 3 adds paging, filters, edit and export.
    val state: StateFlow<TransactionsUiState> = combine(
        transactions.observeRecent(500),
        cards.observeCards(),
        query,
    ) { txns, cardList, q ->
        val cardMap = cardList.associateBy { it.id }
        val needle = q.trim()
        val matching = txns.filter {
            needle.isEmpty() ||
                it.merchantDisplay.contains(needle, ignoreCase = true) ||
                it.note?.contains(needle, ignoreCase = true) == true
        }
        TransactionsUiState(
            loading = false,
            query = q,
            groups = matching.groupBy { periods.localDate(it.occurredAt) }
                .map { (date, list) -> DayGroup(date, list.map { it.toItem(cardMap) }) },
        )
    }.combine(transactions.observePendingCount()) { s, n -> s.copy(pendingReview = n) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TransactionsUiState())

    fun onQuery(text: String) {
        query.value = text
    }

    /** Writes all transactions to [uri]; reports the row count or null on failure. */
    fun export(uri: Uri, format: ExportFormat, onResult: (Int?) -> Unit) = viewModelScope.launch {
        onResult(runCatching { exporter.export(uri, format) }.getOrNull())
    }

    /** Manual import: the same pipeline as a live SMS, so the same dedupe and review rules apply. */
    fun paste(text: String, onResult: (IngestResult) -> Unit) = viewModelScope.launch {
        onResult(ingestor.ingest(sender = null, body = text, receivedAt = Instant.now(), source = TransactionSource.MANUAL))
    }
}

@Composable
fun TransactionsScreen(
    onOpenReview: () -> Unit,
    onOpenTransaction: (Long) -> Unit = {},
    onAddTransaction: () -> Unit = {},
    vm: TransactionsViewModel = hiltViewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val money = rememberMoneyFormatter()
    val dates = rememberDateFormatter()
    val context = LocalContext.current
    var pasting by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var exportResult by remember { mutableStateOf<Int?>(null) }
    var exportFailed by remember { mutableStateOf(false) }

    fun onExported(count: Int?) {
        if (count == null) exportFailed = true else exportResult = count
    }
    val xlsxLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(ExportFormat.XLSX.mime)) { uri ->
        uri?.let { vm.export(it, ExportFormat.XLSX, ::onExported) }
    }
    val csvLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(ExportFormat.CSV.mime)) { uri ->
        uri?.let { vm.export(it, ExportFormat.CSV, ::onExported) }
    }
    val fileBase = remember { "CardSense-" + java.time.LocalDate.now() }

    if (pasting) PasteSmsDialog(onDismiss = { pasting = false }, onSubmit = vm::paste)
    exportResult?.let { n ->
        AlertDialog(
            onDismissRequest = { exportResult = null },
            title = { Text(stringResource(R.string.export_done_title)) },
            text = { Text(context.resources.getQuantityString(R.plurals.export_done_body, n, n)) },
            confirmButton = { TextButton(onClick = { exportResult = null }) { Text(stringResource(R.string.ok)) } },
        )
    }
    if (exportFailed) {
        AlertDialog(
            onDismissRequest = { exportFailed = false },
            title = { Text(stringResource(R.string.export_failed)) },
            confirmButton = { TextButton(onClick = { exportFailed = false }) { Text(stringResource(R.string.ok)) } },
        )
    }

    Column(Modifier.fillMaxSize().testTag("screen_transactions")) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = state.query,
                onValueChange = vm::onQuery,
                modifier = Modifier.weight(1f),
                singleLine = true,
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                placeholder = { Text(stringResource(R.string.search_hint)) },
                shape = MaterialTheme.shapes.medium,
            )
            IconButton(onClick = onAddTransaction) {
                Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.txn_add_title))
            }
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.more))
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.paste_sms)) },
                        leadingIcon = { Icon(Icons.Rounded.ContentPaste, contentDescription = null) },
                        onClick = { menu = false; pasting = true },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.export_xlsx)) },
                        leadingIcon = { Icon(Icons.Rounded.TableChart, contentDescription = null) },
                        onClick = { menu = false; xlsxLauncher.launch("$fileBase.xlsx") },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.export_csv)) },
                        leadingIcon = { Icon(Icons.Rounded.Description, contentDescription = null) },
                        onClick = { menu = false; csvLauncher.launch("$fileBase.csv") },
                    )
                }
            }
        }
        if (state.pendingReview > 0) {
            ReviewBanner(state.pendingReview, onOpenReview, Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp))
        }
        Spacer(Modifier.height(8.dp))
        if (!state.loading && state.groups.isEmpty()) {
            EmptyState(
                title = stringResource(if (state.query.isBlank()) R.string.empty_title else R.string.no_results),
                body = if (state.query.isBlank()) stringResource(R.string.empty_body) else "",
                actionLabel = null,
                onAction = {},
            )
        }
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            state.groups.forEach { group ->
                item(key = "h-${group.date}") {
                    Text(
                        dates.header(group.date),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                    )
                }
                items(group.items, key = { it.id }) { item ->
                    TransactionRow(item, money, dates, Modifier.clickable { onOpenTransaction(item.id) })
                }
            }
        }
    }
}

@Composable
private fun PasteSmsDialog(onDismiss: () -> Unit, onSubmit: (String, (IngestResult) -> Unit) -> Unit) {
    var text by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<Int?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.paste_title)) },
        text = {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it; message = null },
                    placeholder = { Text(stringResource(R.string.paste_hint)) },
                    minLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                )
                message?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                }
            }
        },
        confirmButton = {
            TextButton(enabled = text.isNotBlank(), onClick = {
                onSubmit(text) { result ->
                    message = when (result) {
                        is IngestResult.Added -> if (result.needsReview) R.string.paste_review else R.string.paste_added
                        is IngestResult.Income -> if (result.needsAmount) R.string.paste_review else R.string.paste_added
                        is IngestResult.Statement -> R.string.paste_statement
                        IngestResult.Duplicate -> R.string.paste_duplicate
                        is IngestResult.Ignored ->
                            if (result.reason == ParseOutcome.Reason.OTP) R.string.paste_otp else R.string.paste_not_txn
                    }
                    if (result is IngestResult.Added || result is IngestResult.Income || result is IngestResult.Statement) text = ""
                }
            }) { Text(stringResource(R.string.paste_add)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
