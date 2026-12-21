package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.ConnectionState
import com.example.domain.DataSourceMode
import com.example.domain.MarketRegime
import com.example.domain.PredictionClass
import com.example.domain.SignalAction
import com.example.ui.theme.ApexAmber
import com.example.ui.theme.ApexAmberSoft
import com.example.ui.theme.ApexBear
import com.example.ui.theme.ApexBearSoft
import com.example.ui.theme.ApexBlue
import com.example.ui.theme.ApexBlueSoft
import com.example.ui.theme.ApexBorder
import com.example.ui.theme.ApexBull
import com.example.ui.theme.ApexBullSoft
import com.example.ui.theme.ApexCyan
import com.example.ui.theme.ApexSurface
import com.example.ui.theme.ApexSurfaceHigh
import com.example.ui.theme.ApexTextMuted
import com.example.ui.theme.ApexTextPrimary
import com.example.ui.theme.ApexTextSecondary
import com.example.ui.theme.JetBrainsMonoFamily

@Composable
fun TerminalCard(
    modifier: Modifier = Modifier,
    backgroundColor: Color = ApexSurface,
    borderColor: Color = ApexBorder,
    contentPadding: PaddingValues = PaddingValues(14.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        color = backgroundColor,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(modifier = Modifier.padding(contentPadding), content = content)
    }
}

@Composable
fun SectionHeader(
    title: String,
    subtitle: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = ApexTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = ApexTextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (actionLabel != null && onAction != null) {
            TextButton(onClick = onAction) {
                Text(
                    text = actionLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = ApexBlue
                )
            }
        }
    }
}

@Composable
fun StatusPill(
    text: String,
    textColor: Color,
    bgColor: Color,
    dotColor: Color? = null,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bgColor)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        if (dotColor != null) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = textColor,
            maxLines = 1
        )
    }
}

@Composable
fun SignalBadge(action: SignalAction, modifier: Modifier = Modifier) {
    val (fg, bg) = when (action) {
        SignalAction.BUY -> ApexBull to ApexBullSoft
        SignalAction.SELL -> ApexBear to ApexBearSoft
        SignalAction.HOLD -> ApexBlue to ApexBlueSoft
        SignalAction.EXIT -> ApexAmber to ApexAmberSoft
        SignalAction.NO_TRADE -> ApexTextSecondary to ApexSurfaceHigh
    }
    StatusPill(text = action.label, textColor = fg, bgColor = bg, modifier = modifier)
}

@Composable
fun PredictionBadge(predClass: PredictionClass, modifier: Modifier = Modifier) {
    val (fg, bg) = when (predClass) {
        PredictionClass.STRONG_BULLISH, PredictionClass.BULLISH -> ApexBull to ApexBullSoft
        PredictionClass.STRONG_BEARISH, PredictionClass.BEARISH -> ApexBear to ApexBearSoft
        PredictionClass.NEUTRAL -> ApexTextSecondary to ApexSurfaceHigh
    }
    StatusPill(text = predClass.shortLabel, textColor = fg, bgColor = bg, modifier = modifier)
}

@Composable
fun RegimeBadge(regime: MarketRegime, modifier: Modifier = Modifier) {
    val (fg, bg) = when (regime) {
        MarketRegime.STRONG_UPTREND -> ApexBull to ApexBullSoft
        MarketRegime.STRONG_DOWNTREND -> ApexBear to ApexBearSoft
        MarketRegime.HIGH_VOLATILITY -> ApexAmber to ApexAmberSoft
        MarketRegime.LOW_VOLATILITY -> ApexCyan to Color(0x1F00D4FF)
        MarketRegime.SIDEWAYS, MarketRegime.UNCERTAIN -> ApexTextSecondary to ApexSurfaceHigh
    }
    StatusPill(text = regime.shortLabel, textColor = fg, bgColor = bg, modifier = modifier)
}

@Composable
fun ConnectionStatusBadge(
    state: ConnectionState,
    mode: DataSourceMode,
    modifier: Modifier = Modifier
) {
    val (label, fg, bg) = when (state) {
        ConnectionState.CONNECTED -> Triple(mode.badge, ApexBull, ApexBullSoft)
        ConnectionState.CONNECTING -> Triple("SYNCING", ApexBlue, ApexBlueSoft)
        ConnectionState.DEGRADED -> Triple("STALE", ApexAmber, ApexAmberSoft)
        ConnectionState.DISCONNECTED -> Triple("OFFLINE", ApexBear, ApexBearSoft)
        ConnectionState.SYNTHETIC -> Triple("DEMO·SYNTH", ApexAmber, ApexAmberSoft)
    }
    StatusPill(text = label, textColor = fg, bgColor = bg, dotColor = fg, modifier = modifier)
}

@Composable
fun DataIntegrityBanner(
    connectionState: ConnectionState,
    mode: DataSourceMode,
    errorMessage: String?,
    onSwitchToDemo: () -> Unit,
    onRetryLive: () -> Unit,
    modifier: Modifier = Modifier
) {
    when {
        mode == DataSourceMode.SYNTHETIC_DEMO -> {
            BannerRow(
                icon = Icons.Outlined.Science,
                tint = ApexAmber,
                bg = ApexAmberSoft,
                message = "DEMO MODE · Synthetic data active. Prices & signals are simulated for research — switch to Live API in Settings.",
                actionText = "Live API",
                onAction = onRetryLive,
                testTag = "demo_mode_banner",
                modifier = modifier
            )
        }
        connectionState == ConnectionState.DISCONNECTED -> {
            BannerRow(
                icon = Icons.Outlined.CloudOff,
                tint = ApexBear,
                bg = ApexBearSoft,
                message = errorMessage ?: "Live provider unreachable. Real prices are NOT substituted silently.",
                actionText = "Use Demo",
                onAction = onSwitchToDemo,
                testTag = "disconnected_banner",
                modifier = modifier
            )
        }
        connectionState == ConnectionState.DEGRADED -> {
            BannerRow(
                icon = Icons.Outlined.WarningAmber,
                tint = ApexAmber,
                bg = ApexAmberSoft,
                message = "Feed is delayed/stale. New BUY/SELL signals are gated until fresh candles arrive.",
                actionText = "Retry",
                onAction = onRetryLive,
                testTag = "stale_banner",
                modifier = modifier
            )
        }
    }
}

@Composable
private fun BannerRow(
    icon: ImageVector,
    tint: Color,
    bg: Color,
    message: String,
    actionText: String,
    onAction: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag(testTag),
        color = bg,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.4f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = ApexTextPrimary,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onAction, modifier = Modifier.testTag("${testTag}_action")) {
                Text(actionText, color = tint, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
fun MetricCell(
    label: String,
    value: String,
    valueColor: Color = ApexTextPrimary,
    subtitle: String? = null,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Text(
            text = label.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = ApexTextMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = value,
            fontFamily = JetBrainsMonoFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 15.sp,
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (subtitle != null) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = ApexTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun EmptyStateCard(
    icon: ImageVector = Icons.Outlined.Info,
    title: String,
    description: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    TerminalCard(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = ApexTextMuted,
                modifier = Modifier.size(34.dp)
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = ApexTextPrimary
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = ApexTextSecondary
            )
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = onAction,
                    colors = ButtonDefaults.buttonColors(containerColor = ApexBlue)
                ) {
                    Text(actionLabel)
                }
            }
        }
    }
}

@Composable
fun DisclaimerStrip(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(ApexSurfaceHigh)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(18.dp)
                .background(ApexBlue, RoundedCornerShape(2.dp))
        )
        Text(
            text = "Simulation & quantitative research only. No real-money broker execution. Model probabilities are calibrated estimates, never guaranteed outcomes.",
            style = MaterialTheme.typography.bodySmall,
            color = ApexTextMuted
        )
    }
}
