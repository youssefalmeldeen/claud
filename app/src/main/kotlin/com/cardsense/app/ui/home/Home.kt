package com.cardsense.app.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.cardsense.app.R
import com.cardsense.app.ui.common.BarChart
import com.cardsense.app.ui.common.BudgetBar
import com.cardsense.app.ui.common.BudgetDialog
import com.cardsense.app.ui.common.EmptyState
import com.cardsense.app.ui.common.InfoBanner
import com.cardsense.app.ui.common.ReviewBanner
import com.cardsense.app.sms.AutoTrackingCard
import com.cardsense.app.ui.common.SectionCard
import com.cardsense.app.ui.common.StatTile
import com.cardsense.app.ui.common.TransactionItem
import com.cardsense.app.ui.common.TransactionRow
import com.cardsense.app.ui.common.rememberDateFormatter
import com.cardsense.app.ui.common.rememberMoneyFormatter
import com.cardsense.app.ui.common.toItem
import com.cardsense.app.ui.theme.LocalStatusColors
import com.cardsense.core.calc.SpendingRules
import com.cardsense.core.time.Period
import com.cardsense.core.time.PeriodCalculator
import com.cardsense.data.repo.BudgetRepository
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
import javax.inject.Inject

data class HomeUiState(
    val loading: Boolean = true,
    val monthSpentMinor: Long = 0,
    val budgetMinor: Long? = null,
    val todayMinor: Long = 0,
    val weekMinor: Long = 0,
    val monthCount: Int = 0,
    val avgDailyMinor: Long = 0,
    val topCard: String? = null,
    val daily: List<Long> = emptyList(),
    val todayIndex: Int? = null,
    val recent: List<TransactionItem> = emptyList(),
    val demoActive: Boolean = false,
    val pendingReview: Int = 0,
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
    clock: Clock,
    periods: PeriodCalculator,
) : ViewModel() {

    // Periods are fixed when the screen opens; Phase 4 adds midnight/month rollover.
    private val now = clock.instant()
    private val month = periods.month(now)
    private val week = periods.week(now)
    private val today = periods.day(now)
    private val window = Period(minOf(month.start, week.start), maxOf(month.endExclusive, week.endExclusive))

    val state: StateFlow<HomeUiState> = combine(
        transactions.observeBetween(window),
        budgets.observeMonthlyOverall(),
        cards.observeCards(),
        transactions.observeRecent(5),
        demo.observeActive(),
    ) { txns, budget, cardList, recent, demoActive ->
        val cardMap = cardList.associateBy { it.id }
        val monthTx = txns.filter { it.occurredAt in month }
        val spent = SpendingRules.netMinor(monthTx)
        val dates = periods.datesIn(month)
        val byDate = monthTx.groupBy { periods.localDate(it.occurredAt) }
        val todayDate = periods.localDate(now)
        val elapsedDays = dates.count { it <= todayDate }.coerceAtLeast(1)
        val topCard = monthTx.filter(SpendingRules::isSpending)
            .groupBy { it.cardId }
            .filterKeys { it != null }
            .maxByOrNull { (_, list) -> SpendingRules.netMinor(list) }
            ?.key?.let { cardMap[it]?.nickname }

        HomeUiState(
            loading = false,
            monthSpentMinor = spent,
            budgetMinor = budget?.limitMinor,
            todayMinor = SpendingRules.netMinor(txns.filter { it.occurredAt in today }),
            weekMinor = SpendingRules.netMinor(txns.filter { it.occurredAt in week }),
            monthCount = monthTx.count(SpendingRules::isSpending),
            avgDailyMinor = spent / elapsedDays,
            topCard = topCard,
            daily = dates.map { SpendingRules.netMinor(byDate[it].orEmpty()) },
            todayIndex = dates.indexOf(todayDate).takeIf { it >= 0 },
            recent = recent.map { it.toItem(cardMap) },
            demoActive = demoActive,
        )
    }.combine(transactions.observePendingCount()) { s, pending -> s.copy(pendingReview = pending) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    fun setBudget(minor: Long) = viewModelScope.launch { budgets.setMonthlyOverall(minor, "EGP") }

    fun loadDemo() = viewModelScope.launch { demo.load() }
}

@Composable
fun HomeScreen(onSeeAll: () -> Unit, onOpenReview: () -> Unit, vm: HomeViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val money = rememberMoneyFormatter()
    val dates = rememberDateFormatter()
    val status = LocalStatusColors.current
    var editBudget by remember { mutableStateOf(false) }

    if (editBudget) {
        BudgetDialog(state.budgetMinor, onDismiss = { editBudget = false }) { vm.setBudget(it); editBudget = false }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("screen_home"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
        }
        if (state.demoActive) item { InfoBanner(stringResource(R.string.demo_banner)) }
        item { AutoTrackingCard() }
        if (state.pendingReview > 0) item { ReviewBanner(state.pendingReview, onOpenReview) }

        item {
            SectionCard {
                Text(stringResource(R.string.home_month_spent), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(6.dp))
                Text(money(state.monthSpentMinor), style = MaterialTheme.typography.displaySmall)
                Spacer(Modifier.height(14.dp))
                val budget = state.budgetMinor
                val progress = state.progress
                val remaining = state.remainingMinor
                if (budget != null && progress != null && remaining != null) {
                    BudgetBar(progress)
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth()) {
                        Text(
                            "${(progress * 100).toInt()}% · " + stringResource(R.string.home_budget_of, money(budget)),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { editBudget = true }) { Text(stringResource(R.string.home_edit_budget)) }
                    }
                    Text(
                        if (remaining >= 0) stringResource(R.string.home_remaining, money(remaining))
                        else stringResource(R.string.home_over_budget, money(-remaining)),
                        style = MaterialTheme.typography.titleSmall,
                        color = if (remaining >= 0) MaterialTheme.colorScheme.onSurface else status.critical,
                    )
                } else {
                    Row(Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.home_no_budget), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                        TextButton(onClick = { editBudget = true }) { Text(stringResource(R.string.home_set_budget)) }
                    }
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatTile(stringResource(R.string.stat_today), money(state.todayMinor), Modifier.weight(1f))
                    StatTile(stringResource(R.string.stat_week), money(state.weekMinor), Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatTile(stringResource(R.string.stat_avg_daily), money(state.avgDailyMinor), Modifier.weight(1f))
                    StatTile(stringResource(R.string.stat_count), state.monthCount.toString(), Modifier.weight(1f))
                }
                state.topCard?.let { StatTile(stringResource(R.string.stat_top_card), it, Modifier.fillMaxWidth()) }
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
                    )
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
                    state.recent.forEach { TransactionRow(it, money, dates) }
                }
            }
        }
    }
}
