package com.cardsense.app.ui.nav

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Receipt
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.cardsense.app.R
import com.cardsense.app.ui.analytics.AnalyticsScreen
import com.cardsense.app.ui.cards.CardsScreen
import com.cardsense.app.ui.home.HomeScreen
import com.cardsense.app.ui.review.ReviewScreen
import com.cardsense.app.ui.settings.SettingsScreen
import com.cardsense.app.ui.transactions.TransactionsScreen

enum class TopLevel(val route: String, @StringRes val label: Int, val icon: ImageVector) {
    HOME("home", R.string.tab_home, Icons.Rounded.Home),
    TRANSACTIONS("transactions", R.string.tab_transactions, Icons.Rounded.Receipt),
    ANALYTICS("analytics", R.string.tab_analytics, Icons.Rounded.Insights),
    CARDS("cards", R.string.tab_cards, Icons.Rounded.CreditCard),
    SETTINGS("settings", R.string.tab_settings, Icons.Rounded.Settings),
}

private const val REVIEW_ROUTE = "review"

@Composable
fun CardSenseRoot() {
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val current = backStack?.destination

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                TopLevel.entries.forEach { item ->
                    NavigationBarItem(
                        modifier = Modifier.testTag("tab_${item.route}"),
                        selected = current?.hierarchy?.any { it.route == item.route } == true,
                        onClick = { nav.navigateTopLevel(item.route) },
                        icon = { Icon(item.icon, contentDescription = null) },
                        label = { Text(stringResource(item.label), maxLines = 1) },
                    )
                }
            }
        },
    ) { padding ->
        NavHost(nav, startDestination = TopLevel.HOME.route, modifier = Modifier.padding(padding)) {
            composable(TopLevel.HOME.route) {
                HomeScreen(
                    onSeeAll = { nav.navigateTopLevel(TopLevel.TRANSACTIONS.route) },
                    onOpenReview = { nav.navigate(REVIEW_ROUTE) },
                    onOpenCards = { nav.navigateTopLevel(TopLevel.CARDS.route) },
                )
            }
            composable(TopLevel.TRANSACTIONS.route) { TransactionsScreen(onOpenReview = { nav.navigate(REVIEW_ROUTE) }) }
            composable(TopLevel.ANALYTICS.route) { AnalyticsScreen() }
            composable(TopLevel.CARDS.route) { CardsScreen() }
            composable(TopLevel.SETTINGS.route) { SettingsScreen() }
            composable(REVIEW_ROUTE) { ReviewScreen(onBack = { nav.popBackStack() }) }
        }
    }
}

private fun NavHostController.navigateTopLevel(route: String) = navigate(route) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    restoreState = true
}
