package com.example.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.core.content.ContextCompat
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.MarketTime
import com.example.core.PriceFormatter
import com.example.data.local.SystemLogEntity
import com.example.domain.CandleInterval
import com.example.domain.DataSourceMode
import com.example.domain.PredictionHorizon
import com.example.domain.SettingsState
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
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
fun SettingsScreen(
    settings: SettingsState,
    logs: List<SystemLogEntity>,
    onSwitchMode: (DataSourceMode) -> Unit,
    onSaveThresholds: (Double, Double) -> Unit,
    onSaveRisk: (Double, Double, Double) -> Unit,
    onSetHorizon: (PredictionHorizon) -> Unit,
    onSetInterval: (CandleInterval) -> Unit,
    onSaveBroker: (String, String?) -> Unit,
    onSaveNewsKey: (String) -> Unit,
    onSaveTelegram: (String?, String) -> Unit,
    onTestTelegram: () -> Unit,
    onUpdateNotifications: (Boolean, Boolean, Boolean, Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var notifGranted by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        )
    }
    val notifPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        notifGranted = granted
    }
    var confSlider by remember(settings.confidenceThreshold) { mutableFloatStateOf((settings.confidenceThreshold * 100).toFloat()) }
    var rrSlider by remember(settings.minRiskReward) { mutableFloatStateOf(settings.minRiskReward.toFloat()) }
    var capitalText by remember(settings.initialPaperCapital) { mutableStateOf(settings.initialPaperCapital.toLong().toString()) }
    var riskPctSlider by remember(settings.maxRiskPerTradePct) { mutableFloatStateOf(settings.maxRiskPerTradePct.toFloat()) }
    var slipSlider by remember(settings.slippageBps) { mutableFloatStateOf(settings.slippageBps.toFloat()) }

    var wsUrl by remember(settings.brokerWsUrl) { mutableStateOf(settings.brokerWsUrl) }
    var brokerToken by remember { mutableStateOf("") }
    var newsKey by remember { mutableStateOf("") }
    var tgToken by remember { mutableStateOf("") }
    var tgChatId by remember(settings.telegramChatId) { mutableStateOf(settings.telegramChatId) }

    val tfColors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = ApexSurface,
        unfocusedContainerColor = ApexSurface,
        focusedBorderColor = ApexBlue,
        unfocusedBorderColor = ApexBorder
    )

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Data Provider Mode
        item {
            TerminalCard {
                SectionHeader("Market Data Provider", "Explicit mode — never silently substitutes synthetic data")
                Spacer(Modifier.height(4.dp))
                Text(
                    "Yahoo 1m = free (slight delay) · Upstox = real-time (needs token) · Demo = practice numbers",
                    style = MaterialTheme.typography.labelSmall,
                    color = ApexTextMuted
                )
                Spacer(Modifier.height(8.dp))
                DataSourceMode.entries.forEach { mode ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(mode.label, style = MaterialTheme.typography.titleSmall, color = ApexTextPrimary)
                            Text(
                                if (mode.isSynthetic) "Synthetic GBM generator for offline testing" else "Real NSE feed / cache adapter",
                                style = MaterialTheme.typography.bodySmall,
                                color = ApexTextMuted
                            )
                        }
                        FilterChip(
                            selected = settings.dataSourceMode == mode,
                            onClick = { onSwitchMode(mode) },
                            label = { Text(if (settings.dataSourceMode == mode) "Active" else "Select") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = if (mode.isSynthetic) ApexAmber.copy(alpha = 0.2f) else ApexBlueSoft,
                                selectedLabelColor = if (mode.isSynthetic) ApexAmber else ApexBlue
                            ),
                            modifier = Modifier.testTag("mode_select_${mode.name}")
                        )
                    }
                }
            }
        }

        // Prediction & Signal Thresholds
        item {
            TerminalCard {
                SectionHeader("AI Signal Thresholds", "Default horizon & gating criteria")
                Spacer(Modifier.height(8.dp))
                Text("Default Interval", style = MaterialTheme.typography.bodySmall, color = ApexTextSecondary)
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CandleInterval.entries.forEach { iv ->
                        FilterChip(selected = settings.defaultInterval == iv, onClick = { onSetInterval(iv) }, label = { Text(iv.label) })
                    }
                }
                Text("Default Prediction Horizon", style = MaterialTheme.typography.bodySmall, color = ApexTextSecondary)
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PredictionHorizon.entries.forEach { h ->
                        FilterChip(selected = settings.defaultHorizon == h, onClick = { onSetHorizon(h) }, label = { Text(h.label) })
                    }
                }
                Spacer(Modifier.height(6.dp))
                SettingSlider("Min AI Confidence", "${confSlider.toInt()}%", confSlider, 25f..80f) { confSlider = it }
                SettingSlider("Min Reward vs Risk", PriceFormatter.num(rrSlider.toDouble(), 1), rrSlider, 1.0f..3.5f) { rrSlider = it }
                Button(
                    onClick = { onSaveThresholds(confSlider / 100.0, rrSlider.toDouble()) },
                    colors = ButtonDefaults.buttonColors(containerColor = ApexBlue),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Save Signal Thresholds") }
            }
        }

        // Risk & Capital Controls
        item {
            TerminalCard {
                SectionHeader("Risk & Paper Capital", "Realistic execution assumptions")
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = capitalText,
                    onValueChange = { capitalText = it.filter { c -> c.isDigit() } },
                    label = { Text("Virtual Starting Capital (₹)") },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    colors = tfColors,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                SettingSlider("Max Risk / Trade", "${PriceFormatter.num(riskPctSlider.toDouble(), 1)}%", riskPctSlider, 0.5f..8.0f) { riskPctSlider = it }
                SettingSlider("Price Slip Buffer (bps)", "${slipSlider.toInt()} bps", slipSlider, 0f..30f) { slipSlider = it }
                Button(
                    onClick = {
                        onSaveRisk(
                            capitalText.toDoubleOrNull() ?: 10_00_000.0,
                            riskPctSlider.toDouble(),
                            slipSlider.toDouble()
                        )
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ApexBlue),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Save Risk Parameters") }
            }
        }

        // Optional Authorized Broker / News / Telegram Credentials (never logged)
        item {
            TerminalCard {
                SectionHeader("Real-Time Broker Credentials", "Upstox API Bearer token or Custom WSS bridge · stored privately")
                Spacer(Modifier.height(4.dp))
                Text(
                    "For true tick-level NSE accuracy: select 'Upstox Real-Time NSE API' above and paste your daily Upstox Access Token below, OR select 'Custom Broker WebSocket' with a wss:// bridge sending {\"symbol\":\"RELIANCE\",\"ltp\":1285.4,\"volume\":12000,\"ts\":...}.",
                    style = MaterialTheme.typography.bodySmall,
                    color = ApexTextMuted
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = wsUrl,
                    onValueChange = { wsUrl = it },
                    label = { Text("Custom Broker WebSocket URL (wss://...)") },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    colors = tfColors,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = brokerToken,
                    onValueChange = { brokerToken = it },
                    label = { Text(if (settings.hasBrokerToken) "Upstox / Broker Token (Configured ••••)" else "Upstox / Broker Access Token") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    colors = tfColors,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                Button(
                    onClick = {
                        onSaveBroker(wsUrl, brokerToken.ifBlank { null })
                        brokerToken = ""
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ApexBlue),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Save Broker Config") }

                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = newsKey,
                    onValueChange = { newsKey = it },
                    label = { Text(if (settings.hasNewsKey) "News API Key (Configured ••••)" else "Optional News API Key") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    colors = tfColors,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(4.dp))
                Button(
                    onClick = {
                        onSaveNewsKey(newsKey)
                        newsKey = ""
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ApexBlue),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Save News Key") }

                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = tgToken,
                    onValueChange = { tgToken = it },
                    label = { Text(if (settings.hasTelegramToken) "Telegram Bot Token (Saved ••••)" else "Telegram Bot Token") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    colors = tfColors,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = tgChatId,
                    onValueChange = { tgChatId = it },
                    label = { Text("Telegram Chat ID") },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    colors = tfColors,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                Button(
                    onClick = {
                        onSaveTelegram(tgToken.ifBlank { null }, tgChatId)
                        tgToken = ""
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ApexBlue),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Save Telegram Alert Config") }
                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    onClick = onTestTelegram,
                    modifier = Modifier.fillMaxWidth().testTag("test_telegram_button")
                ) {
                    Text("Send Test Telegram Alert", color = ApexBlue)
                }
            }
        }

        // Notification Toggles + OS Push Permission
        item {
            TerminalCard {
                SectionHeader("Alert Preferences", "Android push notifications + Telegram delivery")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !notifGranted) {
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = { notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                        modifier = Modifier.fillMaxWidth().testTag("enable_push_permission_button")
                    ) {
                        Text("Enable Android Push Alerts", color = ApexBlue)
                    }
                    Spacer(Modifier.height(4.dp))
                } else {
                    Text(
                        "Push notifications enabled on this device.",
                        style = MaterialTheme.typography.bodySmall,
                        color = ApexBull
                    )
                }
                ToggleRow("New BUY / SELL / EXIT Signals", settings.notifySignals) {
                    onUpdateNotifications(it, settings.notifyStopTarget, settings.notifyDisconnect, settings.notifyMacroAlerts)
                }
                ToggleRow("Stop-Loss & Target Triggers", settings.notifyStopTarget) {
                    onUpdateNotifications(settings.notifySignals, it, settings.notifyDisconnect, settings.notifyMacroAlerts)
                }
                ToggleRow("Macro RISK-OFF Shift Alerts", settings.notifyMacroAlerts) {
                    onUpdateNotifications(settings.notifySignals, settings.notifyStopTarget, settings.notifyDisconnect, it)
                }
                ToggleRow("Market Feed Disconnection Alerts", settings.notifyDisconnect) {
                    onUpdateNotifications(settings.notifySignals, settings.notifyStopTarget, it, settings.notifyMacroAlerts)
                }
            }
        }

        // System Audit Logs
        item { SectionHeader("System Audit & Health Logs", "Recent ${logs.size} events") }
        items(logs.take(25), key = { it.id }) { log ->
            val col = when (log.level) {
                "ERROR" -> ApexBear
                "WARN" -> ApexAmber
                else -> ApexBull
            }
            TerminalCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        StatusPill(log.level, col, col.copy(alpha = 0.14f))
                        Text(log.component, style = MaterialTheme.typography.labelSmall, color = ApexBlue)
                    }
                    Text(
                        MarketTime.formatIstShort(log.timestampUtc),
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 9.sp,
                        color = ApexTextMuted
                    )
                }
                Spacer(Modifier.height(3.dp))
                Text(log.message, style = MaterialTheme.typography.bodySmall, color = ApexTextSecondary)
            }
        }
        item { Spacer(Modifier.height(68.dp)) }
    }
}

@Composable
private fun SettingSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit
) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = ApexTextSecondary)
        Text(valueText, fontFamily = JetBrainsMonoFamily, fontSize = 12.sp, color = ApexBlue)
    }
    Slider(
        value = value,
        onValueChange = onChange,
        valueRange = range,
        colors = SliderDefaults.colors(thumbColor = ApexBlue, activeTrackColor = ApexBlue)
    )
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = ApexTextPrimary)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
