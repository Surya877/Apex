package com.example

import com.example.core.CsvExporter
import com.example.core.SymbolRegistry
import com.example.data.local.MacroBriefingEntity
import com.example.data.local.PaperTradeEntity
import com.example.data.market.CandleValidator
import com.example.data.market.SyntheticDemoProvider
import com.example.domain.BacktestConfig
import com.example.domain.BacktestStrategy
import com.example.domain.Candle
import com.example.domain.CandleInterval
import com.example.domain.PredictionHorizon
import com.example.domain.SignalAction
import com.example.quant.BacktestEngine
import com.example.quant.PredictionEngine
import com.example.quant.RiskCalculator
import com.example.quant.SignalEngine
import com.example.quant.TechnicalAnalysisEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ApexQuantTests {

    private fun sampleCandles(count: Int = 220): List<Candle> {
        val inst = SymbolRegistry.find("RELIANCE")!!
        return SyntheticDemoProvider().generateSeries(inst, CandleInterval.M15, count, endTimeUtc = 1_735_000_000_000L)
    }

    @Test
    fun `candle validator removes duplicates NaNs and clamps wicks`() {
        val raw = listOf(
            Candle("TEST", CandleInterval.M15, 1000L, 100.0, 99.0, 101.0, 100.5, 500L),
            Candle("TEST", CandleInterval.M15, 1000L, 100.0, 103.0, 98.0, 101.0, 700L),
            Candle("TEST", CandleInterval.M15, 2000L, Double.NaN, 105.0, 99.0, 100.0, 100L),
            Candle("TEST", CandleInterval.M15, 3000L, -5.0, 105.0, 99.0, 100.0, 100L)
        )
        val clean = CandleValidator.sanitize(raw)
        assertEquals(1, clean.size)
        assertEquals(101.0, clean.first().close, 1e-6)
        assertTrue(clean.first().high >= clean.first().open)
        assertTrue(clean.first().low <= clean.first().open)
    }

    @Test
    fun `chronological splits enforce strict order and purge gap against leakage`() {
        val purge = 4
        val (train, valRange, test) = PredictionEngine.computeChronologicalSplits(usableCount = 200, purgeGap = purge)
        assertTrue("Train must end before validation starts", train.last < valRange.first)
        assertTrue("Purge gap missing between train and validation", valRange.first - (train.last + 1) >= purge)
        assertTrue("Validation must end before test starts", valRange.last < test.first)
        assertTrue("Purge gap missing between validation and test", test.first - (valRange.last + 1) >= purge)
    }

    @Test
    fun `technical features are strictly causal with zero future leakage`() {
        val candles = sampleCandles(160)
        val (matFull, _) = TechnicalAnalysisEngine.extractFeatureMatrix(candles)

        // Mutate the future candles drastically after index 100
        val mutated = candles.mapIndexed { idx, c ->
            if (idx > 100) c.copy(open = c.open * 3.0, high = c.high * 3.0, low = c.low * 3.0, close = c.close * 3.0, volume = c.volume * 5)
            else c
        }
        val (matMutated, _) = TechnicalAnalysisEngine.extractFeatureMatrix(mutated)

        for (i in 0..100) {
            for (j in matFull[i].indices) {
                assertTrue(
                    "Leakage detected at bar $i feature $j: ${matFull[i][j]} vs ${matMutated[i][j]}",
                    abs(matFull[i][j] - matMutated[i][j]) < 1e-9
                )
            }
        }
    }

    @Test
    fun `prediction engine trains all independent models with calibrated probabilities`() {
        val candles = sampleCandles(240)
        val engine = PredictionEngine()
        val bundle = engine.trainAndPredict("RELIANCE", candles, CandleInterval.M15, PredictionHorizon.H1)

        val probSum = bundle.latestPrediction.probabilities.sum()
        assertEquals(1.0, probSum, 1e-4)
        assertEquals(5, bundle.latestPrediction.probabilities.size)
        assertEquals(4, bundle.latestPrediction.modelOutputs.size)
        assertEquals(5, bundle.evaluation.models.size) // ensemble + 4 independent models
        assertTrue(bundle.evaluation.testSamples > 0)
        assertTrue(bundle.latestPrediction.modelAgreement in 0.0..1.0)
    }

    @Test
    fun `stale price feed always gates signal to NO_TRADE`() {
        val candles = sampleCandles(220)
        val indicators = TechnicalAnalysisEngine.computeSeries(candles).latest
        val trained = PredictionEngine().trainAndPredict("RELIANCE", candles, CandleInterval.M15, PredictionHorizon.H1)
        val stalePred = trained.latestPrediction.copy(isStale = true, calibratedConfidence = 0.95)
        val sig = SignalEngine.generateSignal(
            prediction = stalePred,
            indicators = indicators,
            confidenceThreshold = 0.30,
            minRiskReward = 1.0,
            hasOpenPosition = false
        )
        assertEquals(SignalAction.NO_TRADE, sig.action)
        assertEquals("STALE", sig.validityStatus)
        assertTrue(sig.explanation.contains("stale", ignoreCase = true))
    }

    @Test
    fun `signal duplicate suppression works within cooldown window`() {
        val candles = sampleCandles(200)
        val indicators = TechnicalAnalysisEngine.computeSeries(candles).latest
        val trained = PredictionEngine().trainAndPredict("RELIANCE", candles, CandleInterval.M15, PredictionHorizon.H1)
        val sig = SignalEngine.generateSignal(trained.latestPrediction, indicators, 0.40, 1.4, false)
        assertTrue(SignalEngine.isDuplicate(sig.action.name, sig.generatedAtUtc - 60_000L, sig))
        assertFalse(SignalEngine.isDuplicate(sig.action.name, sig.generatedAtUtc - 3 * 3600_000L, sig))
    }

    @Test
    fun `backtesting engine executes causally and computes risk metrics`() {
        val candles = sampleCandles(240)
        val result = BacktestEngine.run(
            candles = candles,
            config = BacktestConfig(
                symbol = "RELIANCE",
                strategy = BacktestStrategy.EMA_TREND,
                interval = CandleInterval.M15,
                initialCapital = 10_00_000.0
            )
        )
        assertTrue(result.equityCurve.isNotEmpty())
        assertTrue(result.maxDrawdownPct >= 0.0)
        assertTrue(result.totalReturnPct.isFinite())
        assertTrue(result.sharpeRatio.isFinite())
    }

    @Test
    fun `risk calculator sizes shares by max loss budget and computes RR`() {
        val res = RiskCalculator.calculate(
            capital = 10_00_000.0,
            maxRiskPct = 2.0,
            entryPrice = 1000.0,
            stopLoss = 950.0,
            targetPrice = 1100.0
        )
        assertNotNull(res)
        assertEquals(20_000.0, res!!.maxLossBudgetInr, 1e-6)
        assertEquals(50.0, res.riskPerShareInr, 1e-6)
        assertEquals(400, res.recommendedQty)
        assertEquals(2.0, res.riskRewardRatio!!, 1e-6)
    }

    @Test
    fun `symbol registry normalizes NSE BSE and US custom tickers`() {
        val nse = SymbolRegistry.normalizeCustomTicker("zomato", "Zomato", "NSE", "Tech")!!
        assertEquals("ZOMATO", nse.symbol)
        assertEquals("ZOMATO.NS", nse.yahooTicker)
        assertEquals("NSE", nse.exchange)

        val bse = SymbolRegistry.normalizeCustomTicker("RELIANCE", "", "BSE", "Energy")!!
        assertEquals("RELIANCE.BO", bse.yahooTicker)
        assertEquals("BSE", bse.exchange)

        val us = SymbolRegistry.normalizeCustomTicker("aapl", "Apple Inc", "US", "Tech")!!
        assertEquals("AAPL", us.symbol)
        assertEquals("AAPL", us.yahooTicker)
        assertEquals("USD", us.currency)
    }

    @Test
    fun `csv exporter escapes commas and quotes properly`() {
        val trade = PaperTradeEntity(
            id = "TRD_1", symbol = "RELIANCE", side = "SELL", quantity = 10,
            entryPrice = 1200.0, exitPrice = 1250.0, fees = 15.0, netPnl = 485.0,
            returnPct = 4.04, exitReason = "Target, \"Hit\"", openedAtUtc = 1_735_000_000_000L, closedAtUtc = 1_735_003_600_000L
        )
        val csv = CsvExporter.paperTradesToCsv(listOf(trade))
        assertTrue(csv.contains("\"Target, \"\"Hit\"\"\""))

        val briefing = MacroBriefingEntity(
            id = 1L, generatedAtUtc = 1_735_000_000_000L, globalBias = "RISK_OFF",
            macroImpactScore = -45, niftyShortTermTilt = "BEARISH",
            executiveSummary = "Crude oil up, INR weak", driversJson = "[]",
            keyRisksJson = "[]", combinedSignalGuidance = "Stay selective", sourceHeadlinesCount = 12
        )
        val bCsv = CsvExporter.macroBriefingsToCsv(listOf(briefing))
        assertTrue(bCsv.contains("RISK_OFF,-45,BEARISH,12,\"Crude oil up, INR weak\""))
    }
}

