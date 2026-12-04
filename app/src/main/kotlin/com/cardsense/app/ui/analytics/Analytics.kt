package com.cardsense.app.ui.analytics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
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
import com.cardsense.app.ui.common.BarChart
import com.cardsense.app.ui.common.BreakdownEntry
import com.cardsense.app.ui.common.BreakdownList
import com.cardsense.app.ui.common.EmptyState
import com.cardsense.app.ui.common.InfoBanner
import com.cardsense.app.ui.common.SectionCard
import com.cardsense.app.ui.common.isArabic
import com.cardsense.app.ui.common.localized
import com.cardsense.app.ui.common.rememberMoneyFormatter
import com.cardsense.core.calc.SpendingRules
import com.cardsense.core.model.Card
import com.cardsense.core.model.Category
import com.cardsense.core.model.Transaction
import com.cardsense.core.time.PeriodCalculator
import com.cardsense.data.repo.CardRepository
import com.cardsense.data.repo.CategoryRepository
import com.cardsense.data.repo.TransactionRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import java.time.Clock
import javax.inject.Inject

data class AnalyticsUiState(
    val loading: Boolean = true,
    val netMinor: Long = 0,
    val daily: List<Long> = emptyList(),
    val transactions: List<Transaction> = emptyList(),
    val cards: List<Card> = emptyList(),
    val categories: List<Category> = emptyList(),
)

@HiltViewModel
class AnalyticsViewModel @Inject constructor(
    transactions: TransactionRepository,
    cards: CardRepository,
    categories: CategoryRepository,
    clock: Clock,
    periods: PeriodCalculator,
) : ViewModel() {
    private val month = periods.month(clock.instant())

    val state: StateFlow<AnalyticsUiState> = combine(
        transactions.observeBetween(month),
        cards.observeCards(),
        categories.observeAll(),
    ) { txns, cardList, cats ->
        val byDate = txns.groupBy { periods.localDate(it.occurredAt) }
        AnalyticsUiState(
            loading = false,
            netMinor = SpendingRules.netMinor(txns),
            daily = periods.datesIn(month).map { SpendingRules.netMinor(byDate[it].orEmpty()) },
            transactions = txns,
            cards = cardList,
            categories = cats,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AnalyticsUiState())
}

@Composable
fun AnalyticsScreen(vm: AnalyticsViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val money = rememberMoneyFormatter()
    val arabic = isArabic()
    val unknownCard = stringResource(R.string.unknown_card)
    val uncategorized = stringResource(R.string.uncategorized)

    // Grouping needs localized labels, so it is done here rather than in the ViewModel.
    val cardMap = state.cards.associateBy { it.id }
    val byCard = state.transactions.groupBy { it.cardId }
        .map { (id, list) ->
            val card = id?.let { cardMap[it] }
            BreakdownEntry(id?.toString() ?: "none", card?.let { "${it.nickname} · ${it.last4.value}" } ?: unknownCard, SpendingRules.netMinor(list), card?.colorArgb ?: 0xFF5C6B84)
        }
        .filter { it.minor != 0L }
        .sortedByDescending { it.minor }
    val catMap = state.categories.associateBy { it.id }
    val byCategory = state.transactions.groupBy { it.categoryId }
        .map { (id, list) ->
            val cat = id?.let { catMap[it] }
            BreakdownEntry(id ?: "none", cat?.let { localized(it.nameEn, it.nameAr, arabic) } ?: uncategorized, SpendingRules.netMinor(list), cat?.colorArgb ?: 0xFF5C6B84)
        }
        .filter { it.minor != 0L }
        .sortedByDescending { it.minor }

    LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("screen_analytics"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item { InfoBanner(stringResource(R.string.analytics_prototype)) }
        if (!state.loading && state.transactions.isEmpty()) {
            item { EmptyState(stringResource(R.string.empty_title), stringResource(R.string.empty_body), null, {}) }
            return@LazyColumn
        }
        item {
            SectionCard(title = stringResource(R.string.analytics_month_total)) {
                Text(money(state.netMinor), style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(12.dp))
                BarChart(
                    values = state.daily,
                    highlightIndex = null,
                    contentDescription = stringResource(R.string.chart_description, money(state.daily.maxOrNull() ?: 0L)),
                )
            }
        }
        if (byCard.isNotEmpty()) item {
            SectionCard(title = stringResource(R.string.analytics_by_card)) { BreakdownList(byCard, money) }
        }
        if (byCategory.isNotEmpty()) item {
            SectionCard(title = stringResource(R.string.analytics_by_category)) { BreakdownList(byCategory, money) }
        }
    }
}
