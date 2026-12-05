@file:OptIn(ExperimentalLayoutApi::class)

package com.cardsense.app.ui.budgets

import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.cardsense.app.R
import com.cardsense.app.ui.common.SectionCard
import com.cardsense.app.ui.common.categoryColor
import com.cardsense.app.ui.common.categoryIcon
import com.cardsense.app.ui.common.isArabic
import com.cardsense.app.ui.common.localized
import com.cardsense.app.ui.common.rememberMoneyFormatter
import com.cardsense.app.ui.theme.LocalStatusColors
import com.cardsense.core.calc.SpendingRules
import com.cardsense.core.insight.SafeToSpend
import com.cardsense.core.model.Budget
import com.cardsense.core.model.BudgetScope
import com.cardsense.core.model.Card
import com.cardsense.core.model.Category
import com.cardsense.core.model.Digits
import com.cardsense.core.model.Money
import com.cardsense.core.time.PeriodCalculator
import com.cardsense.data.repo.BudgetRepository
import com.cardsense.data.repo.CardRepository
import com.cardsense.data.repo.CategoryRepository
import com.cardsense.data.repo.SettingsRepository
import com.cardsense.data.repo.TransactionRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Clock
import javax.inject.Inject

data class BudgetLine(val budget: Budget, val spentMinor: Long) {
    val progress: Float get() = if (budget.limitMinor > 0) spentMinor.toFloat() / budget.limitMinor else 0f
}

data class BudgetsUi(
    val loading: Boolean = true,
    val lines: List<BudgetLine> = emptyList(),
    val categories: List<Category> = emptyList(),
    val cards: List<Card> = emptyList(),
    val thresholds: List<Int> = listOf(80, 100),
    val daysLeft: Int = 1,
)

@HiltViewModel
class BudgetsViewModel @Inject constructor(
    private val budgets: BudgetRepository,
    transactions: TransactionRepository,
    categories: CategoryRepository,
    cards: CardRepository,
    private val settings: SettingsRepository,
    periods: PeriodCalculator,
    clock: Clock,
) : ViewModel() {
    private val now = clock.instant()
    private val month = periods.month(now)
    private val daysLeft = periods.datesIn(month).count { it >= periods.localDate(now) }

    val ui: StateFlow<BudgetsUi> = combine(
        budgets.observeAll(),
        transactions.observeBetween(month),
        categories.observeAll(),
        cards.observeCards(),
        settings.alertThresholds,
    ) { list, txns, cats, cardList, levels ->
        BudgetsUi(
            loading = false,
            lines = list.map { b ->
                val scoped = when (b.scope) {
                    BudgetScope.OVERALL -> txns
                    BudgetScope.CATEGORY -> txns.filter { it.categoryId == b.scopeRefId }
                    BudgetScope.CARD -> txns.filter { it.cardId?.toString() == b.scopeRefId }
                }
                BudgetLine(b, SpendingRules.netMinor(scoped))
            },
            categories = cats.filter { it.id != "income" },
            cards = cardList.filter { !it.isDemo },
            thresholds = levels,
            daysLeft = daysLeft,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BudgetsUi())

    fun save(scope: BudgetScope, ref: String, minor: Long) = viewModelScope.launch { budgets.setMonthly(scope, ref, minor) }
    fun delete(budget: Budget) = viewModelScope.launch { budgets.delete(budget) }
    fun toggleThreshold(level: Int) = viewModelScope.launch {
        val current = ui.value.thresholds
        val next = if (level in current) current - level else current + level
        settings.setAlertThresholds(next.ifEmpty { listOf(100) })
    }
}

/** What a budget is for, as the editor dialog sees it. */
private data class Target(val scope: BudgetScope, val ref: String)

@Composable
fun BudgetsScreen(onBack: () -> Unit, vm: BudgetsViewModel = hiltViewModel()) {
    val s by vm.ui.collectAsStateWithLifecycle()
    val money = rememberMoneyFormatter()
    val arabic = isArabic()
    val status = LocalStatusColors.current
    var editing by remember { mutableStateOf<Pair<Target, Long?>?>(null) }
    var adding by remember { mutableStateOf(false) }

    fun labelOf(b: Budget): String = when (b.scope) {
        BudgetScope.OVERALL -> ""
        BudgetScope.CATEGORY -> s.categories.firstOrNull { it.id == b.scopeRefId }?.let { localized(it.nameEn, it.nameAr, arabic) } ?: b.scopeRefId
        BudgetScope.CARD -> s.cards.firstOrNull { it.id.toString() == b.scopeRefId }?.let { "${it.nickname} ••${it.last4.value}" } ?: "••"
    }

    Column(Modifier.fillMaxSize().testTag("screen_budgets")) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.back)) }
            Text(stringResource(R.string.budgets_title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            IconButton(onClick = { adding = true }) { Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.budget_add)) }
        }
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!s.loading && s.lines.isEmpty()) {
                item { Text(stringResource(R.string.budgets_empty), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            items(s.lines, key = { it.budget.id }) { line ->
                val b = line.budget
                val color = when (b.scope) {
                    BudgetScope.OVERALL -> MaterialTheme.colorScheme.primary
                    BudgetScope.CATEGORY -> categoryColor(b.scopeRefId)
                    BudgetScope.CARD -> s.cards.firstOrNull { it.id.toString() == b.scopeRefId }?.let { Color(it.colorArgb) } ?: MaterialTheme.colorScheme.primary
                }
                val barColor = when {
                    line.progress >= 1f -> status.critical
                    line.progress >= 0.8f -> status.warning
                    else -> color
                }
                SectionCard(modifier = Modifier.clickable { editing = Target(b.scope, b.scopeRefId) to b.limitMinor }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            when (b.scope) {
                                BudgetScope.OVERALL -> Icons.Rounded.Savings
                                BudgetScope.CATEGORY -> categoryIcon(b.scopeRefId)
                                BudgetScope.CARD -> Icons.Rounded.CreditCard
                            },
                            contentDescription = null,
                            tint = color,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            if (b.scope == BudgetScope.OVERALL) stringResource(R.string.budget_overall) else labelOf(b),
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.weight(1f),
                        )
                        Text("${(line.progress * 100).toInt()}%", style = MaterialTheme.typography.titleSmall, color = barColor, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { line.progress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(8.dp),
                        color = barColor,
                    )
                    Spacer(Modifier.height(6.dp))
                    val left = b.limitMinor - line.spentMinor
                    Text(
                        stringResource(R.string.budget_line, money(line.spentMinor), money(b.limitMinor)) + " · " +
                            if (left >= 0) stringResource(R.string.budget_left_per_day, money(SafeToSpend.perDayMinor(b.limitMinor, line.spentMinor, s.daysLeft) ?: 0))
                            else stringResource(R.string.home_over_budget, money(-left)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item {
                SectionCard(title = stringResource(R.string.budget_alert_levels)) {
                    Text(stringResource(R.string.budget_alert_levels_help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(50, 75, 80, 90, 100, 120).forEach { lvl ->
                            FilterChip(selected = lvl in s.thresholds, onClick = { vm.toggleThreshold(lvl) }, label = { Text("$lvl%") })
                        }
                    }
                }
            }
        }
    }

    if (adding) {
        AddBudgetDialog(
            categories = s.categories,
            cards = s.cards,
            arabic = arabic,
            onDismiss = { adding = false },
        ) { target -> adding = false; editing = target to null }
    }
    editing?.let { (target, current) ->
        AmountDialog(
            current = current,
            onDismiss = { editing = null },
            onDelete = if (current != null) ({
                s.lines.firstOrNull { it.budget.scope == target.scope && it.budget.scopeRefId == target.ref }?.let { vm.delete(it.budget) }
                editing = null
            }) else null,
        ) { minor -> vm.save(target.scope, target.ref, minor); editing = null }
    }
}

@Composable
private fun AddBudgetDialog(categories: List<Category>, cards: List<Card>, arabic: Boolean, onDismiss: () -> Unit, onPick: (Target) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.budget_add)) },
        text = {
            // Not a LazyColumn: dialogs measure intrinsics, which lazy lists do not support.
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FilterChip(selected = false, onClick = { onPick(Target(BudgetScope.OVERALL, "")) }, label = { Text(stringResource(R.string.budget_overall)) })
                Text(stringResource(R.string.budget_for_category), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    categories.forEach { c ->
                        FilterChip(
                            selected = false,
                            onClick = { onPick(Target(BudgetScope.CATEGORY, c.id)) },
                            label = { Text(localized(c.nameEn, c.nameAr, arabic)) },
                            leadingIcon = { Icon(categoryIcon(c.id), contentDescription = null, tint = categoryColor(c.id), modifier = Modifier.size(18.dp)) },
                        )
                    }
                }
                if (cards.isNotEmpty()) {
                    Text(stringResource(R.string.budget_for_card), style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        cards.forEach { c ->
                            FilterChip(selected = false, onClick = { onPick(Target(BudgetScope.CARD, c.id.toString())) }, label = { Text("${c.nickname} ••${c.last4.value}") })
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun AmountDialog(current: Long?, onDismiss: () -> Unit, onDelete: (() -> Unit)?, onSave: (Long) -> Unit) {
    var text by remember { mutableStateOf(current?.let { Money(it, "EGP").toMajor().stripTrailingZeros().toPlainString() } ?: "") }
    var error by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.budget_dialog_title)) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it; error = false },
                singleLine = true,
                isError = error,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                supportingText = if (error) ({ Text(stringResource(R.string.budget_error)) }) else null,
            )
        },
        confirmButton = {
            TextButton(onClick = {
                val minor = Digits.normalizeAmountInput(text)?.let { runCatching { Money.parse(it, "EGP").minor }.getOrNull() }
                if (minor == null || minor <= 0) error = true else onSave(minor)
            }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            Row {
                if (onDelete != null) TextButton(onClick = onDelete) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            }
        },
    )
}
