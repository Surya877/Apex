package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.IndicatorSnapshot
import com.example.ui.theme.ApexAmber
import com.example.ui.theme.ApexBear
import com.example.ui.theme.ApexBgElevated
import com.example.ui.theme.ApexBlue
import com.example.ui.theme.ApexBlueSoft
import com.example.ui.theme.ApexBull
import com.example.ui.theme.ApexSurface
import com.example.ui.theme.ApexSurfaceHigh
import com.example.ui.theme.ApexTextMuted
import com.example.ui.theme.ApexTextPrimary
import com.example.ui.theme.ApexTextSecondary

data class GlossaryEntry(
    val term: String,
    val category: String,
    val simpleMeaning: String,
    val example: String
)

private val beginnerGlossary = listOf(
    GlossaryEntry("BUY / SELL", "Signals", "AI suggests price may go up (BUY) or down (SELL).", "Only triggers when confidence and reward-vs-risk pass strict safety checks."),
    GlossaryEntry("NO TRADE / HOLD", "Signals", "Conditions are unclear or risky, so waiting is safer.", "Not trading protects your capital when signals disagree."),
    GlossaryEntry("Stop Loss (SL)", "Risk", "An automatic exit price that limits how much you can lose.", "If you buy at ₹1,000 with SL at ₹970, your max loss is ₹30 per share."),
    GlossaryEntry("Target (TP)", "Risk", "An automatic sell price to lock in your profit.", "Buying at ₹1,000 with Target at ₹1,060 aims for ₹60 profit per share."),
    GlossaryEntry("R:R (Reward vs Risk)", "Risk", "Compares how much you could gain vs what you could lose.", "R:R 2.0 means risking ₹100 to try to make ₹200."),
    GlossaryEntry("Market vs Limit Order", "Risk", "Market buys instantly at the current price; Limit waits for your exact price.", "Use Limit if you only want to buy when a stock dips."),
    GlossaryEntry("Safe Qty Calculator", "Risk", "Finds how many shares you can buy without risking too much of your balance.", "With 2% max risk on ₹10L, worst-case loss is capped at ₹20,000."),
    GlossaryEntry("Risk On / Risk Off", "Macro", "Risk On = investors feel confident and buy stocks. Risk Off = cautious mood.", "Wars, oil spikes, or rate hikes often cause Risk Off days."),
    GlossaryEntry("India VIX", "Macro", "Measures expected market swings ('fear gauge').", "Higher VIX means bigger, riskier price jumps."),
    GlossaryEntry("USD/INR & Crude Oil", "Macro", "A weaker Rupee or higher Brent oil usually costs Indian companies more.", "Rising oil tends to pressure paint, auto, and airline stocks."),
    GlossaryEntry("Breadth (Adv / Dec)", "Macro", "Counts how many stocks are going up (green) vs down (red).", "12 rising vs 3 falling shows broad market strength."),
    GlossaryEntry("RSI (14)", "Indicators", "Shows if a stock rose or fell too fast on a 0–100 scale.", "Under 30 = oversold (might bounce). Over 70 = overbought (might cool off)."),
    GlossaryEntry("EMA / SMA", "Indicators", "Average price over recent bars, smoothing out noise.", "Price above EMA 9 & 21 generally signals an upward trend."),
    GlossaryEntry("VWAP", "Indicators", "Today's average price weighted by trading volume.", "Big institutions often view prices above VWAP as bullish."),
    GlossaryEntry("ATR (14)", "Indicators", "Typical price swing (up/down) per candle.", "Higher ATR means you need a wider Stop Loss so normal noise won't exit you."),
    GlossaryEntry("ADX (Trend Strength)", "Indicators", "Measures how strong the current trend is (not its direction).", "Under 20 = choppy/sideways. Over 25 = clear trend."),
    GlossaryEntry("AI Confidence", "AI Scores", "How likely the AI thinks the move is, adjusted using past tests.", "60% means historically similar setups moved that way ~6 out of 10 times."),
    GlossaryEntry("Model Agreement", "AI Scores", "How many of the 4 independent ML models agree on direction.", "100% means all 4 agree; lower means mixed views."),
    GlossaryEntry("Brier & LogLoss", "AI Scores", "Measure how honest the AI's confidence scores are.", "Lower numbers are better — confident wrong guesses get penalized."),
    GlossaryEntry("Max Drop (Drawdown)", "AI Scores", "Biggest peak-to-bottom dip your account suffered in a backtest.", "Lower is calmer and easier to stick with."),
    GlossaryEntry("Paper Trading", "Risk", "Practice trading with ₹10,00,000 virtual cash — zero real money.", "Ideal for learning before ever risking real savings.")
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BeginnerGuideSheet(onDismiss: () -> Unit) {
    var selectedCategory by remember { mutableStateOf("All") }
    val categories = remember { listOf("All", "Signals", "Risk", "Macro", "Indicators", "AI Scores") }
    val filtered = remember(selectedCategory) {
        if (selectedCategory == "All") beginnerGlossary
        else beginnerGlossary.filter { it.category == selectedCategory }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = ApexBgElevated
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 20.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.MenuBook,
                    contentDescription = "Beginner Guide",
                    tint = ApexBlue,
                    modifier = Modifier.size(22.dp)
                )
                Column {
                    Text("Beginner's Guide & Dictionary", style = MaterialTheme.typography.titleMedium, color = ApexTextPrimary)
                    Text("Simple, plain-English explanations of every term in Apex Trader AI", fontSize = 11.sp, color = ApexTextMuted)
                }
            }

            Spacer(Modifier.height(12.dp))

            // 3-step Quick Start card
            TerminalCard(borderColor = ApexBlue.copy(alpha = 0.4f)) {
                Text("Quick 3-Step Start", style = MaterialTheme.typography.titleSmall, color = ApexBlue)
                Spacer(Modifier.height(6.dp))
                QuickStartStep("1", "Check today's market mood", "On Overview, read NIFTY 50, the Global Macro Strip, and tap Analyze World Events.")
                QuickStartStep("2", "Inspect any stock simply", "Tap a stock to view its Plain-English Summary and tap Run AI Verdict.")
                QuickStartStep("3", "Practice with zero risk", "Go to Trade to place practice orders using virtual cash, Stop Loss, and Safe Qty.")
            }

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                categories.forEach { cat ->
                    FilterChip(
                        selected = selectedCategory == cat,
                        onClick = { selectedCategory = cat },
                        label = { Text(cat, fontSize = 11.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = ApexBlueSoft,
                            selectedLabelColor = ApexBlue
                        ),
                        modifier = Modifier.testTag("guide_cat_$cat")
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(300.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(filtered, key = { it.term }) { entry ->
                    TerminalCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(entry.term, style = MaterialTheme.typography.titleSmall, color = ApexTextPrimary)
                            StatusPill(entry.category, ApexBlue, ApexBlueSoft)
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(entry.simpleMeaning, style = MaterialTheme.typography.bodySmall, color = ApexTextPrimary)
                        Spacer(Modifier.height(3.dp))
                        Text("Tip: ${entry.example}", style = MaterialTheme.typography.bodySmall, fontSize = 11.sp, color = ApexTextSecondary)
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickStartStep(num: String, title: String, desc: String) {
    Row(
        modifier = Modifier.padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(CircleShape)
                .background(ApexBlueSoft),
            contentAlignment = Alignment.Center
        ) {
            Text(num, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = ApexBlue)
        }
        Column {
            Text(title, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = ApexTextPrimary)
            Text(desc, style = MaterialTheme.typography.bodySmall, fontSize = 11.sp, color = ApexTextSecondary)
        }
    }
}

data class PlainEnglishBullet(
    val label: String,
    val status: String,
    val detail: String,
    val sentiment: Int // 1 bullish, 0 neutral, -1 bearish
)

/**
 * Translates raw technical indicators into short, beginner-readable plain English sentences.
 */
fun buildPlainEnglishSummary(ind: IndicatorSnapshot, price: Double): List<PlainEnglishBullet> {
    val trendBullet = when {
        price > ind.ema9 && ind.ema9 > ind.ema21 -> PlainEnglishBullet(
            "Trend", "Going Up",
            "Price is trading above both short-term averages (EMA 9 & 21).", 1
        )
        price < ind.ema9 && ind.ema9 < ind.ema21 -> PlainEnglishBullet(
            "Trend", "Going Down",
            "Price is trading below both short-term averages (EMA 9 & 21).", -1
        )
        else -> PlainEnglishBullet(
            "Trend", "Sideways",
            "Short-term averages are mixed — wait for a clearer direction.", 0
        )
    }

    val rsiBullet = when {
        ind.rsi14 >= 70.0 -> PlainEnglishBullet(
            "Momentum", "Overbought",
            "RSI is ${String.format("%.0f", ind.rsi14)} (>70). Stock jumped fast and may cool down.", -1
        )
        ind.rsi14 <= 30.0 -> PlainEnglishBullet(
            "Momentum", "Oversold",
            "RSI is ${String.format("%.0f", ind.rsi14)} (<30). Stock dropped fast and could bounce.", 1
        )
        else -> PlainEnglishBullet(
            "Momentum", "Balanced",
            "RSI is ${String.format("%.0f", ind.rsi14)} (healthy middle range between 30 and 70).", 0
        )
    }

    val vwapBullet = if (price >= ind.vwap) {
        PlainEnglishBullet("Buyer Demand", "Above Avg", "Trading above today's average price (VWAP) — buyers are slightly in control.", 1)
    } else {
        PlainEnglishBullet("Buyer Demand", "Below Avg", "Trading below today's average price (VWAP) — sellers are slightly in control.", -1)
    }

    val volBullet = if (ind.relativeVolume >= 1.3) {
        PlainEnglishBullet("Activity", "High Volume", "Trading volume is ${String.format("%.1f", ind.relativeVolume)}x normal — stronger conviction behind moves.", 0)
    } else {
        PlainEnglishBullet("Activity", "Normal Volume", "Typical swing is ~₹${String.format("%.1f", ind.atr14)} per candle.", 0)
    }

    return listOf(trendBullet, rsiBullet, vwapBullet, volBullet)
}

fun sentimentColor(sentiment: Int) = when {
    sentiment > 0 -> ApexBull
    sentiment < 0 -> ApexBear
    else -> ApexAmber
}
