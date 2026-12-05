package com.cardsense.app.ui.cards

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.cardsense.app.R
import com.cardsense.app.ui.common.CardVisual
import com.cardsense.app.ui.common.EmptyState
import com.cardsense.app.ui.common.SectionCard
import com.cardsense.app.ui.common.isArabic
import com.cardsense.app.ui.common.localized
import com.cardsense.app.ui.common.rememberMoneyFormatter
import com.cardsense.core.calc.SpendingRules
import com.cardsense.core.model.AccountKind
import com.cardsense.core.model.Bank
import com.cardsense.core.model.Card
import com.cardsense.core.model.Last4
import com.cardsense.core.time.PeriodCalculator
import com.cardsense.data.repo.CardRepository
import com.cardsense.data.repo.DuplicateCardException
import com.cardsense.data.repo.TransactionRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Clock
import javax.inject.Inject

data class CardItem(val card: Card, val bank: Bank?, val monthMinor: Long)

data class CardsUiState(val loading: Boolean = true, val cards: List<CardItem> = emptyList(), val banks: List<Bank> = emptyList())

enum class AddCardError { LAST4, NICKNAME, DUPLICATE }

@HiltViewModel
class CardsViewModel @Inject constructor(
    private val repo: CardRepository,
    transactions: TransactionRepository,
    clock: Clock,
    periods: PeriodCalculator,
) : ViewModel() {

    val state: StateFlow<CardsUiState> = combine(
        repo.observeCards(),
        repo.observeBanks(),
        transactions.observeBetween(periods.month(clock.instant())),
    ) { cards, banks, txns ->
        val bankMap = banks.associateBy { it.id }
        val spend = txns.groupBy { it.cardId }.mapValues { (_, list) -> SpendingRules.netMinor(list) }
        CardsUiState(false, cards.map { CardItem(it, bankMap[it.bankId], spend[it.id] ?: 0L) }, banks)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CardsUiState())

    private val _addError = MutableStateFlow<AddCardError?>(null)
    val addError: StateFlow<AddCardError?> = _addError.asStateFlow()

    fun addCard(bankId: String, last4Input: String, nickname: String, kind: AccountKind = AccountKind.CARD, onDone: () -> Unit) {
        val last4 = Last4.parseOrNull(last4Input)
        when {
            last4 == null -> _addError.value = AddCardError.LAST4
            nickname.isBlank() -> _addError.value = AddCardError.NICKNAME
            else -> viewModelScope.launch {
                try {
                    repo.addCard(bankId, last4, nickname, CARD_COLORS[(state.value.cards.size) % CARD_COLORS.size], kind)
                    _addError.value = null
                    onDone()
                } catch (e: DuplicateCardException) {
                    _addError.value = AddCardError.DUPLICATE
                }
            }
        }
    }

    fun clearError() {
        _addError.value = null
    }

    fun delete(card: Card) = viewModelScope.launch { repo.deleteCard(card) }

    fun rename(card: Card, nickname: String, colorArgb: Long) = viewModelScope.launch { repo.updateCard(card, nickname, colorArgb) }

    companion object {
        val CARD_COLORS = listOf(0xFF2F7BFF, 0xFF22D3EE, 0xFFB57BFF, 0xFF2BD99F, 0xFFFF8A4C, 0xFFFFC542)
    }
}

@Composable
fun CardsScreen(onOpenCard: (Long) -> Unit = {}, vm: CardsViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val addError by vm.addError.collectAsStateWithLifecycle()
    val money = rememberMoneyFormatter()
    val arabic = isArabic()
    var adding by remember { mutableStateOf(false) }
    var toDelete by remember { mutableStateOf<Card?>(null) }
    var editing by remember { mutableStateOf<Card?>(null) }
    // Cards and accounts live in separate tabs.
    var tab by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(0) }
    val shownKind = if (tab == 0) AccountKind.CARD else AccountKind.ACCOUNT
    val shown = state.cards.filter { it.card.kind == shownKind }

    Scaffold(
        modifier = Modifier.testTag("screen_cards"),
        containerColor = MaterialTheme.colorScheme.background,
        floatingActionButton = {
            ExtendedFloatingActionButton(
                text = { Text(stringResource(R.string.cards_add)) },
                icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                onClick = { vm.clearError(); adding = true },
            )
        },
    ) { padding ->
      Column(Modifier.fillMaxSize().padding(padding)) {
        androidx.compose.material3.TabRow(
            selectedTabIndex = tab,
            containerColor = MaterialTheme.colorScheme.background,
        ) {
            val cardCount = state.cards.count { it.card.kind == AccountKind.CARD }
            val accountCount = state.cards.count { it.card.kind == AccountKind.ACCOUNT }
            androidx.compose.material3.Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text(stringResource(R.string.tab_cards_only, cardCount)) })
            androidx.compose.material3.Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text(stringResource(R.string.tab_accounts_only, accountCount)) })
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!state.loading && shown.isEmpty()) {
                item {
                    EmptyState(
                        stringResource(if (tab == 0) R.string.tab_cards else R.string.accounts_title),
                        stringResource(if (tab == 0) R.string.cards_empty else R.string.accounts_empty),
                        null, {},
                    )
                }
            }
            items(shown, key = { it.card.id }) { item ->
                val total = shown.sumOf { maxOf(it.monthMinor, 0L) }
                val share = if (total > 0) maxOf(item.monthMinor, 0L).toFloat() / total else 0f
                Box(Modifier.clip(RoundedCornerShape(22.dp)).clickable { onOpenCard(item.card.id) }) {
                    CardVisual(
                        nickname = item.card.nickname,
                        subtitle = listOfNotNull(
                            item.bank?.let { localized(it.nameEn, it.nameAr, arabic) },
                            if (item.card.kind == AccountKind.ACCOUNT) stringResource(R.string.account_badge) else null,
                            if (item.card.isDemo) stringResource(R.string.demo_badge) else null,
                        ).joinToString(" · "),
                        last4 = item.card.last4.value,
                        colorArgb = item.card.colorArgb,
                        isAccount = item.card.kind == AccountKind.ACCOUNT,
                        amount = money(item.monthMinor),
                        caption = stringResource(R.string.cards_share, (share * 100).toInt()),
                        share = share,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    IconButton(onClick = { toDelete = item.card }, modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp)) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = stringResource(R.string.delete), tint = Color.White.copy(alpha = 0.85f))
                    }
                }
            }
        }
      }
    }

    if (adding) {
        AddCardDialog(
            banks = state.banks,
            arabic = arabic,
            error = addError,
            onDismiss = { adding = false },
            onSave = { bankId, last4, nickname -> vm.addCard(bankId, last4, nickname, shownKind) { adding = false } },
        )
    }

    editing?.let { card ->
        EditCardDialog(card, onDismiss = { editing = null }) { name, color -> vm.rename(card, name, color); editing = null }
    }

    toDelete?.let { card ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text(stringResource(R.string.card_delete_title)) },
            text = { Text(stringResource(R.string.card_delete_body)) },
            confirmButton = { TextButton(onClick = { vm.delete(card); toDelete = null }) { Text(stringResource(R.string.delete)) } },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun AddCardDialog(
    banks: List<Bank>,
    arabic: Boolean,
    error: AddCardError?,
    onDismiss: () -> Unit,
    onSave: (bankId: String, last4: String, nickname: String) -> Unit,
) {
    var bankId by remember { mutableStateOf(banks.firstOrNull()?.id) }
    var last4 by remember { mutableStateOf("") }
    var nickname by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.cards_add)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.card_bank), style = MaterialTheme.typography.labelLarge)
                banks.forEach { bank ->
                    Row(
                        Modifier.fillMaxWidth().selectable(selected = bank.id == bankId, onClick = { bankId = bank.id }, role = Role.RadioButton),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = bank.id == bankId, onClick = null)
                        Spacer(Modifier.width(8.dp))
                        Text(localized(bank.nameEn, bank.nameAr, arabic))
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                        value = last4,
                        // Hard cap at 4 characters so a full card number can't even be typed in.
                        onValueChange = { if (it.length <= 4) last4 = it },
                        label = { Text(stringResource(R.string.card_last4)) },
                        singleLine = true,
                        isError = error == AddCardError.LAST4 || error == AddCardError.DUPLICATE,
                        supportingText = {
                            Text(
                                when (error) {
                                    AddCardError.LAST4 -> stringResource(R.string.card_error_last4)
                                    AddCardError.DUPLICATE -> stringResource(R.string.card_error_duplicate)
                                    else -> stringResource(R.string.card_last4_help)
                                }
                            )
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier.fillMaxWidth(),
                    )
                OutlinedTextField(
                        value = nickname,
                        onValueChange = { if (it.length <= 40) nickname = it },
                        label = { Text(stringResource(R.string.card_nickname)) },
                        singleLine = true,
                        isError = error == AddCardError.NICKNAME,
                        supportingText = if (error == AddCardError.NICKNAME) ({ Text(stringResource(R.string.card_error_nickname)) }) else null,
                        modifier = Modifier.fillMaxWidth(),
                    )
            }
        },
        confirmButton = {
            TextButton(onClick = { bankId?.let { onSave(it, last4, nickname) } }, enabled = bankId != null) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
internal fun EditCardDialog(card: Card, onDismiss: () -> Unit, onSave: (String, Long) -> Unit) {
    var name by remember { mutableStateOf(card.nickname) }
    var color by remember { mutableStateOf(card.colorArgb) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.card_edit_title)) },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(30) },
                    label = { Text(stringResource(R.string.card_nickname)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CardsViewModel.CARD_COLORS.forEach { c ->
                        Box(
                            Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(Color(c))
                                .border(if (c == color) 3.dp else 0.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                .clickable { color = c },
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(name, color) }) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
