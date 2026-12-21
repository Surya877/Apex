package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "historical_candles",
    primaryKeys = ["symbol", "intervalKey", "timestampUtc"],
    indices = [Index("symbol", "intervalKey")]
)
data class CandleEntity(
    val symbol: String,
    val intervalKey: String,
    val timestampUtc: Long,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val volume: Long,
    val isSynthetic: Boolean
)

@Entity(
    tableName = "model_predictions",
    indices = [Index("symbol"), Index("generatedAtUtc"), Index("evaluated")]
)
data class PredictionEntity(
    @PrimaryKey val id: String,
    val symbol: String,
    val intervalKey: String,
    val horizonKey: String,
    val modelId: String,
    val modelVersion: String,
    val predictedClass: String,
    val predictedProbability: Double,
    val probabilitiesCsv: String,
    val expectedReturnPct: Double,
    val modelAgreement: Double,
    val regimeKey: String,
    val referencePrice: Double,
    val generatedAtUtc: Long,
    val expiresAtUtc: Long,
    val isSynthetic: Boolean,
    val evaluated: Boolean = false,
    val actualPrice: Double? = null,
    val actualClass: String? = null,
    val isCorrect: Boolean? = null,
    val evaluatedAtUtc: Long? = null
)

@Entity(
    tableName = "trading_signals",
    indices = [Index("symbol"), Index("generatedAtUtc"), Index("action")]
)
data class SignalEntity(
    @PrimaryKey val id: String,
    val symbol: String,
    val action: String,
    val referencePrice: Double,
    val predictedClass: String,
    val horizonKey: String,
    val entryLow: Double,
    val entryHigh: Double,
    val stopLoss: Double,
    val target1: Double,
    val target2: Double,
    val riskRewardRatio: Double,
    val confidence: Double,
    val modelAgreement: Double,
    val probabilitiesCsv: String,
    val technicalSummary: String,
    val explanation: String,
    val regimeKey: String,
    val generatedAtUtc: Long,
    val expiresAtUtc: Long,
    val validityStatus: String,
    val isStale: Boolean,
    val isSynthetic: Boolean,
    val outcomePrice: Double? = null,
    val outcomeClass: String? = null,
    val isCorrect: Boolean? = null
)

@Entity(tableName = "paper_accounts")
data class PaperAccountEntity(
    @PrimaryKey val id: Int = 1,
    val initialCapital: Double,
    val cashBalance: Double,
    val realizedPnl: Double,
    val totalFeesPaid: Double,
    val updatedAtUtc: Long
)

@Entity(
    tableName = "paper_orders",
    indices = [Index("symbol"), Index("createdAtUtc")]
)
data class PaperOrderEntity(
    @PrimaryKey val id: String,
    val symbol: String,
    val side: String,
    val orderType: String,
    val quantity: Int,
    val requestedPrice: Double,
    val executedPrice: Double?,
    val stopLoss: Double?,
    val targetPrice: Double?,
    val fees: Double,
    val slippageCost: Double,
    val status: String,
    val rejectionReason: String?,
    val createdAtUtc: Long,
    val executedAtUtc: Long?
)

@Entity(tableName = "paper_positions")
data class PaperPositionEntity(
    @PrimaryKey val symbol: String,
    val quantity: Int,
    val avgEntryPrice: Double,
    val stopLoss: Double?,
    val targetPrice: Double?,
    val openedAtUtc: Long,
    val updatedAtUtc: Long
)

@Entity(
    tableName = "paper_trades",
    indices = [Index("symbol"), Index("closedAtUtc")]
)
data class PaperTradeEntity(
    @PrimaryKey val id: String,
    val symbol: String,
    val side: String,
    val quantity: Int,
    val entryPrice: Double,
    val exitPrice: Double,
    val fees: Double,
    val netPnl: Double,
    val returnPct: Double,
    val exitReason: String,
    val openedAtUtc: Long,
    val closedAtUtc: Long
)

@Entity(tableName = "backtest_runs")
data class BacktestRunEntity(
    @PrimaryKey val id: String,
    val symbol: String,
    val strategyKey: String,
    val intervalKey: String,
    val initialCapital: Double,
    val totalReturnPct: Double,
    val annualizedReturnPct: Double,
    val benchmarkReturnPct: Double,
    val winRatePct: Double,
    val profitFactor: Double,
    val maxDrawdownPct: Double,
    val sharpeRatio: Double,
    val sortinoRatio: Double,
    val tradeCount: Int,
    val isSynthetic: Boolean,
    val executedAtUtc: Long
)

@Entity(tableName = "equity_snapshots")
data class EquitySnapshotEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestampUtc: Long,
    val totalEquity: Double,
    val cashBalance: Double
)

@Entity(tableName = "system_logs", indices = [Index("timestampUtc")])
data class SystemLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestampUtc: Long,
    val level: String,
    val component: String,
    val message: String
)

@Entity(tableName = "app_notifications", indices = [Index("timestampUtc")])
data class NotificationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestampUtc: Long,
    val title: String,
    val body: String,
    val category: String,
    val symbol: String?,
    val isRead: Boolean = false
)

@Entity(tableName = "macro_briefings", indices = [Index("generatedAtUtc")])
data class MacroBriefingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val generatedAtUtc: Long,
    val globalBias: String,
    val macroImpactScore: Int,
    val niftyShortTermTilt: String,
    val executiveSummary: String,
    val driversJson: String,
    val keyRisksJson: String,
    val combinedSignalGuidance: String,
    val sourceHeadlinesCount: Int
)

@Entity(tableName = "custom_symbols")
data class CustomSymbolEntity(
    @PrimaryKey val symbol: String,
    val displayName: String,
    val yahooTicker: String,
    val exchange: String,
    val sector: String,
    val currency: String,
    val isIndex: Boolean,
    val addedAtUtc: Long
)

