package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CandlestickChart
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.CandlestickChart
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.core.MarketTime
import com.example.core.configureAppCheck
import com.example.ui.ApexViewModel
import com.example.ui.components.BeginnerGuideSheet
import com.example.ui.components.ConnectionStatusBadge
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.MarketCopilotSheet
import com.example.ui.components.StatusPill
import com.example.ui.components.TerminalCard
import com.example.ui.screens.AiPerformanceScreen
import com.example.ui.screens.BacktestScreen
import com.example.ui.screens.MarketsScreen
import com.example.ui.screens.OverviewScreen
import com.example.ui.screens.PaperTradingScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SignalsScreen
import com.example.ui.screens.StockAnalysisScreen
import com.example.ui.theme.ApexAmber
import com.example.ui.theme.ApexBear
import com.example.ui.theme.ApexBgElevated
import com.example.ui.theme.ApexBgVoid
import com.example.ui.theme.ApexBlue
import com.example.ui.theme.ApexBlueSoft
import com.example.ui.theme.ApexBorder
import com.example.ui.theme.ApexBull
import com.example.ui.theme.ApexSurface
import com.example.ui.theme.ApexTextMuted
import com.example.ui.theme.ApexTextPrimary
import com.example.ui.theme.ApexTextSecondary
import com.example.ui.theme.ApexTraderTheme
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.SpaceGroteskFamily

enum class MainTab(
    val route: String,
    val label: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector
) {
    OVERVIEW("overview", "Overview", Icons.Outlined.Dashboard, Icons.Filled.Dashboard),
    MARKETS("markets", "Markets", Icons.Outlined.CandlestickChart, Icons.Filled.CandlestickChart),
    SIGNALS("signals", "Signals", Icons.Outlined.Bolt, Icons.Filled.Bolt),
    TRADE("paper_trade", "Trade", Icons.Outlined.AccountBalanceWallet, Icons.Filled.AccountBalanceWallet),
    LAB("lab", "Lab", Icons.Outlined.Science, Icons.Filled.Science)
}

enum class LabSubPage(val label: String) {
    BACKTEST("Backtest"),
    AI_PERFORMANCE("AI Metrics"),
    SETTINGS("Settings")
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Must run before Compose/ViewModels or any Firebase AI Logic request.
        configureAppCheck(this, intent)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.parseColor("#07090D")),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.parseColor("#0D1118"))
        )
        setContent {
            ApexTraderTheme {
                ApexTraderApp()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApexTraderApp(vm: ApexViewModel = viewModel()) {
    val uiState by vm.uiState.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val signals by vm.signals.collectAsStateWithLifecycle()
    val predictions by vm.predictions.collectAsStateWithLifecycle()
    val account by vm.paperAccount.collectAsStateWithLifecycle()
    val positions by vm.paperPositions.collectAsStateWithLifecycle()
    val orders by vm.paperOrders.collectAsStateWithLifecycle()
    val trades by vm.paperTrades.collectAsStateWithLifecycle()
    val snapshots by vm.equitySnapshots.collectAsStateWithLifecycle()
    val backtestHistory by vm.backtestHistory.collectAsStateWithLifecycle()
    val logs by vm.systemLogs.collectAsStateWithLifecycle()
    val notifications by vm.notifications.collectAsStateWithLifecycle()
    val macroBriefings by vm.macroBriefings.collectAsStateWithLifecycle()

    var activeTab by remember { mutableStateOf(MainTab.OVERVIEW) }
    var activeLabPage by remember { mutableStateOf(LabSubPage.BACKTEST) }
    var showingStockDetail by remember { mutableStateOf(false) }
    var preselectedTradeSymbol by remember { mutableStateOf<String?>(null) }
    var showCopilotSheet by remember { mutableStateOf(false) }
    var showGuideSheet by remember { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(uiState.statusBanner) {
        val msg = uiState.statusBanner
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            vm.clearStatusBanner()
        }
    }

    val unreadCount = notifications.count { !it.isRead }

    fun openStock(symbol: String) {
        vm.selectAndAnalyze(symbol)
        showingStockDetail = true
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize().background(ApexBgVoid)) {
        val isWide = maxWidth >= 840.dp

        Row(modifier = Modifier.fillMaxSize()) {
            if (isWide) {
                NavigationRail(
                    containerColor = ApexBgElevated,
                    contentColor = ApexTextPrimary,
                    modifier = Modifier.statusBarsPadding()
                ) {
                    Spacer(Modifier.height(12.dp))
                    MainTab.entries.forEach { tab ->
                        val selected = !showingStockDetail && activeTab == tab
                        NavigationRailItem(
                            selected = selected,
                            onClick = {
                                showingStockDetail = false
                                activeTab = tab
                            },
                            icon = { Icon(if (selected) tab.selectedIcon else tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label) },
                            modifier = Modifier.testTag("nav_${tab.route}")
                        )
                    }
                }
            }

            Scaffold(
                containerColor = ApexBgVoid,
                contentWindowInsets = WindowInsets.navigationBars,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                floatingActionButton = {
                    ExtendedFloatingActionButton(
                        onClick = { showCopilotSheet = true },
                        containerColor = ApexBlue,
                        contentColor = ApexTextPrimary,
                        icon = { Icon(Icons.Outlined.AutoAwesome, contentDescription = "Ask AI") },
                        text = { Text("Ask AI", fontWeight = FontWeight.SemiBold) },
                        modifier = Modifier.testTag("ask_ai_fab")
                    )
                },
                topBar = {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(ApexBgElevated)
                            .statusBarsPadding()
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(ApexBlueSoft),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    "Δ",
                                    fontFamily = SpaceGroteskFamily,
                                    fontWeight = FontWeight.Bold,
                                    color = ApexBlue,
                                    fontSize = 15.sp
                                )
                            }
                            Column {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        "APEX TRADER AI",
                                        fontFamily = SpaceGroteskFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp,
                                        color = ApexTextPrimary,
                                        letterSpacing = 0.5.sp
                                    )
                                    StatusPill("PAPER", ApexBlue, ApexBlueSoft)
                                }
                                Text(
                                    "NSE Quantitative Intelligence",
                                    fontSize = 10.sp,
                                    color = ApexTextMuted
                                )
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            ConnectionStatusBadge(uiState.connectionState, uiState.activeMode)
                            IconButton(
                                onClick = { showGuideSheet = true },
                                modifier = Modifier.testTag("top_guide_button")
                            ) {
                                Icon(
                                    Icons.Outlined.HelpOutline,
                                    contentDescription = "Beginner Guide",
                                    tint = ApexBlue
                                )
                            }
                            IconButton(
                                onClick = { vm.refreshAll(advanceDemoTick = true) },
                                modifier = Modifier.testTag("top_refresh_button")
                            ) {
                                Icon(
                                    Icons.Outlined.Refresh,
                                    contentDescription = "Refresh Market Data",
                                    tint = ApexTextSecondary
                                )
                            }
                            IconButton(
                                onClick = { vm.setNotificationsSheetVisible(true) },
                                modifier = Modifier.testTag("top_notifications_button")
                            ) {
                                Box {
                                    Icon(
                                        Icons.Outlined.Notifications,
                                        contentDescription = "Notifications",
                                        tint = ApexTextSecondary
                                    )
                                    if (unreadCount > 0) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .size(8.dp)
                                                .clip(CircleShape)
                                                .background(ApexBear)
                                        )
                                    }
                                }
                            }
                        }
                    }
                },
                bottomBar = {
                    if (!isWide) {
                        NavigationBar(
                            containerColor = ApexBgElevated,
                            contentColor = ApexTextPrimary,
                            tonalElevation = 0.dp,
                            windowInsets = WindowInsets.navigationBars
                        ) {
                            MainTab.entries.forEach { tab ->
                                val selected = !showingStockDetail && activeTab == tab
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = {
                                        showingStockDetail = false
                                        activeTab = tab
                                    },
                                    icon = {
                                        Icon(
                                            if (selected) tab.selectedIcon else tab.icon,
                                            contentDescription = tab.label
                                        )
                                    },
                                    label = { Text(tab.label, maxLines = 1) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = ApexBlue,
                                        selectedTextColor = ApexBlue,
                                        indicatorColor = ApexBlueSoft,
                                        unselectedIconColor = ApexTextMuted,
                                        unselectedTextColor = ApexTextMuted
                                    ),
                                    modifier = Modifier.testTag("nav_${tab.route}")
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .background(ApexBgVoid),
                    contentAlignment = Alignment.TopCenter
                ) {
                    val contentModifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = if (isWide) 1100.dp else 720.dp)

                    if (showingStockDetail) {
                        StockAnalysisScreen(
                            uiState = uiState,
                            onBack = { showingStockDetail = false },
                            onChangeInterval = { iv -> vm.selectAndAnalyze(uiState.selectedSymbol, interval = iv) },
                            onChangeHorizon = { hz -> vm.selectAndAnalyze(uiState.selectedSymbol, horizon = hz) },
                            onRunStockAi = { sym -> vm.analyzeStockWithWorldAi(sym) },
                            onPaperTrade = { sym ->
                                preselectedTradeSymbol = sym
                                showingStockDetail = false
                                activeTab = MainTab.TRADE
                            },
                            modifier = contentModifier
                        )
                    } else {
                        when (activeTab) {
                            MainTab.OVERVIEW -> OverviewScreen(
                                uiState = uiState,
                                signals = signals,
                                account = account,
                                positions = positions,
                                macroBriefings = macroBriefings,
                                onOpenStock = ::openStock,
                                onOpenSignals = { activeTab = MainTab.SIGNALS },
                                onOpenPaper = { activeTab = MainTab.TRADE },
                                onOpenBacktest = { activeLabPage = LabSubPage.BACKTEST; activeTab = MainTab.LAB },
                                onOpenAiPerf = {
                                    vm.refreshLedgerStats()
                                    activeLabPage = LabSubPage.AI_PERFORMANCE
                                    activeTab = MainTab.LAB
                                },
                                onOpenSettings = { activeLabPage = LabSubPage.SETTINGS; activeTab = MainTab.LAB },
                                onSwitchMode = vm::switchDataMode,
                                onRetryRefresh = { vm.refreshAll(false) },
                                onAnalyzeWorldEvents = vm::analyzeWorldEvents,
                                onOpenGuide = { showGuideSheet = true },
                                onShowBanner = vm::showBanner,
                                modifier = contentModifier
                            )

                            MainTab.MARKETS -> MarketsScreen(
                                uiState = uiState,
                                watchlist = settings.watchlist,
                                onSelectInterval = { iv ->
                                    vm.updateDefaultInterval(iv)
                                    vm.selectAndAnalyze(uiState.selectedSymbol, interval = iv)
                                },
                                onToggleWatchlist = vm::toggleWatchlist,
                                onAddCustomSymbol = vm::addCustomSymbol,
                                onRemoveCustomSymbol = vm::removeCustomSymbol,
                                onClearAddError = vm::clearAddSymbolError,
                                onOpenStock = ::openStock,
                                modifier = contentModifier
                            )

                            MainTab.SIGNALS -> SignalsScreen(
                                signals = signals,
                                onOpenStock = ::openStock,
                                modifier = contentModifier
                            )

                            MainTab.TRADE -> PaperTradingScreen(
                                uiState = uiState,
                                account = account,
                                positions = positions,
                                orders = orders,
                                trades = trades,
                                snapshots = snapshots,
                                initialCapitalSetting = settings.initialPaperCapital,
                                maxRiskPerTradePct = settings.maxRiskPerTradePct,
                                slippageBps = settings.slippageBps,
                                preselectedSymbol = preselectedTradeSymbol,
                                onPlaceOrder = vm::placePaperOrder,
                                onResetAccount = vm::resetPaperAccount,
                                onShowBanner = vm::showBanner,
                                modifier = contentModifier
                            )

                            MainTab.LAB -> Column(modifier = contentModifier) {
                                SingleChoiceSegmentedButtonRow(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 10.dp)
                                ) {
                                    LabSubPage.entries.forEachIndexed { idx, page ->
                                        SegmentedButton(
                                            selected = activeLabPage == page,
                                            onClick = {
                                                activeLabPage = page
                                                if (page == LabSubPage.AI_PERFORMANCE) vm.refreshLedgerStats()
                                            },
                                            shape = SegmentedButtonDefaults.itemShape(idx, LabSubPage.entries.size),
                                            colors = SegmentedButtonDefaults.colors(
                                                activeContainerColor = ApexBlueSoft,
                                                activeContentColor = ApexBlue,
                                                inactiveContainerColor = ApexSurface,
                                                inactiveContentColor = ApexTextSecondary,
                                                activeBorderColor = ApexBlue,
                                                inactiveBorderColor = ApexBorder
                                            ),
                                            label = { Text(page.label) },
                                            modifier = Modifier.testTag("lab_tab_${page.name}")
                                        )
                                    }
                                }

                                when (activeLabPage) {
                                    LabSubPage.BACKTEST -> BacktestScreen(
                                        uiState = uiState,
                                        history = backtestHistory,
                                        onRunBacktest = vm::runBacktest
                                    )
                                    LabSubPage.AI_PERFORMANCE -> AiPerformanceScreen(
                                        uiState = uiState,
                                        predictions = predictions,
                                        onShowBanner = vm::showBanner
                                    )
                                    LabSubPage.SETTINGS -> SettingsScreen(
                                        settings = settings,
                                        logs = logs,
                                        onSwitchMode = vm::switchDataMode,
                                        onSaveThresholds = vm::updateThresholds,
                                        onSaveRisk = vm::updateRiskSettings,
                                        onSetHorizon = vm::updateDefaultHorizon,
                                        onSetInterval = vm::updateDefaultInterval,
                                        onSaveBroker = vm::saveBrokerConfig,
                                        onSaveNewsKey = vm::saveNewsKey,
                                        onSaveTelegram = vm::saveTelegramConfig,
                                        onTestTelegram = vm::sendTestTelegramAlert,
                                        onUpdateNotifications = vm::updateNotifications
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (uiState.showNotificationsSheet) {
        ModalBottomSheet(
            onDismissRequest = { vm.setNotificationsSheetVisible(false) },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = ApexBgElevated
        ) {
            Column(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
                Text("System & Signal Alerts", style = MaterialTheme.typography.headlineSmall, color = ApexTextPrimary)
                Spacer(Modifier.height(10.dp))
                if (notifications.isEmpty()) {
                    EmptyStateCard(title = "All clear", description = "Signals, SL/TP hits, and feed disconnect alerts will appear here.")
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.height(340.dp)
                    ) {
                        items(notifications, key = { it.id }) { n ->
                            val col = when (n.category) {
                                "DISCONNECT", "STOP_LOSS" -> ApexBear
                                "TARGET" -> ApexBull
                                "SIGNAL" -> ApexBlue
                                else -> ApexAmber
                            }
                            TerminalCard {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    StatusPill(n.category, col, col.copy(alpha = 0.14f))
                                    Text(
                                        MarketTime.formatIstShort(n.timestampUtc),
                                        fontFamily = JetBrainsMonoFamily,
                                        fontSize = 9.sp,
                                        color = ApexTextMuted
                                    )
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(n.title, style = MaterialTheme.typography.titleSmall, color = ApexTextPrimary)
                                Text(n.body, style = MaterialTheme.typography.bodySmall, color = ApexTextSecondary)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCopilotSheet) {
        MarketCopilotSheet(
            messages = uiState.copilotMessages,
            isStreaming = uiState.isCopilotStreaming,
            onAsk = vm::askCopilot,
            onClear = vm::clearCopilotChat,
            onDismiss = { showCopilotSheet = false }
        )
    }

    if (showGuideSheet) {
        BeginnerGuideSheet(onDismiss = { showGuideSheet = false })
    }
}
