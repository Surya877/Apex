package com.example.quant

import com.example.domain.CalibrationBucket
import com.example.domain.Candle
import com.example.domain.CandleInterval
import com.example.domain.EnsemblePrediction
import com.example.domain.EvaluationSummary
import com.example.domain.FeatureImportance
import com.example.domain.ModelMetrics
import com.example.domain.ModelOutput
import com.example.domain.PredictionClass
import com.example.domain.PredictionHorizon
import com.example.domain.WalkForwardFold
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Strictly causal chronological ML training, validation, calibration, and ensemble inference engine.
 * Enforces:
 * 1) No random shuffling of time series data.
 * 2) Purge gap == horizonBars between train / validation / test sets to eliminate label overlap leakage.
 * 3) Standardizer fitted ONLY on training slice and applied to val/test/inference.
 * 4) Temperature scaling calibration fitted ONLY on validation slice.
 * 5) Honest out-of-sample evaluation (Accuracy, Macro Precision/Recall/F1, Confusion Matrix, Brier, LogLoss).
 */
class PredictionEngine {

    private class FeatureScaler(val means: DoubleArray, val stds: DoubleArray) {
        fun transform(x: DoubleArray): DoubleArray = DoubleArray(x.size) { j ->
            ((x[j] - means[j]) / stds[j]).coerceIn(-5.0, 5.0)
        }

        fun transformAll(mat: Array<DoubleArray>): Array<DoubleArray> =
            Array(mat.size) { i -> transform(mat[i]) }

        companion object {
            fun fit(trainX: Array<DoubleArray>): FeatureScaler {
                val n = trainX.size
                val d = trainX[0].size
                val means = DoubleArray(d)
                val stds = DoubleArray(d) { 1.0 }
                for (j in 0 until d) {
                    var sum = 0.0
                    for (i in 0 until n) sum += trainX[i][j]
                    val mean = sum / n
                    means[j] = mean
                    var sq = 0.0
                    for (i in 0 until n) {
                        val diff = trainX[i][j] - mean
                        sq += diff * diff
                    }
                    stds[j] = max(1e-6, sqrt(sq / n))
                }
                return FeatureScaler(means, stds)
            }
        }
    }

    data class TrainedBundle(
        val symbol: String,
        val interval: CandleInterval,
        val horizon: PredictionHorizon,
        val latestPrediction: EnsemblePrediction,
        val evaluation: EvaluationSummary,
        val historicalSignals: Array<DoubleArray> // strictly out-of-sample/walk-forward class probs where available
    )

    companion object {
        const val MODEL_VERSION = "ensemble-v1.2"

        /** Classifies a realized percentage return into the 5 directional buckets. */
        fun returnToClass(returnPct: Double, strongThreshPct: Double, mildThreshPct: Double): PredictionClass {
            return when {
                returnPct >= strongThreshPct -> PredictionClass.STRONG_BULLISH
                returnPct >= mildThreshPct -> PredictionClass.BULLISH
                returnPct <= -strongThreshPct -> PredictionClass.STRONG_BEARISH
                returnPct <= -mildThreshPct -> PredictionClass.BEARISH
                else -> PredictionClass.NEUTRAL
            }
        }

        fun thresholdsForHorizon(interval: CandleInterval, horizonBars: Int): Pair<Double, Double> {
            val baseVolScale = when (interval) {
                CandleInterval.M5 -> 0.16
                CandleInterval.M15 -> 0.25
                CandleInterval.M30 -> 0.35
                CandleInterval.H1 -> 0.48
                CandleInterval.D1 -> 0.90
            }
            val hScale = sqrt(max(1, horizonBars).toDouble()) * 0.72
            val mild = baseVolScale * hScale
            val strong = mild * 2.2
            return strong to mild
        }

        /** Computes horizon bars relative to candle interval cleanly. */
        fun horizonBars(interval: CandleInterval, horizon: PredictionHorizon): Int {
            return when {
                interval == CandleInterval.D1 -> 1
                else -> max(1, (horizon.durationMillis / interval.durationMillis).toInt()).coerceAtMost(8)
            }
        }

        /**
         * Verifies strict chronological order and purge gap between splits.
         * Used in automated leakage prevention tests.
         */
        fun computeChronologicalSplits(
            usableCount: Int,
            purgeGap: Int
        ): Triple<IntRange, IntRange, IntRange> {
            val trainEnd = (usableCount * 0.60).toInt().coerceAtLeast(30)
            val valStart = (trainEnd + purgeGap).coerceAtMost(usableCount - 1)
            val valEnd = (usableCount * 0.80).toInt().coerceAtLeast(valStart + 8)
            val testStart = (valEnd + purgeGap).coerceAtMost(usableCount - 1)
            val trainRange = 0 until trainEnd.coerceAtMost(usableCount)
            val valRange = valStart until valEnd.coerceAtMost(usableCount)
            val testRange = testStart until usableCount
            return Triple(trainRange, valRange, testRange)
        }
    }

    fun trainAndPredict(
        symbol: String,
        candles: List<Candle>,
        interval: CandleInterval,
        horizon: PredictionHorizon
    ): TrainedBundle {
        require(candles.size >= 85) { "At least 85 candles required for chronological ML training" }
        val (featuresAll, regimesAll) = TechnicalAnalysisEngine.extractFeatureMatrix(candles)
        val hBars = horizonBars(interval, horizon)
        val (strongPct, mildPct) = thresholdsForHorizon(interval, hBars)
        val warmup = 25 // skip unstable initial indicator warmup bars
        val usableEnd = candles.size - hBars // strictly labeled samples only

        val usableX = ArrayList<DoubleArray>(usableEnd - warmup)
        val usableY = ArrayList<Int>(usableEnd - warmup)
        val usableRets = ArrayList<Double>(usableEnd - warmup)

        for (i in warmup until usableEnd) {
            val fwdRetPct = ((candles[i + hBars].close - candles[i].close) / max(1e-6, candles[i].close)) * 100.0
            usableX.add(featuresAll[i])
            usableY.add(returnToClass(fwdRetPct, strongPct, mildPct).ordinal)
            usableRets.add(fwdRetPct)
        }

        val totalUsable = usableX.size
        require(totalUsable >= 55) { "Insufficient labeled samples ($totalUsable) after warmup" }

        val (trainRange, valRange, testRange) = computeChronologicalSplits(totalUsable, purgeGap = hBars)
        val rawTrainX = Array(trainRange.count()) { usableX[trainRange.first + it] }
        val trainY = IntArray(trainRange.count()) { usableY[trainRange.first + it] }
        val trainRets = DoubleArray(trainRange.count()) { usableRets[trainRange.first + it] }

        val rawValX = Array(valRange.count()) { usableX[valRange.first + it] }
        val valY = IntArray(valRange.count()) { usableY[valRange.first + it] }

        val rawTestX = Array(testRange.count()) { usableX[testRange.first + it] }
        val testY = IntArray(testRange.count()) { usableY[testRange.first + it] }

        // Fit scaler ONLY on training split
        val scaler = FeatureScaler.fit(rawTrainX)
        val trainX = scaler.transformAll(rawTrainX)
        val valX = scaler.transformAll(rawValX)
        val testX = scaler.transformAll(rawTestX)

        // Conditional historical mean return per class computed strictly on training slice
        val classMeanRet = DoubleArray(MlMath.NUM_CLASSES)
        val classCount = IntArray(MlMath.NUM_CLASSES)
        for (i in trainY.indices) {
            classMeanRet[trainY[i]] += trainRets[i]
            classCount[trainY[i]]++
        }
        for (c in 0 until MlMath.NUM_CLASSES) {
            classMeanRet[c] = if (classCount[c] > 0) classMeanRet[c] / classCount[c] else 0.0
        }

        // Train independent models
        val models: List<QuantClassifier> = listOf(
            RandomForestClassifier(),
            GradientBoostedClassifier(),
            LogisticRegressionClassifier(),
            SequenceMlpClassifier()
        )
        models.forEach { it.fit(trainX, trainY) }

        // Compute validation log-loss to derive honest inverse-loss ensemble weights & calibration temperature
        val valLogLosses = DoubleArray(models.size)
        val valProbsByModel = Array(models.size) { m ->
            Array(valX.size) { i -> models[m].predictProba(valX[i]) }
        }
        for (m in models.indices) {
            valLogLosses[m] = computeLogLoss(valProbsByModel[m], valY)
        }
        val ensembleWeights = computeInverseLossWeights(valLogLosses)

        // Temperature calibration on validation set via grid search
        val rawValEnsemble = Array(valX.size) { i ->
            blendProbs(models.indices.map { m -> valProbsByModel[m][i] }, ensembleWeights)
        }
        val bestTemp = fitTemperature(rawValEnsemble, valY)

        // Out-of-sample test evaluation
        val metricsList = mutableListOf<ModelMetrics>()
        val testProbsByModel = Array(models.size) { m ->
            Array(testX.size) { i -> models[m].predictProba(testX[i]) }
        }
        for (m in models.indices) {
            metricsList.add(
                evaluatePredictions(
                    modelId = models[m].modelId,
                    modelName = models[m].modelName,
                    actual = testY,
                    probs = testProbsByModel[m]
                )
            )
        }
        val testEnsembleProbs = Array(testX.size) { i ->
            val blended = blendProbs(models.indices.map { m -> testProbsByModel[m][i] }, ensembleWeights)
            MlMath.applyTemperature(blended, bestTemp)
        }
        val ensembleMetrics = evaluatePredictions(
            modelId = "ensemble_v1",
            modelName = "Ensemble (Meta)",
            actual = testY,
            probs = testEnsembleProbs
        )
        metricsList.add(0, ensembleMetrics)

        val calBuckets = computeCalibrationBuckets(testEnsembleProbs, testY)
        val walkFolds = runWalkForwardCv(usableX, usableY, purgeGap = hBars)

        // Aggregated feature importances
        val featCount = TechnicalAnalysisEngine.FEATURE_NAMES.size
        val aggImp = DoubleArray(featCount)
        for (m in models.indices) {
            val mi = models[m].featureImportances(featCount)
            val mSum = max(1e-9, mi.sum())
            for (j in 0 until featCount) aggImp[j] += ensembleWeights[m] * (mi[j] / mSum)
        }
        val rankedFeatures = TechnicalAnalysisEngine.FEATURE_NAMES.mapIndexed { idx, name ->
            FeatureImportance(name, aggImp[idx])
        }.sortedByDescending { it.weight }.take(10)

        // Retrain on full labeled history ONLY for forward live inference (never mixed into test metrics!)
        val fullRawX = Array(totalUsable) { usableX[it] }
        val fullY = IntArray(totalUsable) { usableY[it] }
        val fullScaler = FeatureScaler.fit(fullRawX)
        val fullScaledX = fullScaler.transformAll(fullRawX)
        val liveModels: List<QuantClassifier> = listOf(
            RandomForestClassifier(),
            GradientBoostedClassifier(),
            LogisticRegressionClassifier(),
            SequenceMlpClassifier()
        )
        liveModels.forEach { it.fit(fullScaledX, fullY) }

        val latestRaw = featuresAll.last()
        val latestScaled = fullScaler.transform(latestRaw)
        val modelOutputs = liveModels.map { model ->
            val p = MlMath.applyTemperature(model.predictProba(latestScaled), bestTemp)
            val predIdx = MlMath.argmax(p)
            val expRet = expectedReturn(p, classMeanRet)
            ModelOutput(
                modelId = model.modelId,
                modelName = model.modelName,
                modelVersion = model.modelVersion,
                probabilities = p,
                predictedClass = PredictionClass.entries[predIdx],
                confidence = p[predIdx],
                expectedReturnPct = expRet
            )
        }

        val finalProbs = MlMath.applyTemperature(
            blendProbs(modelOutputs.map { it.probabilities }, ensembleWeights),
            bestTemp
        )
        val finalIdx = MlMath.argmax(finalProbs)
        val finalClass = PredictionClass.entries[finalIdx]
        val finalExpRet = expectedReturn(finalProbs, classMeanRet)
        val agreement = computeAgreement(modelOutputs, finalClass)

        val latestCandle = candles.last()
        val latestPrediction = EnsemblePrediction(
            symbol = symbol,
            interval = interval,
            horizon = horizon,
            timestampUtc = latestCandle.timestampUtc,
            referencePrice = latestCandle.close,
            probabilities = finalProbs.toList(),
            predictedClass = finalClass,
            calibratedConfidence = finalProbs[finalIdx],
            expectedReturnPct = finalExpRet,
            modelAgreement = agreement,
            modelOutputs = modelOutputs,
            featureImportances = rankedFeatures,
            modelVersion = MODEL_VERSION,
            isStale = false,
            isSynthetic = latestCandle.isSynthetic,
            regime = regimesAll.last()
        )

        val evaluation = EvaluationSummary(
            symbol = symbol,
            trainedAtUtc = System.currentTimeMillis(),
            modelVersion = MODEL_VERSION,
            trainSamples = trainRange.count(),
            validationSamples = valRange.count(),
            testSamples = testRange.count(),
            purgeGapBars = hBars,
            models = metricsList,
            calibrationBuckets = calBuckets,
            walkForwardFolds = walkFolds,
            featureImportances = rankedFeatures
        )

        // Store aligned historical probability matrix for causal backtesting (walk-forward out-of-sample)
        val histProbs = Array(candles.size) { DoubleArray(MlMath.NUM_CLASSES) { 0.2 } }
        for (i in testEnsembleProbs.indices) {
            val candleIdx = warmup + testRange.first + i
            if (candleIdx in histProbs.indices) {
                histProbs[candleIdx] = testEnsembleProbs[i]
            }
        }

        return TrainedBundle(symbol, interval, horizon, latestPrediction, evaluation, histProbs)
    }

    private fun runWalkForwardCv(
        usableX: List<DoubleArray>,
        usableY: List<Int>,
        purgeGap: Int
    ): List<WalkForwardFold> {
        val n = usableX.size
        if (n < 90) return emptyList()
        val folds = mutableListOf<WalkForwardFold>()
        val foldCount = 3
        val minTrain = (n * 0.45).toInt()
        val step = max(12, (n - minTrain - purgeGap * foldCount) / foldCount)

        for (f in 0 until foldCount) {
            val trainEnd = minTrain + f * step
            val testStart = trainEnd + purgeGap
            val testEnd = min(n, testStart + step)
            if (testEnd - testStart < 8 || trainEnd >= n) continue

            val rawTrain = Array(trainEnd) { usableX[it] }
            val tY = IntArray(trainEnd) { usableY[it] }
            val rawTest = Array(testEnd - testStart) { usableX[testStart + it] }
            val vY = IntArray(testEnd - testStart) { usableY[testStart + it] }

            val scaler = FeatureScaler.fit(rawTrain)
            val rf = RandomForestClassifier(numTrees = 10, maxDepth = 4, seed = 300L + f)
            val lr = LogisticRegressionClassifier(epochs = 50)
            val sTr = scaler.transformAll(rawTrain)
            val sTe = scaler.transformAll(rawTest)
            rf.fit(sTr, tY)
            lr.fit(sTr, tY)

            val probs = Array(sTe.size) { i ->
                blendProbs(listOf(rf.predictProba(sTe[i]), lr.predictProba(sTe[i])), doubleArrayOf(0.55, 0.45))
            }
            val metrics = evaluatePredictions("wf_$f", "Fold ${f + 1}", vY, probs)
            folds.add(
                WalkForwardFold(
                    foldIndex = f + 1,
                    trainSize = trainEnd,
                    testSize = testEnd - testStart,
                    accuracy = metrics.accuracy,
                    macroF1 = metrics.f1Macro,
                    brierScore = metrics.brierScore
                )
            )
        }
        return folds
    }

    private fun computeInverseLossWeights(losses: DoubleArray): DoubleArray {
        val raw = DoubleArray(losses.size) { 1.0 / max(0.35, losses[it]) }
        val sum = raw.sum()
        return DoubleArray(losses.size) { raw[it] / sum }
    }

    private fun blendProbs(list: List<DoubleArray>, weights: DoubleArray): DoubleArray {
        val out = DoubleArray(MlMath.NUM_CLASSES)
        for (m in list.indices) {
            val w = weights[m]
            val p = list[m]
            for (c in 0 until MlMath.NUM_CLASSES) out[c] += w * p[c]
        }
        return MlMath.normalize(out)
    }

    private fun computeLogLoss(probs: Array<DoubleArray>, actual: IntArray): Double {
        if (actual.isEmpty()) return 1.6
        var loss = 0.0
        for (i in actual.indices) {
            loss -= ln(probs[i][actual[i]].coerceIn(1e-6, 1.0))
        }
        return loss / actual.size
    }

    private fun fitTemperature(probs: Array<DoubleArray>, actual: IntArray): Double {
        if (actual.size < 6) return 1.0
        var bestTemp = 1.0
        var bestLoss = Double.MAX_VALUE
        val candidates = doubleArrayOf(0.65, 0.85, 1.0, 1.25, 1.5, 1.85, 2.2)
        for (t in candidates) {
            var loss = 0.0
            for (i in actual.indices) {
                val cal = MlMath.applyTemperature(probs[i], t)
                loss -= ln(cal[actual[i]].coerceIn(1e-6, 1.0))
            }
            loss /= actual.size
            if (loss < bestLoss) {
                bestLoss = loss
                bestTemp = t
            }
        }
        return bestTemp
    }

    private fun expectedReturn(probs: DoubleArray, classMeanRet: DoubleArray): Double {
        var expR = 0.0
        for (c in probs.indices) expR += probs[c] * classMeanRet[c]
        return expR
    }

    private fun computeAgreement(outputs: List<ModelOutput>, ensembleClass: PredictionClass): Double {
        if (outputs.isEmpty()) return 0.0
        val sameSide = outputs.count {
            it.predictedClass == ensembleClass ||
                (it.predictedClass.isBullish && ensembleClass.isBullish) ||
                (it.predictedClass.isBearish && ensembleClass.isBearish)
        }
        return sameSide.toDouble() / outputs.size
    }

    private fun evaluatePredictions(
        modelId: String,
        modelName: String,
        actual: IntArray,
        probs: Array<DoubleArray>
    ): ModelMetrics {
        val k = MlMath.NUM_CLASSES
        val cm = Array(k) { IntArray(k) }
        var correct = 0
        var brier = 0.0
        var logLoss = 0.0

        for (i in actual.indices) {
            val a = actual[i]
            val p = probs[i]
            val pred = MlMath.argmax(p)
            cm[a][pred]++
            if (pred == a) correct++
            for (c in 0 until k) {
                val target = if (c == a) 1.0 else 0.0
                val diff = p[c] - target
                brier += diff * diff
            }
            logLoss -= ln(p[a].coerceIn(1e-6, 1.0))
        }

        val n = max(1, actual.size)
        val accuracy = correct.toDouble() / n
        brier /= n
        logLoss /= n

        var precSum = 0.0
        var recSum = 0.0
        var f1Sum = 0.0
        var activeClasses = 0
        for (c in 0 until k) {
            val tp = cm[c][c].toDouble()
            var fp = 0.0
            var fn = 0.0
            for (r in 0 until k) {
                if (r != c) {
                    fp += cm[r][c]
                    fn += cm[c][r]
                }
            }
            if (tp + fn > 0 || tp + fp > 0) {
                val prec = if (tp + fp > 0) tp / (tp + fp) else 0.0
                val rec = if (tp + fn > 0) tp / (tp + fn) else 0.0
                val f1 = if (prec + rec > 0) 2.0 * prec * rec / (prec + rec) else 0.0
                precSum += prec
                recSum += rec
                f1Sum += f1
                activeClasses++
            }
        }
        val denom = max(1, activeClasses)
        return ModelMetrics(
            modelId = modelId,
            modelName = modelName,
            accuracy = accuracy,
            precisionMacro = precSum / denom,
            recallMacro = recSum / denom,
            f1Macro = f1Sum / denom,
            brierScore = brier,
            logLoss = logLoss,
            sampleCount = actual.size,
            confusionMatrix = cm.map { it.toList() }
        )
    }

    private fun computeCalibrationBuckets(
        probs: Array<DoubleArray>,
        actual: IntArray
    ): List<CalibrationBucket> {
        val bins = listOf(0.0 to 0.30, 0.30 to 0.45, 0.45 to 0.60, 0.60 to 1.01)
        val labels = listOf("0–30%", "30–45%", "45–60%", "60%+")
        return bins.mapIndexed { idx, (lo, hi) ->
            var sumP = 0.0
            var hits = 0
            var count = 0
            for (i in actual.indices) {
                val predClass = MlMath.argmax(probs[i])
                val pMax = probs[i][predClass]
                if (pMax >= lo && pMax < hi) {
                    sumP += pMax
                    if (predClass == actual[i]) hits++
                    count++
                }
            }
            CalibrationBucket(
                label = labels[idx],
                avgPredictedProb = if (count > 0) sumP / count else (lo + min(hi, 1.0)) / 2.0,
                observedAccuracy = if (count > 0) hits.toDouble() / count else 0.0,
                count = count
            )
        }
    }
}
