package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.PriceFormatter
import com.example.core.SymbolRegistry
import com.example.domain.CandleInterval
import com.example.domain.QuoteSnapshot
import com.example.domain.SectorSummary
import com.example.ui.DashboardUiState
import com.example.ui.components.CandlestickChart
import com.example.ui.components.MiniSparkline
import com.example.ui.components.PredictionBadge
import com.example.ui.components.SectionHeader
import com.example.ui.components.SignalBadge
import com.example.ui.components.TerminalCard
import com.example.ui.theme.ApexAmber
import com.example.ui.theme.ApexBear
import com.example.ui.theme.ApexBlue
import com.example.ui.theme.ApexBlueSoft
import com.example.ui.theme.ApexBorder
import com.example.ui.theme.ApexBull
import com.example.ui.theme.ApexSurface
import com.example.ui.theme.ApexTextMuted
import com.example.ui.theme.ApexTextPrimary
import com.example.ui.theme.ApexTextSecondary
import com.example.ui.theme.JetBrainsMonoFamily

@Composable
fun MarketsScreen(
    uiState: DashboardUiState,
    watchlist: Set<String>,
    onSelectInterval: (CandleInterval) -> Unit,
    onToggleWatchlist: (String) -> Unit,
    onAddCustomSymbol: (ticker: String, name: String, exchange: String, sector: String) -> Unit,
    onRemoveCustomSymbol: (String) -> Unit,
    onClearAddError: () -> Unit,
    onOpenStock: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var query by remember { mutableStateOf("") }
    var filterTab by remember { mutableStateOf("ALL") }
    var selectedSector by remember { mutableStateOf<String?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }

    val sectors = remember(uiState.quotes) {
        uiState.quotes
            .filter { !it.isIndex }
            .groupBy { it.sector }
            .map { (sec, list) ->
                SectorSummary(
                    sector = sec,
                    avgChangePct = list.map { it.changePct }.average(),
                    count = list.size,
                    bullishCount = list.count { it.predictedClass.isBullish }
                )
            }
            .sortedByDescending { it.avgChangePct }
    }

    val filtered = remember(uiState.quotes, query, filterTab, selectedSector, watchlist) {
        uiState.quotes.filter { q ->
            val matchesQuery = query.isBlank() ||
                q.symbol.contains(query, ignoreCase = true) ||
                q.name.contains(query, ignoreCase = true) ||
                q.sector.contains(query, ignoreCase = true)
            val matchesSector = selectedSector == null || q.sector.equals(selectedSector, ignoreCase = true)
            val matchesTab = when (filterTab) {
                "WATCHLIST" -> q.symbol in watchlist
                "INDICES" -> q.isIndex
                "BULLISH" -> q.predictedClass.isBullish
                "BEARISH" -> q.predictedClass.isBearish
                "CUSTOM" -> SymbolRegistry.isCustom(q.symbol)
                else -> true
            }
            matchesQuery && matchesSector && matchesTab
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Featured Candlestick preview for selected symbol
        item {
            val bundle = uiState.selectedAnalysis
            TerminalCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = SymbolRegistry.shortSymbol(bundle?.instrument?.symbol ?: uiState.selectedSymbol),
                            style = MaterialTheme.typography.titleMedium,
                            color = ApexTextPrimary
                        )
                        Text(
                            text = if (bundle != null) {
                                "${PriceFormatter.inr(bundle.prediction.referencePrice)} · ${bundle.indicators.latest.regime.shortLabel}"
                            } else "Select a stock to inspect",
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 11.sp,
                            color = ApexTextSecondary
                        )
                    }
                    if (bundle != null) {
                        SignalBadge(bundle.signal.action)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CandleInterval.entries.forEach { iv ->
                        FilterChip(
                            selected = uiState.selectedInterval == iv,
                            onClick = { onSelectInterval(iv) },
                            label = { Text(iv.label, fontFamily = JetBrainsMonoFamily, fontSize = 11.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ApexBlueSoft,
                                selectedLabelColor = ApexBlue
                            )
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                CandlestickChart(
                    candles = bundle?.candles.orEmpty(),
                    indicators = bundle?.indicators,
                    showEma = true,
                    showVwap = true,
                    showBollinger = false
                )
            }
        }

        // Search input
        item {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search NSE symbol, company, sector...", color = ApexTextMuted) },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = "Search", tint = ApexTextMuted) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = ApexSurface,
                    unfocusedContainerColor = ApexSurface,
                    focusedBorderColor = ApexBlue,
                    unfocusedBorderColor = ApexBorder
                ),
                modifier = Modifier.fillMaxWidth().testTag("markets_search_input")
            )
        }

        // Sector Heatmap (tap a tile to filter)
        if (sectors.isNotEmpty()) {
            item {
                SectionHeader(
                    title = "Sector Heatmap",
                    subtitle = if (selectedSector != null) "Filtering: $selectedSector · tap again to clear" else "Tap any sector to filter"
                )
            }
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    sectors.forEach { s ->
                        val isSel = selectedSector == s.sector
                        val isPos = s.avgChangePct >= 0
                        val intensity = (kotlin.math.abs(s.avgChangePct) / 3.0).toFloat().coerceIn(0.10f, 0.36f)
                        val baseCol = if (isPos) ApexBull else ApexBear
                        Box(
                            modifier = Modifier
                                .width(114.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(baseCol.copy(alpha = if (isSel) 0.42f else intensity))
                                .clickable { selectedSector = if (isSel) null else s.sector }
                                .padding(horizontal = 10.dp, vertical = 10.dp)
                                .testTag("sector_tile_${s.sector}")
                        ) {
                            Column {
                                Text(
                                    text = s.sector,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = ApexTextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = PriceFormatter.signedPct(s.avgChangePct),
                                    fontFamily = JetBrainsMonoFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    color = if (isPos) ApexBull else ApexBear
                                )
                                Text(
                                    text = "${s.count} stocks · ${s.bullishCount} bull",
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 9.sp,
                                    color = ApexTextSecondary
                                )
                            }
                        }
                    }
                }
            }
        }

        // Category filter chips + Add Custom Symbol button
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        "ALL" to "All",
                        "WATCHLIST" to "Watchlist",
                        "INDICES" to "Indices",
                        "BULLISH" to "AI Bull",
                        "BEARISH" to "AI Bear",
                        "CUSTOM" to "Custom"
                    ).forEach { (key, label) ->
                        FilterChip(
                            selected = filterTab == key,
                            onClick = { filterTab = key },
                            label = { Text(label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ApexBlueSoft,
                                selectedLabelColor = ApexBlue
                            )
                        )
                    }
                }
                Spacer(Modifier.width(6.dp))
                OutlinedButton(
                    onClick = {
                        onClearAddError()
                        showAddDialog = true
                    },
                    modifier = Modifier.testTag("add_custom_symbol_button")
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = "Add Symbol", modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Add")
                }
            }
        }

        item {
            SectionHeader("Live Quotes", "${filtered.size} instruments · tap for deep analysis")
        }

        items(filtered, key = { it.symbol }) { quote ->
            StockQuoteRow(
                quote = quote,
                isWatched = quote.symbol in watchlist,
                isCustom = SymbolRegistry.isCustom(quote.symbol),
                onToggleWatch = { onToggleWatchlist(quote.symbol) },
                onRemoveCustom = { onRemoveCustomSymbol(quote.symbol) },
                onClick = { onOpenStock(quote.symbol) }
            )
        }

        item { Spacer(Modifier.height(68.dp)) }
    }

    if (showAddDialog) {
        AddCustomSymbolDialog(
            isLoading = uiState.isAddingSymbol,
            errorMessage = uiState.addSymbolError,
            onAdd = { ticker, name, exch, sec ->
                onAddCustomSymbol(ticker, name, exch, sec)
            },
            onDismiss = {
                onClearAddError()
                showAddDialog = false
            }
        )
    }
}

@Composable
private fun AddCustomSymbolDialog(
    isLoading: Boolean,
    errorMessage: String?,
    onAdd: (ticker: String, name: String, exchange: String, sector: String) -> Unit,
    onDismiss: () -> Unit
) {
    var ticker by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var sector by remember { mutableStateOf("Custom") }
    var exchange by remember { mutableStateOf("NSE") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ApexSurface,
        title = { Text("Add Custom Symbol", color = ApexTextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Enter any NSE, BSE, US equity, or ETF ticker. Verified live against Yahoo Finance before adding.",
                    style = MaterialTheme.typography.bodySmall,
                    color = ApexTextSecondary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("NSE", "BSE", "US").forEach { ex ->
                        FilterChip(
                            selected = exchange == ex,
                            onClick = { exchange = ex },
                            label = { Text(ex) }
                        )
                    }
                }
                OutlinedTextField(
                    value = ticker,
                    onValueChange = { ticker = it.uppercase() },
                    label = { Text("Ticker (e.g. ZOMATO, NIFTYBEES, AAPL)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("custom_ticker_input")
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Display Name (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = sector,
                    onValueChange = { sector = it },
                    label = { Text("Sector (e.g. Tech, ETF, Auto)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (errorMessage != null) {
                    Text(errorMessage, style = MaterialTheme.typography.bodySmall, color = ApexBear)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onAdd(ticker, name, exchange, sector) },
                enabled = ticker.isNotBlank() && !isLoading,
                colors = ButtonDefaults.buttonColors(containerColor = ApexBlue),
                modifier = Modifier.testTag("confirm_add_symbol_button")
            ) {
                if (isLoading) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = ApexTextPrimary)
                } else {
                    Text("Verify & Add")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close", color = ApexTextSecondary) }
        }
    )
}

@Composable
private fun StockQuoteRow(
    quote: QuoteSnapshot,
    isWatched: Boolean,
    isCustom: Boolean,
    onToggleWatch: () -> Unit,
    onRemoveCustom: () -> Unit,
    onClick: () -> Unit
) {
    val isPos = quote.changePct >= 0
    val accent = if (isPos) ApexBull else ApexBear

    TerminalCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("stock_row_${quote.symbol}"),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        onClick = onClick
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (!quote.isIndex) {
                IconButton(onClick = onToggleWatch) {
                    Icon(
                        imageVector = if (isWatched) Icons.Filled.Star else Icons.Outlined.StarBorder,
                        contentDescription = if (isWatched) "Remove from watchlist" else "Add to watchlist",
                        tint = if (isWatched) ApexAmber else ApexTextMuted,
                        modifier = Modifier.size(20.dp)
                    )
                }
            } else {
                Spacer(Modifier.width(8.dp))
            }

            Column(modifier = Modifier.weight(1.2f)) {
                Text(
                    text = SymbolRegistry.shortSymbol(quote.symbol),
                    style = MaterialTheme.typography.titleSmall,
                    color = ApexTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${quote.sector} · Vol ${PriceFormatter.volume(quote.volume)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = ApexTextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(3.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    PredictionBadge(quote.predictedClass)
                    SignalBadge(quote.latestSignal)
                }
            }

            MiniSparkline(
                values = quote.sparkline,
                isPositive = isPos,
                modifier = Modifier
                    .width(56.dp)
                    .height(28.dp)
                    .padding(horizontal = 4.dp)
            )

            Column(
                modifier = Modifier.weight(0.9f),
                horizontalAlignment = Alignment.End
            ) {
                Text(
                    text = PriceFormatter.inr(quote.price),
                    fontFamily = JetBrainsMonoFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                    color = ApexTextPrimary,
                    maxLines = 1
                )
                Text(
                    text = PriceFormatter.signedPct(quote.changePct),
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 11.sp,
                    color = accent
                )
                if (quote.confidence > 0) {
                    Text(
                        text = "${PriceFormatter.num(quote.confidence * 100, 0)}% prob",
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 9.sp,
                        color = ApexTextMuted
                    )
                }
            }
            if (isCustom) {
                IconButton(onClick = onRemoveCustom) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = "Remove custom symbol",
                        tint = ApexBear,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}
