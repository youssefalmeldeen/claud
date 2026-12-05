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
import androidx.navigation.NavType
import androidx.navigation.navArgument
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
import android.net.Uri
import com.cardsense.app.ui.budgets.BudgetsScreen
import com.cardsense.app.ui.cards.CardDetailScreen
import com.cardsense.app.ui.cards.CardDetailViewModel
import com.cardsense.app.ui.transactions.ListQuery
import com.cardsense.app.ui.transactions.TxnListArgs
import com.cardsense.app.ui.transactions.TransactionEditScreen
import com.cardsense.app.ui.transactions.TransactionEditViewModel
import com.cardsense.app.ui.transactions.TransactionsScreen

enum class TopLevel(val route: String, @StringRes val label: Int, val icon: ImageVector) {
    HOME("home", R.string.tab_home, Icons.Rounded.Home),
    TRANSACTIONS("transactions", R.string.tab_transactions, Icons.Rounded.Receipt),
    ANALYTICS("analytics", R.string.tab_analytics, Icons.Rounded.Insights),
    CARDS("cards", R.string.tab_cards, Icons.Rounded.CreditCard),
    SETTINGS("settings", R.string.tab_settings, Icons.Rounded.Settings),
}

private const val REVIEW_ROUTE = "review"
private const val BUDGETS_ROUTE = "budgets"
private const val TXN_ROUTE = "txn/{${TransactionEditViewModel.ARG_ID}}"
private fun txnRoute(id: Long) = "txn/$id"
private const val CARD_ROUTE = "card/{${CardDetailViewModel.ARG_ID}}"
private fun cardRoute(id: Long) = "card/$id"
private const val LIST_ROUTE = "list?${TxnListArgs.CARD}={${TxnListArgs.CARD}}&${TxnListArgs.CATEGORY}={${TxnListArgs.CATEGORY}}" +
    "&${TxnListArgs.FROM_DAY}={${TxnListArgs.FROM_DAY}}&${TxnListArgs.TO_DAY}={${TxnListArgs.TO_DAY}}&${TxnListArgs.TITLE}={${TxnListArgs.TITLE}}"

private fun listRoute(q: ListQuery): String = buildString {
    append("list?${TxnListArgs.CARD}=").append(q.cardId ?: -1)
    q.categoryId?.let { append("&${TxnListArgs.CATEGORY}=").append(Uri.encode(it)) }
    append("&${TxnListArgs.FROM_DAY}=").append(q.fromDay ?: -1)
    append("&${TxnListArgs.TO_DAY}=").append(q.toDay ?: -1)
    q.title?.let { append("&${TxnListArgs.TITLE}=").append(Uri.encode(it)) }
}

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
                    onOpenTransaction = { nav.navigate(txnRoute(it)) },
                    onOpenCard = { nav.navigate(cardRoute(it)) },
                    onOpenList = { nav.navigate(listRoute(it)) },
                    onOpenBudgets = { nav.navigate(BUDGETS_ROUTE) },
                )
            }
            composable(TopLevel.TRANSACTIONS.route) {
                TransactionsScreen(
                    onOpenReview = { nav.navigate(REVIEW_ROUTE) },
                    onOpenTransaction = { nav.navigate(txnRoute(it)) },
                    onAddTransaction = { nav.navigate(txnRoute(0)) },
                )
            }
            composable(TopLevel.ANALYTICS.route) {
                AnalyticsScreen(
                    onOpenCard = { nav.navigate(cardRoute(it)) },
                    onOpenList = { nav.navigate(listRoute(it)) },
                    onOpenTransaction = { nav.navigate(txnRoute(it)) },
                )
            }
            composable(TopLevel.CARDS.route) { CardsScreen(onOpenCard = { nav.navigate(cardRoute(it)) }) }
            composable(TopLevel.SETTINGS.route) { SettingsScreen(onOpenBudgets = { nav.navigate(BUDGETS_ROUTE) }) }
            composable(BUDGETS_ROUTE) { BudgetsScreen(onBack = { nav.popBackStack() }) }
            composable(REVIEW_ROUTE) { ReviewScreen(onBack = { nav.popBackStack() }) }
            composable(
                TXN_ROUTE,
                arguments = listOf(navArgument(TransactionEditViewModel.ARG_ID) { type = NavType.LongType }),
            ) { TransactionEditScreen(onDone = { nav.popBackStack() }) }
            composable(
                CARD_ROUTE,
                arguments = listOf(navArgument(CardDetailViewModel.ARG_ID) { type = NavType.LongType }),
            ) {
                CardDetailScreen(
                    onBack = { nav.popBackStack() },
                    onOpenTransaction = { nav.navigate(txnRoute(it)) },
                    onOpenDay = { cardId, day ->
                        nav.navigate(listRoute(ListQuery(cardId = cardId, fromDay = day.toEpochDay(), toDay = day.toEpochDay())))
                    },
                    onOpenAll = { cardId -> nav.navigate(listRoute(ListQuery(cardId = cardId))) },
                )
            }
            composable(
                LIST_ROUTE,
                arguments = listOf(
                    navArgument(TxnListArgs.CARD) { type = NavType.LongType; defaultValue = -1L },
                    navArgument(TxnListArgs.CATEGORY) { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument(TxnListArgs.FROM_DAY) { type = NavType.LongType; defaultValue = -1L },
                    navArgument(TxnListArgs.TO_DAY) { type = NavType.LongType; defaultValue = -1L },
                    navArgument(TxnListArgs.TITLE) { type = NavType.StringType; nullable = true; defaultValue = null },
                ),
            ) {
                TransactionsScreen(
                    onOpenReview = { nav.navigate(REVIEW_ROUTE) },
                    onOpenTransaction = { nav.navigate(txnRoute(it)) },
                    onAddTransaction = { nav.navigate(txnRoute(0)) },
                    onBack = { nav.popBackStack() },
                )
            }
        }
    }
}

private fun NavHostController.navigateTopLevel(route: String) = navigate(route) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    restoreState = true
}
