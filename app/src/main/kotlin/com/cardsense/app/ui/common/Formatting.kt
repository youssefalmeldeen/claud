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
    else -> Icons.Rounded.Category
}

tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
