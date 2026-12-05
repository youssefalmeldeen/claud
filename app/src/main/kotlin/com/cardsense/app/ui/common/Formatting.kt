package com.cardsense.app.ui.common

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Flight
import androidx.compose.material.icons.rounded.LocalAtm
import androidx.compose.material.icons.rounded.LocalGasStation
import androidx.compose.material.icons.rounded.LocalHospital
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.SendToMobile
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import com.cardsense.core.model.Money
import com.cardsense.core.time.PeriodCalculator
import java.math.BigDecimal
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
@ReadOnlyComposable
fun currentLocale(): Locale = LocalConfiguration.current.locales[0]

@Composable
@ReadOnlyComposable
fun isArabic(): Boolean = currentLocale().language == "ar"

fun localized(en: String, ar: String, arabic: Boolean): String = if (arabic && ar.isNotBlank()) ar else en

/** Formats minor units exactly (BigDecimal, never Double), e.g. "15,500.00 EGP" / "١٥٬٥٠٠٫٠٠ ج.م". */
fun formatMoney(minor: Long, currency: String, locale: Locale): String {
    val digits = Money.fractionDigits(currency)
    val nf = NumberFormat.getNumberInstance(locale).apply {
        minimumFractionDigits = digits
        maximumFractionDigits = digits
    }
    val number = nf.format(BigDecimal.valueOf(minor, digits))
    val label = if (locale.language == "ar" && currency == "EGP") "ج.م" else currency
    return "$number $label"
}

class MoneyFormatter(private val locale: Locale) {
    operator fun invoke(minor: Long, currency: String = "EGP"): String = formatMoney(minor, currency, locale)
}

@Composable
fun rememberMoneyFormatter(): MoneyFormatter {
    val locale = currentLocale()
    return remember(locale) { MoneyFormatter(locale) }
}

class DateFormatter(private val locale: Locale) {
    private val dayTime = DateTimeFormatter.ofPattern("d MMM, HH:mm", locale).withZone(PeriodCalculator.CAIRO)
    private val dayHeader = DateTimeFormatter.ofPattern("EEEE d MMMM", locale)
    private val dayShort = DateTimeFormatter.ofPattern("d MMM", locale)
    fun dayTime(at: Instant): String = dayTime.format(at)
    fun header(date: LocalDate): String = dayHeader.format(date)
    fun short(date: LocalDate): String = dayShort.format(date)
}

@Composable
fun rememberDateFormatter(): DateFormatter {
    val locale = currentLocale()
    return remember(locale) { DateFormatter(locale) }
}

/** Category ids are stable seed ids, so they double as icon keys. */
fun categoryIcon(categoryId: String?): ImageVector = when (categoryId) {
    "groceries" -> Icons.Rounded.ShoppingCart
    "restaurants" -> Icons.Rounded.Restaurant
    "shopping" -> Icons.Rounded.ShoppingBag
    "transportation" -> Icons.Rounded.DirectionsCar
    "fuel" -> Icons.Rounded.LocalGasStation
    "utilities" -> Icons.Rounded.Bolt
    "healthcare" -> Icons.Rounded.LocalHospital
    "entertainment" -> Icons.Rounded.Movie
    "online_shopping" -> Icons.Rounded.Public
    "travel" -> Icons.Rounded.Flight
    "atm" -> Icons.Rounded.LocalAtm
    "transfers" -> Icons.Rounded.SwapHoriz
    "instapay" -> Icons.Rounded.SendToMobile
    "income" -> Icons.Rounded.Payments
    else -> Icons.Rounded.Category
}

/** The category's own colour (same values as the seeded categories), used on rows, chips and charts. */
fun categoryColor(categoryId: String?): androidx.compose.ui.graphics.Color = androidx.compose.ui.graphics.Color(
    when (categoryId) {
        "groceries" -> 0xFF2BD99F
        "restaurants" -> 0xFFFF8A4C
        "shopping" -> 0xFFB57BFF
        "transportation" -> 0xFF4CC3FF
        "fuel" -> 0xFFFFC542
        "utilities" -> 0xFF7A8CA8
        "healthcare" -> 0xFFFF5A6E
        "entertainment" -> 0xFFFF6FD8
        "online_shopping" -> 0xFF2F7BFF
        "travel" -> 0xFF22D3EE
        "atm" -> 0xFF9BA7BB
        "transfers" -> 0xFF8FA8FF
        "instapay" -> 0xFF7C5CFF
        "income" -> 0xFF2BD99F
        else -> 0xFF5C6B84
    }
)

/** "YOUSSEF A**** B****" -> "YA"; "كارفور المعادي" -> "كا". Null when the text has no letters. */
fun initialsOf(name: String): String? {
    val words = name.split(' ', '-', '_').map { w -> w.filter { it.isLetter() } }.filter { it.isNotEmpty() }
    if (words.isEmpty()) return null
    return words.take(2).joinToString("") { it.first().uppercase() }
}

tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
