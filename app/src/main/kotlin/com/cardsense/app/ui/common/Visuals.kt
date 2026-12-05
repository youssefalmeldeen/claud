package com.cardsense.app.ui.common

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.getValue
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Contactless
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.cardsense.app.ui.theme.LocalStatusColors
import com.cardsense.app.ui.theme.Palette

/** Two-stop gradient derived from one base colour: the base, then a deeper, hue-shifted shade. */
fun cardGradient(argb: Long): Brush {
    val base = Color(argb)
    val deep = Color(
        red = base.red * 0.45f + 0.05f,
        green = base.green * 0.35f + 0.03f,
        blue = (base.blue * 0.6f + 0.25f).coerceAtMost(1f),
        alpha = 1f,
    )
    return Brush.linearGradient(listOf(base, deep), start = Offset.Zero, end = Offset(900f, 600f))
}

/** How the month is going; drives the hero colours. */
enum class BudgetMood { CALM, WATCH, DANGER }

fun moodOf(progress: Float?): BudgetMood = when {
    progress == null || progress < 0.75f -> BudgetMood.CALM
    progress < 0.9f -> BudgetMood.WATCH
    else -> BudgetMood.DANGER
}

/** The big gradient panel at the top of the dashboard; its colours follow the budget. */
@Composable
fun HeroPanel(modifier: Modifier = Modifier, mood: BudgetMood = BudgetMood.CALM, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(28.dp)
    val target = when (mood) {
        BudgetMood.CALM -> listOf(Palette.ElectricBlue, Palette.Violet)
        BudgetMood.WATCH -> listOf(Color(0xFFE08A1E), Color(0xFFB4532A))
        BudgetMood.DANGER -> listOf(Color(0xFFE5484D), Color(0xFF8E1F3A))
    }
    val c1 by androidx.compose.animation.animateColorAsState(target[0], tween(700), label = "hero1")
    val c2 by androidx.compose.animation.animateColorAsState(target[1], tween(700), label = "hero2")
    Box(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .background(Brush.linearGradient(listOf(c1, c2, Palette.Navy2), start = Offset.Zero, end = Offset(1200f, 900f)))
            .border(1.dp, Color.White.copy(alpha = 0.10f), shape),
    ) {
        // Soft glow circles for depth.
        Canvas(Modifier.matchParentSize()) {
            drawCircle(Color.White.copy(alpha = 0.07f), radius = size.minDimension * 0.55f, center = Offset(size.width * 0.95f, size.height * 0.05f))
            drawCircle(Palette.Cyan.copy(alpha = 0.10f), radius = size.minDimension * 0.4f, center = Offset(size.width * 0.05f, size.height * 1.05f))
        }
        Column(Modifier.padding(22.dp), content = content)
    }
}

/** Animated ring: how much of the budget is used. Turns amber at 75% and red at 90%. */
@Composable
fun SpendRing(progress: Float, modifier: Modifier = Modifier, diameter: Dp = 96.dp, stroke: Dp = 10.dp, center: @Composable BoxScope.() -> Unit = {}) {
    val status = LocalStatusColors.current
    val anim = remember { Animatable(0f) }
    LaunchedEffect(progress) { anim.animateTo(progress.coerceIn(0f, 1f), tween(900, easing = FastOutSlowInEasing)) }
    val color = when {
        progress >= 0.9f -> status.critical
        progress >= 0.75f -> status.warning
        else -> Palette.Mint
    }
    Box(modifier.size(diameter), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(diameter)) {
            val w = stroke.toPx()
            val inset = w / 2
            val arcSize = Size(size.width - w, size.height - w)
            drawArc(Color.White.copy(alpha = 0.16f), -90f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(w, cap = StrokeCap.Round))
            drawArc(color, -90f, 360f * anim.value, false, Offset(inset, inset), arcSize, style = Stroke(w, cap = StrokeCap.Round))
        }
        center()
    }
}

/** A bank-card style tile: gradient, chip icon, nickname, masked digits and this month's spend. */
@Composable
fun CardVisual(
    nickname: String,
    subtitle: String,
    last4: String,
    colorArgb: Long,
    isAccount: Boolean,
    amount: String,
    caption: String,
    share: Float,
    modifier: Modifier = Modifier,
    badge: String? = null,
) {
    val shape = RoundedCornerShape(22.dp)
    Box(
        modifier
            .clip(shape)
            .background(cardGradient(colorArgb))
            .border(1.dp, Color.White.copy(alpha = 0.14f), shape),
    ) {
        Canvas(Modifier.matchParentSize()) {
            drawCircle(Color.White.copy(alpha = 0.08f), radius = size.height * 0.75f, center = Offset(size.width * 1.0f, size.height * 0.0f))
        }
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    if (isAccount) Icons.Rounded.AccountBalance else Icons.Rounded.Contactless,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.9f),
                    modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(nickname, color = Color.White, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (badge != null) {
                    Surface(shape = CircleShape, color = Color.White.copy(alpha = 0.2f)) {
                        Row(Modifier.padding(horizontal = 8.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Bolt, contentDescription = null, tint = Color.White, modifier = Modifier.size(12.dp))
                            Text(badge, color = Color.White, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
            Text(subtitle, color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(14.dp))
            Text(amount, color = Color.White, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(caption, color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.labelMedium, maxLines = 1)
            Spacer(Modifier.height(10.dp))
            Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.2f))) {
                Box(Modifier.fillMaxWidth(share.coerceIn(0f, 1f)).height(6.dp).clip(CircleShape).background(Color.White))
            }
            Spacer(Modifier.height(10.dp))
            Text("••••  ••••  ••••  $last4", color = Color.White.copy(alpha = 0.9f), style = MaterialTheme.typography.titleSmall)
        }
    }
}

/** Compact stat with a tinted icon bubble; tappable when [onClick] is set. */
@Composable
fun IconStat(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, value: String, tint: Color, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    Surface(
        modifier = modifier.clip(MaterialTheme.shapes.large).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(36.dp).clip(CircleShape).background(tint.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column {
                Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Money that counts up/down smoothly when it changes; lands on the exact value. */
@Composable
fun AnimatedMoney(
    minor: Long,
    format: (Long) -> String,
    style: androidx.compose.ui.text.TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val anim = remember { Animatable(minor.toFloat()) }
    LaunchedEffect(minor) { anim.animateTo(minor.toFloat(), tween(800, easing = FastOutSlowInEasing)) }
    val shown = if (anim.isRunning) anim.value.toLong() else minor
    Text(format(shown), style = style, color = color, maxLines = 1, modifier = modifier)
}
