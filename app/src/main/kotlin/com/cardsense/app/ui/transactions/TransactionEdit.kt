@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.cardsense.app.ui.transactions

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.cardsense.app.R
import com.cardsense.app.ui.common.SectionCard
import com.cardsense.app.ui.common.categoryIcon
import com.cardsense.app.ui.common.currentLocale
import com.cardsense.app.ui.common.isArabic
import com.cardsense.app.ui.common.localized
import com.cardsense.app.ui.common.rememberDateFormatter
import com.cardsense.app.ui.common.rememberMoneyFormatter
import com.cardsense.app.ui.review.typeLabel
import com.cardsense.core.model.Card
import com.cardsense.core.model.Category
import com.cardsense.core.model.Digits
import com.cardsense.core.model.Money
import com.cardsense.core.model.Transaction
import com.cardsense.core.model.TransactionSource
import com.cardsense.core.model.TransactionStatus
import com.cardsense.core.model.TransactionType
import com.cardsense.core.time.PeriodCalculator
import com.cardsense.data.repo.CardRepository
import com.cardsense.data.repo.CategoryRepository
import com.cardsense.data.repo.TransactionEdit
import com.cardsense.data.repo.TransactionRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import javax.inject.Inject

/** Editor state; amounts are kept as typed text until Save. */
data class EditUi(
    val loading: Boolean = true,
    val isNew: Boolean = true,
    val amountText: String = "",
    val currency: String = "EGP",
    val egpText: String = "",
    val merchant: String = "",
    val type: TransactionType = TransactionType.PURCHASE,
    val categoryId: String? = "other",
    val originalCategoryId: String? = null,
    val rememberCategory: Boolean = true,
    val cardId: Long? = null,
    val date: LocalDate = LocalDate.now(),
    val time: LocalTime = LocalTime.now().withSecond(0).withNano(0),
    val note: String = "",
    val excluded: Boolean = false,
    val status: TransactionStatus = TransactionStatus.SUCCESS,
    val source: TransactionSource = TransactionSource.MANUAL,
    val related: List<Transaction> = emptyList(),
    val cards: List<Card> = emptyList(),
    val categories: List<Category> = emptyList(),
    val amountError: Boolean = false,
    val done: Boolean = false,
)

@HiltViewModel
class TransactionEditViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val repo: TransactionRepository,
    private val cardRepo: CardRepository,
    private val categoryRepo: CategoryRepository,
    private val periods: PeriodCalculator,
    private val clock: Clock,
) : ViewModel() {

    private val id: Long? = savedState.get<Long>(ARG_ID)?.takeIf { it > 0 }
    private val _ui = MutableStateFlow(EditUi())
    val ui: StateFlow<EditUi> = _ui.asStateFlow()

    init {
        viewModelScope.launch {
            val cards = cardRepo.observeCards().first().filter { it.active }
            val categories = categoryRepo.observeAll().first()
            val now = clock.instant().atZone(periods.zone)
            val t = id?.let { repo.get(it) }
            _ui.value = if (t == null) {
                EditUi(
                    loading = false,
                    date = now.toLocalDate(),
                    time = now.toLocalTime().withSecond(0).withNano(0),
                    cardId = cards.singleOrNull()?.id,
                    cards = cards,
                    categories = categories,
                )
            } else {
                val local = t.occurredAt.atZone(periods.zone)
                EditUi(
                    loading = false,
                    isNew = false,
                    amountText = Money(t.amount.minor, t.amount.currency).toMajor().stripTrailingZeros().toPlainString(),
                    currency = t.amount.currency,
                    egpText = t.amountBaseMinor?.takeIf { t.amount.currency != "EGP" }
                        ?.let { Money(it, "EGP").toMajor().stripTrailingZeros().toPlainString() }.orEmpty(),
                    merchant = t.merchantDisplay,
                    type = t.type,
                    categoryId = t.categoryId,
                    originalCategoryId = t.categoryId,
                    cardId = t.cardId,
                    date = local.toLocalDate(),
                    time = local.toLocalTime().withSecond(0).withNano(0),
                    note = t.note.orEmpty(),
                    excluded = t.excluded,
                    status = t.status,
                    source = t.source,
                    related = repo.related(t.id),
                    cards = cards,
                    categories = categories,
                )
            }
        }
    }

    fun update(change: (EditUi) -> EditUi) = _ui.update { change(it).copy(amountError = false) }

    fun save() {
        val s = _ui.value
        val currency = s.currency.trim().uppercase().ifEmpty { "EGP" }
        val minor = parseMinor(s.amountText, currency)
        if (minor == null || minor <= 0) {
            _ui.update { it.copy(amountError = true) }
            return
        }
        val base = if (currency == "EGP") minor else parseMinor(s.egpText, "EGP")
        val occurred: Instant = s.date.atTime(s.time).atZone(periods.zone).toInstant()
        viewModelScope.launch {
            repo.save(
                id,
                TransactionEdit(
                    amountMinor = minor,
                    currency = currency,
                    amountBaseMinor = base,
                    merchant = s.merchant,
                    categoryId = s.categoryId,
                    type = s.type,
                    cardId = s.cardId,
                    occurredAt = occurred,
                    note = s.note,
                    excluded = s.excluded,
                    rememberCategory = s.rememberCategory && s.categoryId != s.originalCategoryId && s.merchant.isNotBlank(),
                ),
            )
            _ui.update { it.copy(done = true) }
        }
    }

    fun delete() {
        val target = id ?: return
        viewModelScope.launch {
            repo.delete(target)
            _ui.update { it.copy(done = true) }
        }
    }

    private fun parseMinor(text: String, currency: String): Long? =
        Digits.normalizeAmountInput(text)?.let { runCatching { Money.parse(it, currency).minor }.getOrNull() }

    companion object {
        const val ARG_ID = "id"
    }
}

private val EDITABLE_TYPES = listOf(
    TransactionType.PURCHASE, TransactionType.ONLINE_PURCHASE, TransactionType.ATM_WITHDRAWAL, TransactionType.FEE,
    TransactionType.TRANSFER_OUT, TransactionType.REFUND, TransactionType.REVERSAL,
    TransactionType.TRANSFER_IN, TransactionType.TRANSFER_OWN,
)

@Composable
fun TransactionEditScreen(onDone: () -> Unit, vm: TransactionEditViewModel = hiltViewModel()) {
    val s by vm.ui.collectAsStateWithLifecycle()
    val arabic = isArabic()
    val locale = currentLocale()
    val money = rememberMoneyFormatter()
    val dates = rememberDateFormatter()
    var pickDate by remember { mutableStateOf(false) }
    var pickTime by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    if (s.done) {
        // Navigate once, after the save/delete finished.
        androidx.compose.runtime.LaunchedEffect(Unit) { onDone() }
    }

    Column(Modifier.fillMaxSize().testTag("screen_txn_edit")) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onDone) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.back)) }
            Text(
                stringResource(if (s.isNew) R.string.txn_add_title else R.string.txn_edit_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f),
            )
            if (!s.isNew) {
                IconButton(onClick = { confirmDelete = true }) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = stringResource(R.string.delete))
                }
            }
        }
        if (s.loading) return@Column

        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item {
                SectionCard {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = s.amountText,
                            onValueChange = { v -> vm.update { it.copy(amountText = v) } },
                            label = { Text(stringResource(R.string.txn_amount)) },
                            isError = s.amountError,
                            supportingText = if (s.amountError) ({ Text(stringResource(R.string.budget_error)) }) else null,
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = s.currency,
                            onValueChange = { v -> vm.update { it.copy(currency = v.take(3).uppercase()) } },
                            label = { Text(stringResource(R.string.txn_currency)) },
                            singleLine = true,
                            modifier = Modifier.width(96.dp),
                        )
                    }
                    if (s.currency.trim().uppercase() != "EGP") {
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = s.egpText,
                            onValueChange = { v -> vm.update { it.copy(egpText = v) } },
                            label = { Text(stringResource(R.string.txn_amount_egp)) },
                            supportingText = { Text(stringResource(R.string.txn_amount_egp_help)) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = s.merchant,
                        onValueChange = { v -> vm.update { it.copy(merchant = v) } },
                        label = { Text(stringResource(R.string.txn_merchant)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(onClick = { pickDate = true }, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Rounded.CalendarMonth, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(remember(s.date, locale) { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).format(s.date) })
                        }
                        OutlinedButton(onClick = { pickTime = true }, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Rounded.Schedule, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(remember(s.time, locale) { DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale).format(s.time) })
                        }
                    }
                }
            }

            item {
                SectionCard(title = stringResource(R.string.txn_type)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        EDITABLE_TYPES.forEach { t ->
                            FilterChip(selected = s.type == t, onClick = { vm.update { it.copy(type = t) } }, label = { Text(typeLabel(t)) })
                        }
                    }
                    if (s.type == TransactionType.REVERSAL || s.type == TransactionType.REFUND) {
                        Text(stringResource(R.string.txn_refund_help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            item {
                SectionCard(title = stringResource(R.string.txn_category)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        s.categories.forEach { c ->
                            FilterChip(
                                selected = s.categoryId == c.id,
                                onClick = { vm.update { it.copy(categoryId = c.id) } },
                                label = { Text(localized(c.nameEn, c.nameAr, arabic)) },
                                leadingIcon = { Icon(categoryIcon(c.id), contentDescription = null, tint = com.cardsense.app.ui.common.categoryColor(c.id), modifier = Modifier.size(18.dp)) },
                            )
                        }
                    }
                    if (s.categoryId != s.originalCategoryId && s.merchant.isNotBlank() && !s.isNew) {
                        Row(
                            Modifier.fillMaxWidth().clickable { vm.update { it.copy(rememberCategory = !it.rememberCategory) } },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = s.rememberCategory, onCheckedChange = { v -> vm.update { it.copy(rememberCategory = v) } })
                            Text(stringResource(R.string.txn_remember_category, s.merchant), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }

            item {
                SectionCard(title = stringResource(R.string.txn_card)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = s.cardId == null, onClick = { vm.update { it.copy(cardId = null) } }, label = { Text(stringResource(R.string.txn_no_card)) })
                        s.cards.forEach { c ->
                            FilterChip(
                                selected = s.cardId == c.id,
                                onClick = { vm.update { it.copy(cardId = c.id) } },
                                label = { Text("${c.nickname} ••${c.last4.value}") },
                            )
                        }
                    }
                }
            }

            item {
                SectionCard {
                    OutlinedTextField(
                        value = s.note,
                        onValueChange = { v -> vm.update { it.copy(note = v) } },
                        label = { Text(stringResource(R.string.txn_note)) },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(
                        Modifier.fillMaxWidth().clickable { vm.update { it.copy(excluded = !it.excluded) } },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.txn_exclude), style = MaterialTheme.typography.bodyLarge)
                            Text(stringResource(R.string.txn_exclude_help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = s.excluded, onCheckedChange = { v -> vm.update { it.copy(excluded = v) } })
                    }
                }
            }

            if (s.related.isNotEmpty() || s.status == TransactionStatus.REVERSED || s.source == TransactionSource.SMS) {
                item {
                    SectionCard {
                        if (s.source == TransactionSource.SMS) {
                            Text(stringResource(R.string.txn_from_sms), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (s.status == TransactionStatus.REVERSED) {
                            Text(stringResource(R.string.txn_reversed_note), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.tertiary)
                        }
                        s.related.forEach { r ->
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                                Icon(Icons.Rounded.Link, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    stringResource(
                                        R.string.txn_linked,
                                        typeLabel(r.type),
                                        r.merchantDisplay,
                                        money(r.amount.minor, r.amount.currency),
                                        dates.dayTime(r.occurredAt),
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                    }
                }
            }

            item {
                Button(onClick = vm::save, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                    Text(stringResource(R.string.save))
                }
            }
        }
    }

    if (pickDate) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = s.date.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { ms ->
                        val d = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
                        vm.update { it.copy(date = d) }
                    }
                    pickDate = false
                }) { Text(stringResource(R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { pickDate = false }) { Text(stringResource(R.string.cancel)) } },
        ) { DatePicker(state = state) }
    }

    if (pickTime) {
        val state = rememberTimePickerState(initialHour = s.time.hour, initialMinute = s.time.minute)
        AlertDialog(
            onDismissRequest = { pickTime = false },
            confirmButton = {
                TextButton(onClick = {
                    vm.update { it.copy(time = LocalTime.of(state.hour, state.minute)) }
                    pickTime = false
                }) { Text(stringResource(R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { pickTime = false }) { Text(stringResource(R.string.cancel)) } },
            text = { TimePicker(state = state) },
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.txn_delete_title)) },
            text = { Text(stringResource(R.string.txn_delete_body)) },
            confirmButton = { TextButton(onClick = { confirmDelete = false; vm.delete() }) { Text(stringResource(R.string.delete)) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
