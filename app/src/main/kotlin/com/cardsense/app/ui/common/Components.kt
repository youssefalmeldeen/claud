package com.cardsense.app.ui.common

import androidx.compose.foundation.Canvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.cardsense.app.R
import com.cardsense.app.ui.theme.LocalStatusColors
import com.cardsense.core.model.Digits
import com.cardsense.core.model.Money
import com.cardsense.core.model.TransactionStatus
import com.cardsense.core.model.TransactionType
import kotlin.math.max

@Composable
fun SectionCard(
    modifier: Modifier = Modifier,
    title: String? = null,
    action: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(18.dp)) {
            if (title != null || action != null) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (title != null) {
                        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    }
                    action?.invoke()
                }
                Spacer(Modifier.height(12.dp))
            }
            content()
        }
    }
}

@Composable
fun StatTile(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            Spacer(Modifier.height(4.dp))
            Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Progress bar coloured by how much of the budget is used: <75% blue, <90% amber, beyond red. */
@Composable
fun BudgetBar(progress: Float, modifier: Modifier = Modifier) {
    val status = LocalStatusColors.current
    val color = when {
        progress >= 0.9f -> status.critical
        progress >= 0.75f -> status.warning
        else -> MaterialTheme.colorScheme.primary
    }
    LinearProgressIndicator(
        progress = { progress.coerceIn(0f, 1f) },
        modifier = modifier.fillMaxWidth().height(10.dp).clip(CircleShape),
        color = color,
        trackColor = MaterialTheme.colorScheme.surfaceVariant,
        strokeCap = StrokeCap.Round,
        gapSize = 0.dp,
        drawStopIndicator = {},
    )
}

/**
 * Simple bar chart for the prototype. Bars run right-to-left in Arabic so time
 * reads in the same direction as the text. Phase 5 adds touch and labels.
 */
@Composable
fun BarChart(
    values: List<Long>,
    highlightIndex: Int?,
    contentDescription: String,
    modifier: Modifier = Modifier,
    color: Color? = null,
    onBarClick: ((Int) -> Unit)? = null,
) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val base = (color ?: MaterialTheme.colorScheme.primary).copy(alpha = 0.55f)
    val highlight = color ?: MaterialTheme.colorScheme.secondary
    val baseline = MaterialTheme.colorScheme.outline
    val tap = if (onBarClick != null && values.isNotEmpty()) {
        Modifier.pointerInput(values) {
            detectTapGestures { offset ->
                val slot = size.width.toFloat() / values.size
                var idx = (offset.x / slot).toInt().coerceIn(0, values.size - 1)
                if (rtl) idx = values.size - 1 - idx
                onBarClick(idx)
            }
        }
    } else Modifier
    Canvas(modifier.fillMaxWidth().height(140.dp).then(tap).semantics { this.contentDescription = contentDescription }) {
        if (values.isEmpty()) return@Canvas
        val maxValue = max(values.maxOf { max(it, 0L) }, 1L)
        val slot = size.width / values.size
        val barWidth = slot * 0.62f
        drawLine(baseline, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 1.dp.toPx())
        values.forEachIndexed { i, v ->
            val position = if (rtl) values.size - 1 - i else i
            val h = (max(v, 0L).toFloat() / maxValue) * (size.height - 4.dp.toPx())
            if (h <= 0f) return@forEachIndexed
            drawRoundRect(
                color = if (i == highlightIndex) highlight else base,
                topLeft = Offset(position * slot + (slot - barWidth) / 2, size.height - h),
                size = Size(barWidth, h),
                cornerRadius = CornerRadius(barWidth / 2, barWidth / 2),
            )
        }
    }
}

@Composable
fun BreakdownList(entries: List<BreakdownEntry>, money: MoneyFormatter, onClick: ((BreakdownEntry) -> Unit)? = null) {
    val total = entries.sumOf { max(it.minor, 0L) }.coerceAtLeast(1L)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        entries.forEach { e ->
            Column(if (onClick != null) Modifier.clip(MaterialTheme.shapes.small).clickable { onClick(e) } else Modifier) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(Color(e.colorArgb)))
                    Spacer(Modifier.width(8.dp))
                    Text(e.label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(money(e.minor), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { (max(e.minor, 0L).toFloat() / total).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                    color = Color(e.colorArgb),
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    strokeCap = StrokeCap.Round,
                    gapSize = 0.dp,
                    drawStopIndicator = {},
                )
            }
        }
    }
}

@Composable
fun TransactionRow(item: TransactionItem, money: MoneyFormatter, dates: DateFormatter, modifier: Modifier = Modifier) {
    val status = LocalStatusColors.current
    val inactive = item.status == TransactionStatus.DECLINED || item.status == TransactionStatus.REVERSED || item.excluded
    val amountText = if (item.amountMinor == 0L) "—" else when (item.type) {
        TransactionType.REFUND -> "−" + money(item.amountMinor, item.currency)
        TransactionType.TRANSFER_IN -> "+" + money(item.amountMinor, item.currency)
        else -> money(item.amountMinor, item.currency)
    }
    val amountColor = when {
        inactive -> MaterialTheme.colorScheme.onSurfaceVariant
        item.type == TransactionType.REFUND || item.type == TransactionType.TRANSFER_IN -> status.good
        item.type == TransactionType.TRANSFER_OWN -> MaterialTheme.colorScheme.onSurfaceVariant
        else -> MaterialTheme.colorScheme.onSurface
    }
    val tag = when {
        item.status == TransactionStatus.DECLINED -> stringResource(R.string.status_declined)
        item.status == TransactionStatus.REVERSED -> stringResource(R.string.status_reversed)
        item.status == TransactionStatus.PENDING_REVIEW -> stringResource(R.string.status_review)
        item.excluded -> stringResource(R.string.status_excluded)
        item.categoryId == "instapay" -> stringResource(R.string.instapay)
        item.type == TransactionType.REFUND -> stringResource(R.string.type_refund)
        item.type == TransactionType.ATM_WITHDRAWAL -> stringResource(R.string.type_atm)
        item.type == TransactionType.FEE -> stringResource(R.string.type_fee)
        item.type == TransactionType.ONLINE_PURCHASE -> stringResource(R.string.type_online)
        item.type == TransactionType.TRANSFER_OUT -> stringResource(R.string.type_transfer_out)
        item.type == TransactionType.TRANSFER_IN -> stringResource(R.string.type_transfer_in)
        item.type == TransactionType.TRANSFER_OWN -> stringResource(R.string.type_transfer_own)
        else -> null
    }
    val tagColor = when (item.status) {
        TransactionStatus.DECLINED -> status.critical
        TransactionStatus.REVERSED, TransactionStatus.PENDING_REVIEW -> status.warning
        else -> when {
            item.type == TransactionType.REFUND || item.type == TransactionType.TRANSFER_IN -> status.good
            item.categoryId == "instapay" -> com.cardsense.app.ui.theme.Palette.Violet
            else -> categoryColor(item.categoryId)
        }
    }

    Row(modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        CategoryAvatar(item)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(item.merchant, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val card = listOfNotNull(item.cardNickname, item.cardLast4?.let { "•••• $it" }).joinToString(" · ")
            Text(
                listOf(dates.dayTime(item.occurredAt), card).filter { it.isNotEmpty() }.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(
                amountText,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                color = amountColor,
                textDecoration = if (inactive) TextDecoration.LineThrough else null,
            )
            if (tag != null) Text(tag, style = MaterialTheme.typography.labelSmall, color = tagColor)
        }
    }
}

/**
 * Leading badge of a transaction: the category icon on the category colour, or, for money
 * sent to / received from a person (InstaPay, transfers, income), that person's initials.
 */
@Composable
fun CategoryAvatar(item: TransactionItem, size: androidx.compose.ui.unit.Dp = 44.dp) {
    val tint = categoryColor(item.categoryId)
    val personLike = item.type == TransactionType.TRANSFER_OUT || item.type == TransactionType.TRANSFER_IN
    val initials = if (personLike && item.categoryId != "income") initialsOf(item.merchant) else null
    Box(
        Modifier.size(size).clip(MaterialTheme.shapes.medium).background(tint.copy(alpha = 0.18f)),
        contentAlignment = Alignment.Center,
    ) {
        if (initials != null) {
            Text(initials, color = tint, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        } else {
            Icon(categoryIcon(item.categoryId), contentDescription = null, tint = tint, modifier = Modifier.size(size * 0.5f))
        }
    }
}

@Composable
fun InfoBanner(text: String, modifier: Modifier = Modifier) {
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.12f)) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Info, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(text, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
fun ReviewBanner(count: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val status = LocalStatusColors.current
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = status.warning.copy(alpha = 0.14f),
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Info, contentDescription = null, tint = status.warning, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.review_banner, count), style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            Text("›", style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
fun EmptyState(title: String, body: String, actionLabel: String?, onAction: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(vertical = 32.dp, horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (actionLabel != null) {
            Spacer(Modifier.height(16.dp))
            Button(onClick = onAction) { Text(actionLabel) }
        }
    }
}

/** Monthly budget entry. Accepts "20000", "20,000" or Arabic digits; stores exact piastres. */
@Composable
fun BudgetDialog(initialMinor: Long?, onDismiss: () -> Unit, title: String? = null, onSave: (Long) -> Unit) {
    var text by remember {
        mutableStateOf(initialMinor?.let { Money(it, "EGP").toMajor().stripTrailingZeros().toPlainString() } ?: "")
    }
    var error by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title ?: stringResource(R.string.budget_dialog_title)) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it; error = false },
                singleLine = true,
                isError = error,
                supportingText = if (error) ({ Text(stringResource(R.string.budget_error)) }) else null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
        },
        confirmButton = {
            TextButton(onClick = {
                val minor = Digits.normalizeAmountInput(text)
                    ?.let { runCatching { Money.parse(it, "EGP").minor }.getOrNull() }
                if (minor == null || minor <= 0) error = true else onSave(minor)
            }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
