@file:OptIn(ExperimentalLayoutApi::class)

package com.cardsense.app.ui.review

import androidx.compose.foundation.layout.Arrangement
import com.cardsense.core.model.Money
import com.cardsense.core.model.Digits
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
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
import com.cardsense.app.ui.common.SectionCard
import com.cardsense.app.ui.common.rememberDateFormatter
import com.cardsense.app.ui.common.rememberMoneyFormatter
import com.cardsense.core.model.TransactionType
import com.cardsense.data.sms.PendingItem
import com.cardsense.data.sms.ReviewRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class ReviewViewModel @Inject constructor(private val repo: ReviewRepository) : ViewModel() {
    val items: StateFlow<List<PendingItem>?> = repo.observePending()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun confirm(item: PendingItem, type: TransactionType = item.transaction.type) = viewModelScope.launch { repo.confirm(item, type) }
    fun notSpending(item: PendingItem) = viewModelScope.launch { repo.markNotSpending(item) }
    fun discard(item: PendingItem) = viewModelScope.launch { repo.discard(item) }
    fun confirmAll() = viewModelScope.launch { repo.confirmAll(items.value.orEmpty()) }
    fun setIncomeAmount(item: PendingItem, minor: Long) = viewModelScope.launch { repo.setIncomeAmount(item, minor) }
}

@Composable
fun typeLabel(type: TransactionType): String = stringResource(
    when (type) {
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
)

@Composable
fun ReviewScreen(onBack: () -> Unit, vm: ReviewViewModel = hiltViewModel()) {
    val items by vm.items.collectAsStateWithLifecycle()
    val money = rememberMoneyFormatter()
    val dates = rememberDateFormatter()

    Column(Modifier.fillMaxSize().testTag("screen_review")) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.back)) }
            Text(stringResource(R.string.review_title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            if (!items.isNullOrEmpty()) {
                TextButton(onClick = { vm.confirmAll() }) { Text(stringResource(R.string.review_confirm_all)) }
            }
        }
        val list = items
        if (list != null && list.isEmpty()) {
            EmptyState(stringResource(R.string.review_empty), "", null, {})
            return@Column
        }
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(list.orEmpty(), key = { it.transaction.id }) { item ->
                val t = item.transaction
                if (item.needsIncomeAmount) {
                    IncomeAmountCard(item, dates.dayTime(t.occurredAt)) { vm.setIncomeAmount(item, it) }
                    return@items
                }
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(t.merchantDisplay, style = MaterialTheme.typography.titleMedium)
                            Text(dates.dayTime(t.occurredAt), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(money(t.amount.minor, t.amount.currency), style = MaterialTheme.typography.titleMedium)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(stringResource(R.string.review_parsed_as, typeLabel(t.type)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                    Text(stringResource(R.string.review_learns), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

                    item.smsText?.let { sms ->
                        Spacer(Modifier.height(10.dp))
                        Text(stringResource(R.string.review_sms_label), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(4.dp))
                        Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceVariant) {
                            Text(sms, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(10.dp).fillMaxWidth())
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    val isTransfer = t.type in setOf(TransactionType.TRANSFER_OUT, TransactionType.TRANSFER_IN, TransactionType.TRANSFER_OWN)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (isTransfer) {
                            Button(onClick = { vm.confirm(item, TransactionType.TRANSFER_OUT) }) { Text(stringResource(R.string.review_sent)) }
                            OutlinedButton(onClick = { vm.confirm(item, TransactionType.TRANSFER_IN) }) { Text(stringResource(R.string.review_received)) }
                            OutlinedButton(onClick = { vm.confirm(item, TransactionType.TRANSFER_OWN) }) { Text(stringResource(R.string.review_own)) }
                        } else {
                            Button(onClick = { vm.confirm(item) }) { Text(stringResource(R.string.review_confirm)) }
                            OutlinedButton(onClick = { vm.notSpending(item) }) { Text(stringResource(R.string.review_not_spending)) }
                        }
                        TextButton(onClick = { vm.discard(item) }) { Text(stringResource(R.string.review_discard)) }
                    }
                }
            }
        }
    }
}

/** "تم إضافة المرتب…" with no amount: type it once, it is remembered for this source. */
@Composable
private fun IncomeAmountCard(item: PendingItem, whenText: String, onSave: (Long) -> Unit) {
    var text by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    SectionCard {
        Text(stringResource(R.string.review_income_title, item.transaction.merchantDisplay), style = MaterialTheme.typography.titleMedium)
        Text(whenText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        item.smsText?.let { sms ->
            Spacer(Modifier.height(8.dp))
            Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceVariant) {
                Text(sms, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(10.dp).fillMaxWidth())
            }
        }
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = text,
            onValueChange = { text = it; error = false },
            label = { Text(stringResource(R.string.review_income_amount)) },
            supportingText = { Text(stringResource(if (error) R.string.budget_error else R.string.review_income_help)) },
            isError = error,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        Button(onClick = {
            val minor = Digits.normalizeAmountInput(text)?.let { runCatching { Money.parse(it, "EGP").minor }.getOrNull() }
            if (minor == null || minor <= 0) error = true else onSave(minor)
        }) { Text(stringResource(R.string.review_income_save)) }
    }
}
