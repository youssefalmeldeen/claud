package com.cardsense.app.ui.home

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Today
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
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.cardsense.app.R
import com.cardsense.app.notify.NotificationPermissionCard
import com.cardsense.app.sms.AutoTrackingCard
import com.cardsense.app.ui.common.AnimatedMoney
import com.cardsense.app.ui.common.BarChart
import com.cardsense.app.ui.common.moodOf
import com.cardsense.app.ui.transactions.ListQuery
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import com.cardsense.app.ui.common.BreakdownEntry
import com.cardsense.app.ui.common.BreakdownList
import com.cardsense.app.ui.common.BudgetDialog
import com.cardsense.app.ui.common.CardVisual
import com.cardsense.app.ui.common.EmptyState
import com.cardsense.app.ui.common.HeroPanel
import com.cardsense.app.ui.common.IconStat
import com.cardsense.app.ui.common.InfoBanner
import com.cardsense.app.ui.common.ReviewBanner
import com.cardsense.app.ui.common.SectionCard
import com.cardsense.app.ui.common.SpendRing
import com.cardsense.app.ui.common.TransactionItem
import com.cardsense.app.ui.common.TransactionRow
import com.cardsense.app.ui.common.currentLocale
import com.cardsense.app.ui.common.isArabic
import com.cardsense.app.ui.common.localized
import com.cardsense.app.ui.common.rememberDateFormatter
import com.cardsense.app.ui.common.rememberMoneyFormatter
import com.cardsense.app.ui.common.toItem
import com.cardsense.app.ui.theme.LocalStatusColors
import com.cardsense.app.ui.theme.Palette
import com.cardsense.core.calc.SpendingRules
import com.cardsense.core.insight.Projection
import com.cardsense.core.insight.SafeToSpend
import com.cardsense.core.model.AccountKind
import com.cardsense.core.model.Bank
import com.cardsense.core.model.Card
import com.cardsense.core.model.TransactionStatus
import com.cardsense.core.model.TransactionType
import com.cardsense.core.parse.InstaPay
import com.cardsense.core.time.Period
import com.cardsense.core.time.PeriodCalculator
import com.cardsense.data.repo.BillRepository
import com.cardsense.data.repo.BudgetRepository
import com.cardsense.data.repo.CardBill
import com.cardsense.data.repo.CardRepository
import com.cardsense.data.repo.DemoDataRepository
import com.cardsense.data.repo.TransactionRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import javax.inject.Inject

data class BillUi(val bill: CardBill, val cardName: String, val colorArgb: Long)

/** One card or account on the dashboard with this month's numbers. */
data class CardSpend(
    val card: Card,
    val bank: Bank?,
    val monthMinor: Long,
    val count: Int,
    val instaPayMinor: Long,
    /** Share of this month's total spending, 0..1. */
    val share: Float,
)

data class HomeUiState(
    val loading: Boolean = true,
    val monthSpentMinor: Long = 0,
    val budgetMinor: Long? = null,
    val todayMinor: Long = 0,
    val weekMinor: Long = 0,
    val monthCount: Int = 0,
    val avgDailyMinor: Long = 0,
    val instaPayMinor: Long = 0,
    val instaPayCount: Int = 0,
    val cards: List<CardSpend> = emptyList(),
    val unlinkedMinor: Long = 0,
    val daily: List<Long> = emptyList(),
    val todayIndex: Int? = null,
    val recent: List<TransactionItem> = emptyList(),
    val demoActive: Boolean = false,
    val pendingReview: Int = 0,
    val monthStart: LocalDate? = null,
    val monthEnd: LocalDate? = null,
    val today: LocalDate? = null,
    /** Days left in the pay cycle, today included. */
    val daysLeft: Int = 1,
    /** Month-end estimate ("Estimate"), shown after 5 days. */
    val estimateMinor: Long? = null,
    val weekStart: LocalDate? = null,
    val weekEnd: LocalDate? = null,
    /** Fixed income recorded this pay cycle (salary, allowances). */
    val incomeMinor: Long = 0,
    val bills: List<BillUi> = emptyList(),
) {
    val remainingMinor: Long? get() = budgetMinor?.minus(monthSpentMinor)
    val progress: Float? get() = budgetMinor?.takeIf { it > 0 }?.let { monthSpentMinor.toFloat() / it }
}

@HiltViewModel
class HomeViewModel @Inject constructor(
    transactions: TransactionRepository,
    cards: CardRepository,
    private val budgets: BudgetRepository,
    private val demo: DemoDataRepository,
    bills: BillRepository,
    clock: Clock,
    periods: PeriodCalculator,
) : ViewModel() {

    // Periods are fixed when the screen opens; Phase 4 adds midnight/month rollover.
    private val now = clock.instant()
    private val month = periods.month(now)
    private val week = periods.week(now)
    private val today = periods.day(now)
    private val window = Period(minOf(month.start, week.start), maxOf(month.endExclusive, week.endExclusive))

    private val base = combine(
        transactions.observeBetween(window),
        budgets.observeMonthlyOverall(),
        cards.observeCards(),
        transactions.observeRecent(6),
        demo.observeActive(),
    ) { txns, budget, cardList, recent, demoActive ->
        val cardMap = cardList.associateBy { it.id }
        val monthTx = txns.filter { it.occurredAt in month }
        val spent = SpendingRules.netMinor(monthTx)
        val dates = periods.datesIn(month)
        val byDate = monthTx.groupBy { periods.localDate(it.occurredAt) }
        val todayDate = periods.localDate(now)
        val elapsedDays = dates.count { it <= todayDate }.coerceAtLeast(1)
        val instaPay = monthTx.filter { it.categoryId == InstaPay.CATEGORY_ID && SpendingRules.isSpending(it) }
        val byCard = monthTx.groupBy { it.cardId }

        HomeUiState(
            loading = false,
            monthSpentMinor = spent,
            budgetMinor = budget?.limitMinor,
            todayMinor = SpendingRules.netMinor(txns.filter { it.occurredAt in today }),
            weekMinor = SpendingRules.netMinor(txns.filter { it.occurredAt in week }),
            monthCount = monthTx.count(SpendingRules::isSpending),
            avgDailyMinor = spent / elapsedDays,
            instaPayMinor = SpendingRules.netMinor(instaPay),
            instaPayCount = instaPay.size,
            cards = cardList.map { card ->
                val list = byCard[card.id].orEmpty()
                val cardMinor = SpendingRules.netMinor(list)
                CardSpend(
                    card = card,
                    bank = null,
                    monthMinor = cardMinor,
                    count = list.count(SpendingRules::isSpending),
                    instaPayMinor = SpendingRules.netMinor(list.filter { it.categoryId == InstaPay.CATEGORY_ID }),
                    share = if (spent > 0) (cardMinor.toFloat() / spent).coerceIn(0f, 1f) else 0f,
                )
            }.sortedWith(compareByDescending<CardSpend> { it.monthMinor }.thenBy { it.card.nickname }),
            unlinkedMinor = SpendingRules.netMinor(byCard[null].orEmpty()),
            daily = dates.map { SpendingRules.netMinor(byDate[it].orEmpty()) },
            todayIndex = dates.indexOf(todayDate).takeIf { it >= 0 },
            recent = recent.map { it.toItem(cardMap) },
            demoActive = demoActive,
            monthStart = dates.firstOrNull(),
            monthEnd = dates.lastOrNull(),
            today = todayDate,
            daysLeft = dates.count { it >= todayDate }.coerceAtLeast(1),
            estimateMinor = Projection.estimateMinor(spent, elapsedDays, dates.size),
            weekStart = periods.localDate(week.start),
            weekEnd = periods.localDate(week.endExclusive.minusSeconds(1)),
            incomeMinor = monthTx.filter {
                it.categoryId == "income" && it.status == TransactionStatus.SUCCESS && it.type == TransactionType.TRANSFER_IN
            }.sumOf { it.amountBaseMinor ?: 0L },
        )
    }

    val state: StateFlow<HomeUiState> = combine(
        base,
        cards.observeBanks(),
        transactions.observePendingCount(),
        bills.observeOpen(periods.localDate(now)),
    ) { s, banks, pending, open ->
        val bankMap = banks.associateBy { it.id }
        val cardMap = s.cards.associateBy { it.card.id }
        s.copy(
            cards = s.cards.map { it.copy(bank = bankMap[it.card.bankId]) },
            pendingReview = pending,
            bills = open.map { b ->
                val c = cardMap[b.cardId]?.card
                BillUi(b, c?.let { "${it.nickname}" } ?: "••", c?.colorArgb ?: 0xFF2F7BFF)
            },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    fun setBudget(minor: Long) = viewModelScope.launch { budgets.setMonthlyOverall(minor, "EGP") }

    fun loadDemo() = viewModelScope.launch { demo.load() }
}

@Composable
fun HomeScreen(
    onSeeAll: () -> Unit,
    onOpenReview: () -> Unit,
    onOpenCards: () -> Unit = {},
    onOpenTransaction: (Long) -> Unit = {},
    onOpenCard: (Long) -> Unit = {},
    onOpenList: (ListQuery) -> Unit = {},
    onOpenBudgets: () -> Unit = {},
    vm: HomeViewModel = hiltViewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val money = rememberMoneyFormatter()
    val dates = rememberDateFormatter()
    val status = LocalStatusColors.current
    val arabic = isArabic()
    val locale = currentLocale()
    var editBudget by remember { mutableStateOf(false) }

    if (editBudget) {
        BudgetDialog(state.budgetMinor, onDismiss = { editBudget = false }) { vm.setBudget(it); editBudget = false }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("screen_home"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // ---- Header ----
        item {
            Column {
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onBackground)
                state.monthStart?.let {
                    Text(
                        remember(it, locale) { DateTimeFormatter.ofPattern("MMMM yyyy", locale).format(it) },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // ---- Hero: month total + budget ring ----
        item {
            val monthTitle = state.monthStart?.let { remember(it, locale) { DateTimeFormatter.ofPattern("MMMM yyyy", locale).format(it) } }
            HeroPanel(
                mood = moodOf(state.progress),
                onClick = { onOpenList(ListQuery(fromDay = state.monthStart?.toEpochDay(), toDay = state.monthEnd?.toEpochDay(), title = monthTitle)) },
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.home_month_spent), style = MaterialTheme.typography.labelLarge, color = Color.White.copy(alpha = 0.8f))
                        Spacer(Modifier.height(6.dp))
                        AnimatedMoney(state.monthSpentMinor, { money(it) }, MaterialTheme.typography.headlineMedium, Color.White)
                        Spacer(Modifier.height(8.dp))
                        val budget = state.budgetMinor
                        val remaining = state.remainingMinor
                        if (budget != null && remaining != null) {
                            Text(stringResource(R.string.home_budget_of, money(budget)), style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.75f))
                            Text(
                                if (remaining >= 0) stringResource(R.string.home_remaining, money(remaining))
                                else stringResource(R.string.home_over_budget, money(-remaining)),
                                style = MaterialTheme.typography.titleSmall,
                                color = if (remaining >= 0) Color.White else Color(0xFFFFB3BD),
                            )
                        } else {
                            Text(stringResource(R.string.home_no_budget), style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.75f))
                        }
                    }
                    val progress = state.progress
                    if (progress != null) {
                        SpendRing(progress) {
                            Text("${(progress * 100).toInt()}%", color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                if (state.incomeMinor > 0) {
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Column {
                            Text(stringResource(R.string.home_income), style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.75f))
                            Text(money(state.incomeMinor), style = MaterialTheme.typography.titleSmall, color = Color.White)
                        }
                        Column {
                            val left = state.incomeMinor - state.monthSpentMinor
                            Text(stringResource(R.string.home_left_from_income), style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.75f))
                            Text(money(left), style = MaterialTheme.typography.titleSmall, color = if (left >= 0) Color.White else Color(0xFFFFB3BD))
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                val safe = SafeToSpend.perDayMinor(state.budgetMinor, state.monthSpentMinor, state.daysLeft)
                if (safe != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.home_safe_to_spend, money(safe), state.daysLeft),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                state.estimateMinor?.let { est ->
                    Text(
                        stringResource(R.string.home_estimate, money(est)),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.75f),
                    )
                }
                Row {
                    TextButton(onClick = { editBudget = true }) {
                        Text(
                            stringResource(if (state.budgetMinor == null) R.string.home_set_budget else R.string.home_edit_budget),
                            color = Color.White,
                        )
                    }
                    TextButton(onClick = onOpenBudgets) { Text(stringResource(R.string.budgets_title), color = Color.White) }
                }
            }
        }

        if (state.demoActive) item { InfoBanner(stringResource(R.string.demo_banner)) }
        item { AutoTrackingCard() }
        item { NotificationPermissionCard() }
        if (state.pendingReview > 0) item { ReviewBanner(state.pendingReview, onOpenReview) }

        if (state.bills.isNotEmpty()) {
            item {
                SectionCard(title = stringResource(R.string.home_card_bills)) {
                    state.bills.forEachIndexed { i, b ->
                        if (i > 0) Spacer(Modifier.height(12.dp))
                        Column(Modifier.clip(MaterialTheme.shapes.small).clickable { onOpenCard(b.bill.cardId) }) {
                            BillRow(b, money(b.bill.remainingMinor, b.bill.currency), money(b.bill.minDueMinor, b.bill.currency), locale)
                        }
                    }
                }
            }
        }

        // ---- Your cards / accounts (separate rows) ----
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.home_your_cards), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                TextButton(onClick = onOpenCards) { Text(stringResource(R.string.home_manage_cards)) }
            }
            if (state.cards.isEmpty()) {
                Text(stringResource(R.string.home_no_cards), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        listOf(AccountKind.CARD to R.string.home_cards_row, AccountKind.ACCOUNT to R.string.home_accounts_row).forEach { (kind, label) ->
            val group = state.cards.filter { it.card.kind == kind }
            if (group.isNotEmpty()) {
                item(key = "row-$kind") {
                    Column {
                        Text(stringResource(label, group.size), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(8.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(group, key = { it.card.id }) { c ->
                                val sub = listOfNotNull(
                                    c.bank?.let { localized(it.nameEn, it.nameAr, arabic) },
                                    if (c.card.kind == AccountKind.ACCOUNT) stringResource(R.string.account_badge) else null,
                                ).joinToString(" · ")
                                CardVisual(
                                    nickname = c.card.nickname,
                                    subtitle = sub,
                                    last4 = c.card.last4.value,
                                    colorArgb = c.card.colorArgb,
                                    isAccount = c.card.kind == AccountKind.ACCOUNT,
                                    amount = money(c.monthMinor),
                                    caption = stringResource(R.string.home_card_caption, (c.share * 100).toInt(), c.count),
                                    share = c.share,
                                    badge = if (c.instaPayMinor > 0) stringResource(R.string.instapay) else null,
                                    modifier = Modifier.width(290.dp).clip(RoundedCornerShape(22.dp)).clickable { onOpenCard(c.card.id) },
                                )
                            }
                        }
                    }
                }
            }
        }

        // ---- Quick stats ----
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    val todayTitle = stringResource(R.string.stat_today)
                    val weekTitle = stringResource(R.string.stat_week)
                    IconStat(Icons.Rounded.Today, todayTitle, money(state.todayMinor), MaterialTheme.colorScheme.primary, Modifier.weight(1f)) {
                        onOpenList(ListQuery(fromDay = state.today?.toEpochDay(), toDay = state.today?.toEpochDay(), title = todayTitle))
                    }
                    IconStat(Icons.Rounded.DateRange, weekTitle, money(state.weekMinor), Palette.Cyan, Modifier.weight(1f)) {
                        onOpenList(ListQuery(fromDay = state.weekStart?.toEpochDay(), toDay = state.weekEnd?.toEpochDay(), title = weekTitle))
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    val instaTitle = stringResource(R.string.instapay)
                    IconStat(Icons.Rounded.Bolt, stringResource(R.string.stat_instapay, state.instaPayCount), money(state.instaPayMinor), Palette.Violet, Modifier.weight(1f)) {
                        onOpenList(ListQuery(categoryId = "instapay", fromDay = state.monthStart?.toEpochDay(), toDay = state.monthEnd?.toEpochDay(), title = instaTitle))
                    }
                    IconStat(Icons.Rounded.Insights, stringResource(R.string.stat_avg_daily), money(state.avgDailyMinor), status.good, Modifier.weight(1f))
                }
            }
        }

        // ---- Spending by card ----
        val cardEntries = state.cards.filter { it.monthMinor != 0L }.map {
            BreakdownEntry(it.card.id.toString(), it.card.nickname, it.monthMinor, it.card.colorArgb)
        }
        if (cardEntries.isNotEmpty()) {
            item {
                SectionCard(title = stringResource(R.string.analytics_by_card)) {
                    val unlinked = state.unlinkedMinor
                    val unknownLabel = stringResource(R.string.unknown_card)
                    BreakdownList(
                        if (unlinked != 0L) cardEntries + BreakdownEntry("none", unknownLabel, unlinked, 0xFF5C6B84) else cardEntries,
                        money,
                    ) { e -> e.key.toLongOrNull()?.let(onOpenCard) }
                }
            }
        }

        if (state.daily.any { it != 0L }) {
            item {
                SectionCard(title = stringResource(R.string.home_daily_chart)) {
                    val peak = state.daily.maxOrNull() ?: 0L
                    BarChart(
                        values = state.daily,
                        highlightIndex = state.todayIndex,
                        contentDescription = stringResource(R.string.chart_description, money(peak)),
                        onBarClick = { i ->
                            state.monthStart?.plusDays(i.toLong())?.let { d ->
                                onOpenList(ListQuery(fromDay = d.toEpochDay(), toDay = d.toEpochDay(), title = dates.header(d)))
                            }
                        },
                    )
                    Text(stringResource(R.string.chart_tap_hint), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        if (!state.loading && state.recent.isEmpty()) {
            item {
                EmptyState(
                    title = stringResource(R.string.empty_title),
                    body = stringResource(R.string.empty_body),
                    actionLabel = stringResource(R.string.load_demo),
                    onAction = { vm.loadDemo() },
                )
            }
        } else if (state.recent.isNotEmpty()) {
            item {
                SectionCard(
                    title = stringResource(R.string.home_recent),
                    action = { TextButton(onClick = onSeeAll) { Text(stringResource(R.string.see_all)) } },
                ) {
                    state.recent.forEach { item -> TransactionRow(item, money, dates, Modifier.clickable { onOpenTransaction(item.id) }) }
                }
            }
        }

        item { Spacer(Modifier.padding(bottom = 8.dp)) }
    }
}

@Composable
private fun BillRow(b: BillUi, remaining: String, minimum: String, locale: java.util.Locale) {
    val status = LocalStatusColors.current
    val today = LocalDate.now()
    val days = java.time.temporal.ChronoUnit.DAYS.between(today, b.bill.dueDate)
    val dueText = remember(b.bill.dueDate, locale) {
        DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM).withLocale(locale).format(b.bill.dueDate)
    }
    val urgent = days <= 3
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(b.cardName, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Text(remaining, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        }
        Text(
            when {
                days < 0 -> stringResource(R.string.bill_overdue, dueText)
                days == 0L -> stringResource(R.string.bill_due_today)
                else -> stringResource(R.string.bill_due_in, days.toInt(), dueText)
            } + " · " + stringResource(R.string.bill_minimum, minimum),
            style = MaterialTheme.typography.bodySmall,
            color = if (urgent) status.critical else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val total = b.bill.totalMinor.coerceAtLeast(1)
        Spacer(Modifier.height(6.dp))
        androidx.compose.material3.LinearProgressIndicator(
            progress = { (b.bill.paidMinor.toFloat() / total).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
