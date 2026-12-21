package com.example.quant

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.tanh
import kotlin.random.Random

/**
 * Common interface for real on-device quantitative multi-class classifiers.
 * All classifiers output calibrated-ready probability vectors over the 5 direction classes.
 */
interface QuantClassifier {
    val modelId: String
    val modelName: String
    val modelVersion: String
    fun fit(x: Array<DoubleArray>, y: IntArray)
    fun predictProba(features: DoubleArray): DoubleArray
    fun featureImportances(featureCount: Int): DoubleArray
}

internal object MlMath {
    const val NUM_CLASSES = 5

    fun softmax(logits: DoubleArray): DoubleArray {
        var maxVal = -Double.MAX_VALUE
        for (v in logits) if (v > maxVal) maxVal = v
        val out = DoubleArray(logits.size)
        var sum = 0.0
        for (i in logits.indices) {
            val e = exp((logits[i] - maxVal).coerceIn(-30.0, 30.0))
            out[i] = e
            sum += e
        }
        val denom = max(1e-12, sum)
        for (i in out.indices) out[i] /= denom
        return out
    }

    fun normalize(probs: DoubleArray): DoubleArray {
        var sum = 0.0
        val out = DoubleArray(probs.size)
        for (i in probs.indices) {
            val v = probs[i].coerceAtLeast(1e-6)
            out[i] = v
            sum += v
        }
        for (i in out.indices) out[i] /= sum
        return out
    }

    fun applyTemperature(probs: DoubleArray, temperature: Double): DoubleArray {
        val t = temperature.coerceIn(0.4, 3.5)
        val logits = DoubleArray(probs.size) { kotlin.math.ln(probs[it].coerceAtLeast(1e-7)) / t }
        return softmax(logits)
    }

    fun argmax(arr: DoubleArray): Int {
        var best = 0
        var bestVal = arr[0]
        for (i in 1 until arr.size) {
            if (arr[i] > bestVal) {
                bestVal = arr[i]
                best = i
            }
        }
        return best
    }
}

/**
 * MODEL C: Multinomial Logistic Regression baseline with L2 regularization.
 */
class LogisticRegressionClassifier(
    private val learningRate: Double = 0.08,
    private val epochs: Int = 90,
    private val l2Penalty: Double = 0.04
) : QuantClassifier {
    override val modelId = "logreg_v1"
    override val modelName = "Logistic Regression"
    override val modelVersion = "1.0.0"

    private var weights: Array<DoubleArray> = emptyArray()
    private var bias = DoubleArray(MlMath.NUM_CLASSES)

    override fun fit(x: Array<DoubleArray>, y: IntArray) {
        if (x.isEmpty()) return
        val n = x.size
        val d = x[0].size
        weights = Array(MlMath.NUM_CLASSES) { DoubleArray(d) }
        bias = DoubleArray(MlMath.NUM_CLASSES)

        val gradW = Array(MlMath.NUM_CLASSES) { DoubleArray(d) }
        val gradB = DoubleArray(MlMath.NUM_CLASSES)

        for (epoch in 0 until epochs) {
            for (c in 0 until MlMath.NUM_CLASSES) {
                gradW[c].fill(0.0)
                gradB[c] = 0.0
            }
            for (i in 0 until n) {
                val p = predictProba(x[i])
                val target = y[i]
                for (c in 0 until MlMath.NUM_CLASSES) {
                    val err = p[c] - if (c == target) 1.0 else 0.0
                    gradB[c] += err
                    for (j in 0 until d) {
                        gradW[c][j] += err * x[i][j]
                    }
                }
            }
            val invN = 1.0 / n
            val lr = learningRate * (1.0 / (1.0 + epoch * 0.01))
            for (c in 0 until MlMath.NUM_CLASSES) {
                bias[c] -= lr * (gradB[c] * invN)
                for (j in 0 until d) {
                    val g = gradW[c][j] * invN + l2Penalty * weights[c][j]
                    weights[c][j] -= lr * g
                }
            }
        }
    }

    override fun predictProba(features: DoubleArray): DoubleArray {
        if (weights.isEmpty()) return DoubleArray(MlMath.NUM_CLASSES) { 1.0 / MlMath.NUM_CLASSES }
        val logits = DoubleArray(MlMath.NUM_CLASSES)
        for (c in 0 until MlMath.NUM_CLASSES) {
            var z = bias[c]
            val wc = weights[c]
            for (j in features.indices) {
                if (j < wc.size) z += wc[j] * features[j]
            }
            logits[c] = z
        }
        return MlMath.softmax(logits)
    }

    override fun featureImportances(featureCount: Int): DoubleArray {
        val imp = DoubleArray(featureCount)
        if (weights.isEmpty()) return imp
        for (j in 0 until featureCount) {
            var sum = 0.0
            for (c in 0 until MlMath.NUM_CLASSES) {
                if (j < weights[c].size) sum += kotlin.math.abs(weights[c][j])
            }
            imp[j] = sum / MlMath.NUM_CLASSES
        }
        return imp
    }
}

private class DecisionTreeNode(
    val featureIndex: Int = -1,
    val threshold: Double = 0.0,
    val left: DecisionTreeNode? = null,
    val right: DecisionTreeNode? = null,
    val classProbs: DoubleArray? = null
) {
    fun predict(x: DoubleArray): DoubleArray {
        val probs = classProbs
        if (probs != null) return probs
        return if (x[featureIndex] <= threshold) left!!.predict(x) else right!!.predict(x)
    }
}

/**
 * MODEL A: Random Forest Classifier (bagged Gini decision trees with feature subsampling).
 */
class RandomForestClassifier(
    private val numTrees: Int = 18,
    private val maxDepth: Int = 5,
    private val minSamplesLeaf: Int = 6,
    private val seed: Long = 101L
) : QuantClassifier {
    override val modelId = "rf_v1"
    override val modelName = "Random Forest"
    override val modelVersion = "1.0.0"

    private val trees = mutableListOf<DecisionTreeNode>()
    private var importances = DoubleArray(0)

    override fun fit(x: Array<DoubleArray>, y: IntArray) {
        trees.clear()
        if (x.isEmpty()) return
        val n = x.size
        val d = x[0].size
        importances = DoubleArray(d)
        val rng = Random(seed)
        val featSub = max(3, sqrt(d.toDouble()).toInt())

        for (t in 0 until numTrees) {
            val bootIdx = IntArray(n) { rng.nextInt(n) }
            val root = buildTree(x, y, bootIdx, depth = 0, featSub = featSub, rng = rng, numFeatures = d)
            trees.add(root)
        }
        val sum = importances.sum()
        if (sum > 1e-9) {
            for (j in importances.indices) importances[j] /= sum
        }
    }

    override fun predictProba(features: DoubleArray): DoubleArray {
        if (trees.isEmpty()) return DoubleArray(MlMath.NUM_CLASSES) { 1.0 / MlMath.NUM_CLASSES }
        val avg = DoubleArray(MlMath.NUM_CLASSES)
        for (tree in trees) {
            val p = tree.predict(features)
            for (c in 0 until MlMath.NUM_CLASSES) avg[c] += p[c]
        }
        for (c in 0 until MlMath.NUM_CLASSES) avg[c] /= trees.size
        return MlMath.normalize(avg)
    }

    override fun featureImportances(featureCount: Int): DoubleArray =
        if (importances.size == featureCount) importances.copyOf() else DoubleArray(featureCount)

    private fun buildTree(
        x: Array<DoubleArray>,
        y: IntArray,
        indices: IntArray,
        depth: Int,
        featSub: Int,
        rng: Random,
        numFeatures: Int
    ): DecisionTreeNode {
        if (depth >= maxDepth || indices.size <= minSamplesLeaf * 2 || isPure(y, indices)) {
            return DecisionTreeNode(classProbs = leafDistribution(y, indices))
        }

        val baseGini = gini(y, indices)
        var bestGain = 1e-6
        var bestFeat = -1
        var bestThresh = 0.0
        var bestLeft: IntArray? = null
        var bestRight: IntArray? = null

        val candidateFeatures = (0 until numFeatures).shuffled(rng).take(featSub)
        val thresholds = DoubleArray(4)

        for (feat in candidateFeatures) {
            var lo = Double.MAX_VALUE
            var hi = -Double.MAX_VALUE
            for (idx in indices) {
                val v = x[idx][feat]
                if (v < lo) lo = v
                if (v > hi) hi = v
            }
            if (hi - lo < 1e-7) continue
            for (q in 0 until 4) {
                thresholds[q] = lo + (hi - lo) * ((q + 1) / 5.0)
            }
            for (thresh in thresholds) {
                val leftList = ArrayList<Int>(indices.size)
                val rightList = ArrayList<Int>(indices.size)
                for (idx in indices) {
                    if (x[idx][feat] <= thresh) leftList.add(idx) else rightList.add(idx)
                }
                if (leftList.size < minSamplesLeaf || rightList.size < minSamplesLeaf) continue
                val lArr = leftList.toIntArray()
                val rArr = rightList.toIntArray()
                val wLeft = lArr.size.toDouble() / indices.size
                val wRight = rArr.size.toDouble() / indices.size
                val gain = baseGini - (wLeft * gini(y, lArr) + wRight * gini(y, rArr))
                if (gain > bestGain) {
                    bestGain = gain
                    bestFeat = feat
                    bestThresh = thresh
                    bestLeft = lArr
                    bestRight = rArr
                }
            }
        }

        if (bestFeat == -1 || bestLeft == null || bestRight == null) {
            return DecisionTreeNode(classProbs = leafDistribution(y, indices))
        }

        importances[bestFeat] += bestGain * indices.size
        return DecisionTreeNode(
            featureIndex = bestFeat,
            threshold = bestThresh,
            left = buildTree(x, y, bestLeft, depth + 1, featSub, rng, numFeatures),
            right = buildTree(x, y, bestRight, depth + 1, featSub, rng, numFeatures)
        )
    }

    private fun isPure(y: IntArray, indices: IntArray): Boolean {
        val first = y[indices[0]]
        for (i in 1 until indices.size) if (y[indices[i]] != first) return false
        return true
    }

    private fun gini(y: IntArray, indices: IntArray): Double {
        val counts = IntArray(MlMath.NUM_CLASSES)
        for (idx in indices) counts[y[idx]]++
        var sumSq = 0.0
        val n = indices.size.toDouble()
        for (c in counts) {
            val p = c / n
            sumSq += p * p
        }
        return 1.0 - sumSq
    }

    private fun leafDistribution(y: IntArray, indices: IntArray): DoubleArray {
        val counts = DoubleArray(MlMath.NUM_CLASSES) { 0.5 } // Laplace smoothing
        for (idx in indices) counts[y[idx]] += 1.0
        return MlMath.normalize(counts)
    }
}

private class RegressionStump(
    val featureIndex: Int,
    val threshold: Double,
    val leftWeight: Double,
    val rightWeight: Double
) {
    fun predict(x: DoubleArray): Double = if (x[featureIndex] <= threshold) leftWeight else rightWeight
}

/**
 * MODEL B: Multi-class Gradient Boosted Trees (XGBoost-style regularized boosting on log-loss).
 */
class GradientBoostedClassifier(
    private val numRounds: Int = 22,
    private val learningRate: Double = 0.14,
    private val l2Lambda: Double = 2.0
) : QuantClassifier {
    override val modelId = "xgb_lite_v1"
    override val modelName = "XGBoost (GBDT)"
    override val modelVersion = "1.0.0"

    private val classStumps = Array(MlMath.NUM_CLASSES) { mutableListOf<RegressionStump>() }
    private var baseLogits = DoubleArray(MlMath.NUM_CLASSES)
    private var importances = DoubleArray(0)

    override fun fit(x: Array<DoubleArray>, y: IntArray) {
        for (c in 0 until MlMath.NUM_CLASSES) classStumps[c].clear()
        if (x.isEmpty()) return
        val n = x.size
        val d = x[0].size
        importances = DoubleArray(d)

        // Prior logits
        val counts = DoubleArray(MlMath.NUM_CLASSES) { 1.0 }
        for (label in y) counts[label] += 1.0
        val priors = MlMath.normalize(counts)
        baseLogits = DoubleArray(MlMath.NUM_CLASSES) { kotlin.math.ln(priors[it]) }

        val rawScores = Array(n) { baseLogits.copyOf() }

        for (round in 0 until numRounds) {
            val probs = Array(n) { MlMath.softmax(rawScores[it]) }
            for (c in 0 until MlMath.NUM_CLASSES) {
                val grads = DoubleArray(n)
                val hess = DoubleArray(n)
                for (i in 0 until n) {
                    val p = probs[i][c]
                    grads[i] = p - if (y[i] == c) 1.0 else 0.0
                    hess[i] = max(0.02, p * (1.0 - p))
                }
                val stump = fitBestStump(x, grads, hess, d)
                classStumps[c].add(stump)
                for (i in 0 until n) {
                    rawScores[i][c] += learningRate * stump.predict(x[i])
                }
            }
        }
        val sum = importances.sum()
        if (sum > 1e-9) {
            for (j in importances.indices) importances[j] /= sum
        }
    }

    override fun predictProba(features: DoubleArray): DoubleArray {
        val logits = baseLogits.copyOf()
        for (c in 0 until MlMath.NUM_CLASSES) {
            for (stump in classStumps[c]) {
                logits[c] += learningRate * stump.predict(features)
            }
        }
        return MlMath.softmax(logits)
    }

    override fun featureImportances(featureCount: Int): DoubleArray =
        if (importances.size == featureCount) importances.copyOf() else DoubleArray(featureCount)

    private fun fitBestStump(
        x: Array<DoubleArray>,
        grads: DoubleArray,
        hess: DoubleArray,
        d: Int
    ): RegressionStump {
        val n = x.size
        var totalG = 0.0
        var totalH = 0.0
        for (i in 0 until n) {
            totalG += grads[i]
            totalH += hess[i]
        }
        val baseScore = (totalG * totalG) / (totalH + l2Lambda)

        var bestGain = -Double.MAX_VALUE
        var bestFeat = 0
        var bestThresh = 0.0
        var bestWLeft = 0.0
        var bestWRight = 0.0

        for (feat in 0 until d) {
            var lo = Double.MAX_VALUE
            var hi = -Double.MAX_VALUE
            for (i in 0 until n) {
                val v = x[i][feat]
                if (v < lo) lo = v
                if (v > hi) hi = v
            }
            if (hi - lo < 1e-7) continue
            for (q in 1..5) {
                val thresh = lo + (hi - lo) * (q / 6.0)
                var gL = 0.0
                var hL = 0.0
                for (i in 0 until n) {
                    if (x[i][feat] <= thresh) {
                        gL += grads[i]
                        hL += hess[i]
                    }
                }
                val gR = totalG - gL
                val hR = totalH - hL
                if (hL < 0.08 || hR < 0.08) continue
                val score = (gL * gL) / (hL + l2Lambda) + (gR * gR) / (hR + l2Lambda) - baseScore
                if (score > bestGain) {
                    bestGain = score
                    bestFeat = feat
                    bestThresh = thresh
                    bestWLeft = -gL / (hL + l2Lambda)
                    bestWRight = -gR / (hR + l2Lambda)
                }
            }
        }
        if (bestGain > 0) importances[bestFeat] += bestGain
        return RegressionStump(
            featureIndex = bestFeat,
            threshold = bestThresh,
            leftWeight = bestWLeft.coerceIn(-2.5, 2.5),
            rightWeight = bestWRight.coerceIn(-2.5, 2.5)
        )
    }
}

/**
 * MODEL D: Lightweight Sequence-Aware MLP (on-device alternative to heavy PyTorch LSTM).
 * Consumes standardized technical + lagged return features through a tanh hidden layer.
 */
class SequenceMlpClassifier(
    private val hiddenSize: Int = 14,
    private val learningRate: Double = 0.04,
    private val epochs: Int = 65,
    private val seed: Long = 202L
) : QuantClassifier {
    override val modelId = "seq_mlp_v1"
    override val modelName = "Sequence MLP (Lite)"
    override val modelVersion = "1.0.0"

    private var w1: Array<DoubleArray> = emptyArray()
    private var b1 = DoubleArray(0)
    private var w2: Array<DoubleArray> = emptyArray()
    private var b2 = DoubleArray(MlMath.NUM_CLASSES)

    override fun fit(x: Array<DoubleArray>, y: IntArray) {
        if (x.isEmpty()) return
        val n = x.size
        val d = x[0].size
        val rng = Random(seed)
        val scale1 = sqrt(1.0 / d)
        val scale2 = sqrt(1.0 / hiddenSize)

        w1 = Array(hiddenSize) { DoubleArray(d) { (rng.nextDouble() * 2 - 1) * scale1 } }
        b1 = DoubleArray(hiddenSize)
        w2 = Array(MlMath.NUM_CLASSES) { DoubleArray(hiddenSize) { (rng.nextDouble() * 2 - 1) * scale2 } }
        b2 = DoubleArray(MlMath.NUM_CLASSES)

        val hidden = DoubleArray(hiddenSize)
        val logits = DoubleArray(MlMath.NUM_CLASSES)
        val dHidden = DoubleArray(hiddenSize)

        for (epoch in 0 until epochs) {
            val lr = learningRate / (1.0 + epoch * 0.015)
            for (i in 0 until n) {
                val xi = x[i]
                for (h in 0 until hiddenSize) {
                    var sum = b1[h]
                    for (j in 0 until d) sum += w1[h][j] * xi[j]
                    hidden[h] = tanh(sum.coerceIn(-6.0, 6.0))
                }
                for (c in 0 until MlMath.NUM_CLASSES) {
                    var sum = b2[c]
                    for (h in 0 until hiddenSize) sum += w2[c][h] * hidden[h]
                    logits[c] = sum
                }
                val probs = MlMath.softmax(logits)
                val target = y[i]
                dHidden.fill(0.0)
                for (c in 0 until MlMath.NUM_CLASSES) {
                    val dOut = probs[c] - if (c == target) 1.0 else 0.0
                    b2[c] -= lr * dOut
                    for (h in 0 until hiddenSize) {
                        dHidden[h] += dOut * w2[c][h]
                        w2[c][h] -= lr * (dOut * hidden[h] + 0.002 * w2[c][h])
                    }
                }
                for (h in 0 until hiddenSize) {
                    val dh = dHidden[h] * (1.0 - hidden[h] * hidden[h])
                    b1[h] -= lr * dh
                    for (j in 0 until d) {
                        w1[h][j] -= lr * (dh * xi[j] + 0.002 * w1[h][j])
                    }
                }
            }
        }
    }

    override fun predictProba(features: DoubleArray): DoubleArray {
        if (w1.isEmpty()) return DoubleArray(MlMath.NUM_CLASSES) { 1.0 / MlMath.NUM_CLASSES }
        val hidden = DoubleArray(hiddenSize)
        for (h in 0 until hiddenSize) {
            var sum = b1[h]
            val wh = w1[h]
            for (j in features.indices) if (j < wh.size) sum += wh[j] * features[j]
            hidden[h] = tanh(sum.coerceIn(-6.0, 6.0))
        }
        val logits = DoubleArray(MlMath.NUM_CLASSES)
        for (c in 0 until MlMath.NUM_CLASSES) {
            var sum = b2[c]
            for (h in 0 until hiddenSize) sum += w2[c][h] * hidden[h]
            logits[c] = sum
        }
        return MlMath.softmax(logits)
    }

    override fun featureImportances(featureCount: Int): DoubleArray {
        val imp = DoubleArray(featureCount)
        if (w1.isEmpty()) return imp
        for (j in 0 until featureCount) {
            var sum = 0.0
            for (h in 0 until hiddenSize) {
                if (j < w1[h].size) sum += kotlin.math.abs(w1[h][j])
            }
            imp[j] = sum / hiddenSize
        }
        return imp
    }
}
