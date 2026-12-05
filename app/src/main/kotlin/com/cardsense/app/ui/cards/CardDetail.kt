package com.cardsense.app.ui.cards

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Receipt
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.cardsense.app.R
import com.cardsense.app.ui.common.BarChart
import com.cardsense.app.ui.common.CardVisual
import com.cardsense.app.ui.common.IconStat
import com.cardsense.app.ui.common.SectionCard
import com.cardsense.app.ui.common.TransactionItem
import com.cardsense.app.ui.common.TransactionRow
import com.cardsense.app.ui.common.isArabic
import com.cardsense.app.ui.common.localized
import com.cardsense.app.ui.common.rememberDateFormatter
import com.cardsense.app.ui.common.rememberMoneyFormatter
import com.cardsense.app.ui.common.toItem
import com.cardsense.app.ui.theme.LocalStatusColors
import com.cardsense.core.calc.SpendingRules
import com.cardsense.core.model.AccountKind
import com.cardsense.core.model.Bank
import com.cardsense.core.model.Card
import com.cardsense.core.time.PeriodCalculator
import com.cardsense.data.repo.BillRepository
import com.cardsense.data.repo.CardBill
import com.cardsense.data.repo.CardRepository
import com.cardsense.data.repo.TransactionRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate
import javax.inject.Inject

data class MerchantTotal(val name: String, val minor: Long, val count: Int)

data class CardDetailUi(
    val loading: Boolean = true,
    val card: Card? = null,
    val bank: Bank? = null,
    val monthMinor: Long = 0,
    val shareOfAll: Float = 0f,
    val count: Int = 0,
    val avgMinor: Long = 0,
    val daily: List<Long> = emptyList(),
    val dates: List<LocalDate> = emptyList(),
    val todayIndex: Int? = null,
    val topMerchants: List<MerchantTotal> = emptyList(),
    val bill: CardBill? = null,
    val recent: List<TransactionItem> = emptyList(),
)

@HiltViewModel
class CardDetailViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val cards: CardRepository,
    transactions: TransactionRepository,
    bills: BillRepository,
    periods: PeriodCalculator,
    clock: Clock,
) : ViewModel() {

    val cardId: Long = savedState.get<Long>(ARG_ID) ?: -1
    private val now = clock.instant()
    private val month = periods.month(now)

    val ui: StateFlow<CardDetailUi> = combine(
        cards.observeCards(),
        cards.observeBanks(),
        transactions.observeBetween(month),
        bills.observeOpen(periods.localDate(now)),
    ) { cardList, banks, txns, openBills ->
        val card = cardList.firstOrNull { it.id == cardId }
        val mine = txns.filter { it.cardId == cardId }
        val spent = SpendingRules.netMinor(mine)
        val all = SpendingRules.netMinor(txns)
        val spending = mine.filter(SpendingRules::isSpending)
        val dates = periods.datesIn(month)
        val byDate = mine.groupBy { periods.localDate(it.occurredAt) }
        val cardMap = cardList.associateBy { it.id }
        CardDetailUi(
            loading = false,
            card = card,
            bank = card?.let { c -> banks.firstOrNull { it.id == c.bankId } },
            monthMinor = spent,
            shareOfAll = if (all > 0) (spent.toFloat() / all).coerceIn(0f, 1f) else 0f,
            count = spending.size,
            avgMinor = if (spending.isEmpty()) 0 else spent / spending.size,
            daily = dates.map { SpendingRules.netMinor(byDate[it].orEmpty()) },
            dates = dates,
            todayIndex = dates.indexOf(periods.localDate(now)).takeIf { it >= 0 },
            topMerchants = spending.groupBy { it.merchantDisplay }
                .map { (name, list) -> MerchantTotal(name, SpendingRules.netMinor(list), list.size) }
                .sortedByDescending { it.minor }
                .take(5),
            bill = openBills.firstOrNull { it.cardId == cardId },
            recent = mine.take(30).map { it.toItem(cardMap) },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CardDetailUi())

    fun rename(card: Card, nickname: String, color: Long) = viewModelScope.launch { cards.updateCard(card, nickname, color) }

    companion object {
        const val ARG_ID = "cardId"
    }
}

@Composable
fun CardDetailScreen(
    onBack: () -> Unit,
    onOpenTransaction: (Long) -> Unit,
    onOpenDay: (cardId: Long, day: LocalDate) -> Unit,
    onOpenAll: (cardId: Long) -> Unit,
    vm: CardDetailViewModel = hiltViewModel(),
) {
    val s by vm.ui.collectAsStateWithLifecycle()
    val money = rememberMoneyFormatter()
    val dates = rememberDateFormatter()
    val arabic = isArabic()
    val status = LocalStatusColors.current
    var editing by remember { mutableStateOf(false) }
    val card = s.card

    Column(Modifier.fillMaxSize().testTag("screen_card_detail")) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.back)) }
            Text(card?.nickname ?: "", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (card != null) {
                IconButton(onClick = { editing = true }) { Icon(Icons.Rounded.Edit, contentDescription = stringResource(R.string.card_edit_title)) }
            }
        }
        if (card == null) return@Column

        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item {
                CardVisual(
                    nickname = card.nickname,
                    subtitle = listOfNotNull(
                        s.bank?.let { localized(it.nameEn, it.nameAr, arabic) },
                        if (card.kind == AccountKind.ACCOUNT) stringResource(R.string.account_badge) else null,
                    ).joinToString(" · "),
                    last4 = card.last4.value,
                    colorArgb = card.colorArgb,
                    isAccount = card.kind == AccountKind.ACCOUNT,
                    amount = money(s.monthMinor),
                    caption = stringResource(R.string.cards_share, (s.shareOfAll * 100).toInt()),
                    share = s.shareOfAll,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    IconStat(Icons.Rounded.Receipt, stringResource(R.string.card_txn_count), s.count.toString(), Color(card.colorArgb), Modifier.weight(1f)) { onOpenAll(card.id) }
                    IconStat(Icons.Rounded.Storefront, stringResource(R.string.card_avg), money(s.avgMinor), Color(card.colorArgb), Modifier.weight(1f))
                }
            }

            s.bill?.let { bill ->
                item {
                    SectionCard(title = stringResource(R.string.card_bill)) {
                        val days = java.time.temporal.ChronoUnit.DAYS.between(LocalDate.now(), bill.dueDate)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.CalendarMonth, contentDescription = null, tint = if (days <= 3) status.critical else MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.padding(4.dp))
                            Column(Modifier.weight(1f)) {
                                Text(money(bill.remainingMinor, bill.currency), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text(
                                    (if (days <= 0) stringResource(R.string.bill_due_today) else stringResource(R.string.bill_due_in, days.toInt(), dates.short(bill.dueDate))) +
                                        " · " + stringResource(R.string.bill_minimum, money(bill.minDueMinor, bill.currency)),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (days <= 3) status.critical else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        LinearProgressIndicator(
                            progress = { (bill.paidMinor.toFloat() / bill.totalMinor.coerceAtLeast(1)).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                            color = Color(card.colorArgb),
                        )
                    }
                }
            }

            if (s.daily.any { it != 0L }) {
                item {
                    SectionCard(title = stringResource(R.string.card_daily)) {
                        BarChart(
                            values = s.daily,
                            highlightIndex = s.todayIndex,
                            contentDescription = stringResource(R.string.card_daily),
                            color = Color(card.colorArgb),
                            onBarClick = { i -> s.dates.getOrNull(i)?.let { onOpenDay(card.id, it) } },
                        )
                        Text(stringResource(R.string.chart_tap_hint), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            if (s.topMerchants.isNotEmpty()) {
                item {
                    SectionCard(title = stringResource(R.string.card_top_merchants)) {
                        val top = s.topMerchants.maxOf { it.minor }.coerceAtLeast(1)
                        s.topMerchants.forEach { m ->
                            Column(Modifier.padding(vertical = 6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(m.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(money(m.minor), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                }
                                Spacer(Modifier.height(4.dp))
                                LinearProgressIndicator(
                                    progress = { (m.minor.toFloat() / top).coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth(),
                                    color = Color(card.colorArgb),
                                )
                            }
                        }
                    }
                }
            }

            if (s.recent.isNotEmpty()) {
                item {
                    SectionCard(
                        title = stringResource(R.string.home_recent),
                        action = { TextButton(onClick = { onOpenAll(card.id) }) { Text(stringResource(R.string.see_all)) } },
                    ) {
                        s.recent.take(10).forEach { t -> TransactionRow(t, money, dates, Modifier.clickable { onOpenTransaction(t.id) }) }
                    }
                }
            }
        }
    }

    if (editing && card != null) {
        EditCardDialog(card, onDismiss = { editing = false }) { name, color -> vm.rename(card, name, color); editing = false }
    }
}
