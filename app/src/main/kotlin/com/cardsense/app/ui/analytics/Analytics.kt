package com.cardsense.app.ui.analytics

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.TrendingDown
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
import com.cardsense.app.ui.common.SectionCard
import com.cardsense.app.ui.common.categoryColor
import com.cardsense.app.ui.common.categoryIcon
import com.cardsense.app.ui.common.currentLocale
import com.cardsense.app.ui.common.isArabic
import com.cardsense.app.ui.common.localized
import com.cardsense.app.ui.common.rememberDateFormatter
import com.cardsense.app.ui.common.rememberMoneyFormatter
import com.cardsense.app.ui.theme.LocalStatusColors
import com.cardsense.app.ui.transactions.ListQuery
import com.cardsense.core.calc.SpendingRules
import com.cardsense.core.insight.Projection
import com.cardsense.core.insight.Recurring
import com.cardsense.core.insight.RecurringDetector
import com.cardsense.core.insight.UnusualDetector
import com.cardsense.core.model.Card
import com.cardsense.core.model.Category
import com.cardsense.core.model.Transaction
import com.cardsense.core.time.Period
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
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import javax.inject.Inject

/** One pay cycle in the trend chart. */
data class CycleTotal(val start: LocalDate, val end: LocalDate, val minor: Long)

data class AnalyticsUiState(
    val loading: Boolean = true,
    val netMinor: Long = 0,
    val previousMinor: Long = 0,
    val estimateMinor: Long? = null,
    val daily: List<Long> = emptyList(),
    val monthDates: List<LocalDate> = emptyList(),
    /** This cycle's transactions. */
    val transactions: List<Transaction> = emptyList(),
    /** Per-category totals of the previous cycle, for "vs last month". */
    val previousByCategory: Map<String?, Long> = emptyMap(),
    val cycles: List<CycleTotal> = emptyList(),
    val recurring: List<Recurring> = emptyList(),
    val unusual: List<Transaction> = emptyList(),
    val cards: List<Card> = emptyList(),
    val categories: List<Category> = emptyList(),
) {
    /** Percent change vs the previous cycle, or null when there is nothing to compare. */
    val changePct: Int? get() = if (previousMinor > 0) ((netMinor - previousMinor) * 100 / previousMinor).toInt() else null
}

@HiltViewModel
class AnalyticsViewModel @Inject constructor(
    transactions: TransactionRepository,
    cards: CardRepository,
    categories: CategoryRepository,
    clock: Clock,
    periods: PeriodCalculator,
) : ViewModel() {
    private val now = clock.instant()
    private val month = periods.month(now)
    /** This cycle and the 5 before it, newest last. */
    private val cycles: List<Period> = generateSequence(month) { periods.month(it.start.minusSeconds(1)) }.take(6).toList().reversed()
    private val window = Period(cycles.first().start, month.endExclusive)

    val state: StateFlow<AnalyticsUiState> = combine(
        transactions.observeBetween(window),
        cards.observeCards(),
        categories.observeAll(),
    ) { all, cardList, cats ->
        val current = all.filter { it.occurredAt in month }
        val previous = all.filter { it.occurredAt in cycles[cycles.size - 2] }
        val byDate = current.groupBy { periods.localDate(it.occurredAt) }
        val dates = periods.datesIn(month)
        val today = periods.localDate(now)
        val spent = SpendingRules.netMinor(current)
        val ninetyDaysAgo = now.minusSeconds(90L * 86_400)
        AnalyticsUiState(
            loading = false,
            netMinor = spent,
            previousMinor = SpendingRules.netMinor(previous),
            estimateMinor = Projection.estimateMinor(spent, dates.count { it <= today }, dates.size),
            daily = dates.map { SpendingRules.netMinor(byDate[it].orEmpty()) },
            monthDates = dates,
            transactions = current,
            previousByCategory = previous.groupBy { it.categoryId }.mapValues { (_, l) -> SpendingRules.netMinor(l) },
            cycles = cycles.map { p ->
                CycleTotal(periods.localDate(p.start), periods.localDate(p.endExclusive.minusSeconds(1)), SpendingRules.netMinor(all.filter { it.occurredAt in p }))
            },
            recurring = RecurringDetector.detect(all, periods.zone),
            unusual = UnusualDetector.unusual(current, all.filter { it.occurredAt >= ninetyDaysAgo }).sortedByDescending { it.amount.minor }.take(5),
            cards = cardList,
            categories = cats,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AnalyticsUiState())
}

@Composable
fun AnalyticsScreen(
    onOpenCard: (Long) -> Unit = {},
    onOpenList: (ListQuery) -> Unit = {},
    onOpenTransaction: (Long) -> Unit = {},
    vm: AnalyticsViewModel = hiltViewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val money = rememberMoneyFormatter()
    val dates = rememberDateFormatter()
    val arabic = isArabic()
    val locale = currentLocale()
    val status = LocalStatusColors.current
    val unknownCard = stringResource(R.string.unknown_card)
    val uncategorized = stringResource(R.string.uncategorized)
    val monthFrom = state.monthDates.firstOrNull()?.toEpochDay()
    val monthTo = state.monthDates.lastOrNull()?.toEpochDay()

    val cardMap = state.cards.associateBy { it.id }
    val byCard = state.transactions.groupBy { it.cardId }
        .map { (id, list) ->
            val card = id?.let { cardMap[it] }
            BreakdownEntry(id?.toString() ?: "none", card?.let { "${it.nickname} · ${it.last4.value}" } ?: unknownCard, SpendingRules.netMinor(list), card?.colorArgb ?: 0xFF5C6B84)
        }
        .filter { it.minor > 0L }
        .sortedByDescending { it.minor }
    val catMap = state.categories.associateBy { it.id }
    val byCategory = state.transactions.groupBy { it.categoryId }
        .map { (id, list) ->
            val cat = id?.let { catMap[it] }
            BreakdownEntry(id ?: "none", cat?.let { localized(it.nameEn, it.nameAr, arabic) } ?: uncategorized, SpendingRules.netMinor(list), categoryColor(id).toArgb().toLong() and 0xFFFFFFFFL)
        }
        .filter { it.minor > 0L }
        .sortedByDescending { it.minor }

    LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("screen_analytics"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (!state.loading && state.cycles.all { it.minor == 0L }) {
            item { EmptyState(stringResource(R.string.empty_title), stringResource(R.string.empty_body), null, {}) }
            return@LazyColumn
        }

        // ---- This cycle vs last ----
        item {
            SectionCard(title = stringResource(R.string.analytics_month_total)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(money(state.netMinor), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    state.changePct?.let { pct ->
                        val up = pct > 0
                        Icon(if (up) Icons.Rounded.TrendingUp else Icons.Rounded.TrendingDown, contentDescription = null, tint = if (up) status.critical else status.good)
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.analytics_vs_last, (if (up) "+" else "") + pct), color = if (up) status.critical else status.good, style = MaterialTheme.typography.labelLarge)
                    }
                }
                Text(stringResource(R.string.analytics_last_cycle, money(state.previousMinor)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                state.estimateMinor?.let {
                    Text(stringResource(R.string.home_estimate, money(it)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.height(12.dp))
                BarChart(
                    values = state.daily,
                    highlightIndex = null,
                    contentDescription = stringResource(R.string.chart_description, money(state.daily.maxOrNull() ?: 0L)),
                    onBarClick = { i ->
                        state.monthDates.getOrNull(i)?.let { d -> onOpenList(ListQuery(fromDay = d.toEpochDay(), toDay = d.toEpochDay(), title = dates.header(d))) }
                    },
                )
                Text(stringResource(R.string.chart_tap_hint), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        // ---- Where the money went (donut) ----
        if (byCategory.isNotEmpty()) item {
            SectionCard(title = stringResource(R.string.analytics_by_category)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Donut(byCategory.map { it.minor to Color(it.colorArgb) }, Modifier.size(140.dp))
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        val total = byCategory.sumOf { it.minor }.coerceAtLeast(1)
                        byCategory.take(6).forEach { e ->
                            Row(
                                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable {
                                    if (e.key != "none") onOpenList(ListQuery(categoryId = e.key, fromDay = monthFrom, toDay = monthTo, title = e.label))
                                },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(Modifier.size(10.dp).clip(CircleShape).background(Color(e.colorArgb)))
                                Spacer(Modifier.width(6.dp))
                                Text(e.label, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                Text("${e.minor * 100 / total}%", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                // Category change vs last cycle.
                byCategory.forEach { e ->
                    val prev = state.previousByCategory[if (e.key == "none") null else e.key] ?: 0L
                    val diff = e.minor - prev
                    Row(
                        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
                            .clickable { if (e.key != "none") onOpenList(ListQuery(categoryId = e.key, fromDay = monthFrom, toDay = monthTo, title = e.label)) }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(categoryIcon(if (e.key == "none") null else e.key), contentDescription = null, tint = Color(e.colorArgb), modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(e.label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Column(horizontalAlignment = Alignment.End) {
                            Text(money(e.minor), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            if (prev > 0 || diff != 0L) {
                                Text(
                                    (if (diff >= 0) "+" else "−") + money(kotlin.math.abs(diff)),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (diff > 0) status.critical else status.good,
                                )
                            }
                        }
                    }
                }
            }
        }

        // ---- 6-cycle trend ----
        if (state.cycles.size > 1) item {
            SectionCard(title = stringResource(R.string.analytics_trend)) {
                val fmt = remember(locale) { DateTimeFormatter.ofPattern("MMM", locale) }
                BarChart(
                    values = state.cycles.map { it.minor },
                    highlightIndex = state.cycles.lastIndex,
                    contentDescription = stringResource(R.string.analytics_trend),
                    onBarClick = { i ->
                        state.cycles.getOrNull(i)?.let { c ->
                            onOpenList(ListQuery(fromDay = c.start.toEpochDay(), toDay = c.end.toEpochDay(), title = fmt.format(c.start)))
                        }
                    },
                )
                Row(Modifier.fillMaxWidth()) {
                    state.cycles.forEach { c ->
                        Text(fmt.format(c.start), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f), maxLines = 1)
                    }
                }
            }
        }

        if (byCard.isNotEmpty()) item {
            SectionCard(title = stringResource(R.string.analytics_by_card)) {
                BreakdownList(byCard, money) { e -> e.key.toLongOrNull()?.let(onOpenCard) }
            }
        }

        // ---- Subscriptions & repeating bills ----
        if (state.recurring.isNotEmpty()) item {
            SectionCard(title = stringResource(R.string.analytics_recurring)) {
                state.recurring.forEach { r ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Autorenew, contentDescription = null, tint = categoryColor(r.categoryId), modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(r.merchant, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(stringResource(R.string.analytics_recurring_next, dates.short(r.nextDate), r.months), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(money(r.typicalMinor), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    }
                }
                val monthly = state.recurring.sumOf { it.typicalMinor }
                Text(stringResource(R.string.analytics_recurring_total, money(monthly)), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
        }

        // ---- Unusual purchases ----
        if (state.unusual.isNotEmpty()) item {
            SectionCard(title = stringResource(R.string.analytics_unusual)) {
                Text(stringResource(R.string.analytics_unusual_help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                state.unusual.forEach { t ->
                    Row(
                        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable { onOpenTransaction(t.id) }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = status.warning, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(t.merchantDisplay, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(dates.dayTime(t.occurredAt), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(money(t.amount.minor, t.amount.currency), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

/** Animated donut: one arc per slice, in order, with small gaps. */
@Composable
private fun Donut(slices: List<Pair<Long, Color>>, modifier: Modifier = Modifier) {
    val total = slices.sumOf { it.first }.coerceAtLeast(1).toFloat()
    val sweep = remember { Animatable(0f) }
    LaunchedEffect(slices) { sweep.snapTo(0f); sweep.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) }
    val track = MaterialTheme.colorScheme.surfaceVariant
    Canvas(modifier) {
        val stroke = size.minDimension * 0.18f
        val inset = stroke / 2
        val arcSize = Size(size.width - stroke, size.height - stroke)
        drawArc(track, 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
        var start = -90f
        slices.forEach { (minor, color) ->
            val angle = 360f * (minor / total) * sweep.value
            if (angle > 1.5f) {
                drawArc(color, start, angle - 1.5f, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Butt))
            }
            start += angle
        }
    }
}
