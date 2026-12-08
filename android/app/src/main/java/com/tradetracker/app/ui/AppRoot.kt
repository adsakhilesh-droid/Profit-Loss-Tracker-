@file:OptIn(ExperimentalMaterial3Api::class)

package com.tradetracker.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Handyman
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.Handyman
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.tradetracker.app.data.AppData
import com.tradetracker.app.domain.TaxEngine
import com.tradetracker.app.ui.screens.AddTradeScreen
import com.tradetracker.app.ui.screens.HistoryScreen
import com.tradetracker.app.ui.screens.OverviewScreen
import com.tradetracker.app.ui.screens.SettingsScreen
import com.tradetracker.app.ui.screens.ToolsScreen
import com.tradetracker.app.ui.screens.WatchlistScreen
import com.tradetracker.app.ui.theme.TradeTrackerTheme
import com.tradetracker.app.ui.theme.withAccent

private data class Tab(val route: String, val label: String, val icon: ImageVector, val selectedIcon: ImageVector)

private val TABS = listOf(
    Tab("overview", "Overview", Icons.Outlined.Dashboard, Icons.Filled.Dashboard),
    Tab("insights", "Insights", Icons.Outlined.Insights, Icons.Filled.Insights),
    Tab("history", "History", Icons.Outlined.History, Icons.Filled.History),
    Tab("watch", "Watchlist", Icons.Outlined.Visibility, Icons.Filled.Visibility),
    Tab("tools", "Tools", Icons.Outlined.Handyman, Icons.Filled.Handyman),
    Tab("settings", "Settings", Icons.Outlined.Settings, Icons.Filled.Settings),
)

/** Everything a screen needs: the data, a tax engine for it, the view model and navigation. */
class ScreenContext(
    val data: AppData,
    val engine: TaxEngine,
    val vm: AppViewModel,
    val nav: NavHostController,
    private val showTab: (String) -> Unit,
) {
    fun openAdd(editId: String? = null) = nav.navigate(if (editId != null) "add?id=$editId" else "add")
    /** Switches to a tab (the tabs sit side by side in a swipeable pager). */
    fun openTab(route: String) = showTab(route)
}

@Composable
fun AppRoot(vm: AppViewModel = viewModel()) {
    val data by vm.data.collectAsStateWithLifecycle()
    val d = data ?: return
    TradeTrackerTheme(d.settings) {
        val nav = rememberNavController()
        val snackbar = remember { SnackbarHostState() }
        LaunchedEffect(Unit) {
            vm.messages.collect { m ->
                val res = snackbar.showSnackbar(
                    m.text, m.actionLabel, withDismissAction = m.actionLabel == null,
                    duration = if (m.actionLabel != null) SnackbarDuration.Long else SnackbarDuration.Short,
                )
                if (res == SnackbarResult.ActionPerformed) m.action?.invoke()
            }
        }
        val engine = remember(d) { TaxEngine(d.trades, d.settings) }
        // Tabs live side by side in a pager, so you can swipe left and right between them
        val pager = androidx.compose.foundation.pager.rememberPagerState { TABS.size }
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        val entry by nav.currentBackStackEntryAsState()
        val navRoute = entry?.destination?.route ?: "tabs"
        val onTabs = navRoute == "tabs"
        val onTabsNow by androidx.compose.runtime.rememberUpdatedState(onTabs)
        val showTab: (String) -> Unit = remember(nav, pager, scope) {
            { r ->
                val i = TABS.indexOfFirst { it.route == r }.coerceAtLeast(0)
                if (!onTabsNow) nav.popBackStack("tabs", inclusive = false)
                scope.launch { pager.animateScrollToPage(i) }
            }
        }
        // Kept the same between frames, so swiping doesn't rebuild every page
        val ctx = remember(d, engine, vm, nav, showTab) { ScreenContext(d, engine, vm, nav, showTab) }
        // Back from another tab returns to Overview before leaving the app
        val awayFromFirst by remember { androidx.compose.runtime.derivedStateOf { pager.currentPage != 0 } }
        androidx.activity.compose.BackHandler(enabled = onTabs && awayFromFirst) {
            scope.launch { pager.animateScrollToPage(0) }
        }
        // Each page carries its own accent, so the colours slide in with the page under your finger.
        // Only the bottom bar blends between accents as you swipe; nothing else is redrawn per frame.
        val dark = com.tradetracker.app.ui.theme.LocalPnl.current.dark
        val base = MaterialTheme.colorScheme
        val pageSchemes = remember(base, dark) {
            TABS.associate { it.route to base.withAccent(com.tradetracker.app.ui.theme.pageAccent(it.route, dark), dark) }
        }
        Scaffold(
            snackbarHost = { SnackbarHost(snackbar) },
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            bottomBar = {
                if (!navRoute.startsWith("add")) {
                    val navAccent = if (onTabs) {
                        val pos = (pager.currentPage + pager.currentPageOffsetFraction).coerceIn(0f, TABS.lastIndex.toFloat())
                        val lo = kotlin.math.floor(pos).toInt()
                        val hi = (lo + 1).coerceAtMost(TABS.lastIndex)
                        androidx.compose.ui.graphics.lerp(
                            com.tradetracker.app.ui.theme.pageAccent(TABS[lo].route, dark),
                            com.tradetracker.app.ui.theme.pageAccent(TABS[hi].route, dark),
                            pos - lo,
                        )
                    } else com.tradetracker.app.ui.theme.pageAccent("overview", dark)
                    MaterialTheme(colorScheme = base.withAccent(navAccent, dark), typography = MaterialTheme.typography) {
                        NavigationBar {
                            TABS.forEachIndexed { i, t ->
                                val on = onTabs && pager.currentPage == i
                                NavigationBarItem(
                                    selected = on,
                                    onClick = { ctx.openTab(t.route) },
                                    icon = { Icon(if (on) t.selectedIcon else t.icon, contentDescription = t.label) },
                                    label = { Text(t.label, maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelSmall) },
                                )
                            }
                        }
                    }
                }
            },
        ) { pad ->
            NavHost(
                nav, startDestination = "tabs", modifier = Modifier.padding(pad),
                // The add/edit screen rises in with a soft spring and fades
                enterTransition = {
                    androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(220)) +
                        androidx.compose.animation.slideInVertically(
                            androidx.compose.animation.core.spring(dampingRatio = 0.75f, stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow),
                        ) { it / 12 }
                },
                exitTransition = { androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(120)) },
                popEnterTransition = { androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(220)) },
                popExitTransition = { androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(120)) },
            ) {
                composable("tabs") {
                    androidx.compose.foundation.pager.HorizontalPager(
                        state = pager, modifier = Modifier.fillMaxSize(), beyondViewportPageCount = 1,
                        key = { TABS[it].route },
                    ) { page ->
                        val tabRoute = TABS[page].route
                        // Minimal motion while swiping: the page you leave fades and shrinks a touch.
                        // Read in the draw phase only, so it costs nothing to recompose.
                        Box(
                            Modifier.fillMaxSize().graphicsLayer {
                                val off = kotlin.math.abs((pager.currentPage - page) + pager.currentPageOffsetFraction).coerceIn(0f, 1f)
                                alpha = 1f - 0.25f * off
                                val sc = 1f - 0.04f * off
                                scaleX = sc; scaleY = sc
                            },
                        ) {
                            MaterialTheme(colorScheme = pageSchemes.getValue(tabRoute), typography = MaterialTheme.typography) {
                                when (tabRoute) {
                                    "overview" -> OverviewScreen(ctx)
                                    "insights" -> com.tradetracker.app.ui.screens.InsightsScreen(ctx)
                                    "history" -> HistoryScreen(ctx)
                                    "watch" -> WatchlistScreen(ctx)
                                    "tools" -> ToolsScreen(ctx)
                                    else -> SettingsScreen(ctx)
                                }
                            }
                        }
                    }
                }
                composable(
                    "add?id={id}",
                    arguments = listOf(navArgument("id") { type = NavType.StringType; nullable = true; defaultValue = null }),
                ) { e ->
                    MaterialTheme(colorScheme = pageSchemes.getValue("overview"), typography = MaterialTheme.typography) {
                        AddTradeScreen(ctx, e.arguments?.getString("id"))
                    }
                }
            }
        }
    }
}

/** Standard screen: large title bar that collapses on scroll + a lazy list of cards. */
@Composable
fun ScreenScaffold(
    title: String,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    actions: @Composable () -> Unit = {},
    fab: @Composable () -> Unit = {},
    content: LazyListScope.() -> Unit,
) {
    val scroll = TopAppBarDefaults.enterAlwaysScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = {
                    androidx.compose.foundation.layout.Column {
                        Text(title, style = MaterialTheme.typography.titleLarge)
                        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                navigationIcon = {
                    if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.Filled.ArrowBack, contentDescription = "Back") }
                },
                actions = { actions() },
                scrollBehavior = scroll,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                ),
            )
        },
        floatingActionButton = fab,
    ) { inner ->
        Box(Modifier.fillMaxSize().padding(inner)) {
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = content,
            )
        }
    }
}
