package com.uri.lee.dl.core.training

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * Temperature scaling (Guo et al., 2017) for [SldaClassifier]. With fewer photos than embedding
 * dimensions its shared covariance is nearly singular, so its scores are far too large: right or
 * wrong, almost every answer comes out near 100 %. Dividing the scores by one number, the
 * temperature, makes the probabilities honest without changing which class is most likely.
 */
object Calibration {
    // Ten rather than five: each trial model has nearly as many photos as the real one, so its scores are as large
    private const val FOLDS = 10
    private const val MAX_TEMPERATURE = 1000.0
    private const val SEARCH_STEPS = 40

    /**
     * The temperature for [slda], which has learnt exactly [examples]: the one that best fits the
     * answers on photos left out, a fold at a time. [groups] says which photo each example is
     * from, so crops of a photo are left out together. Never below 1: it only softens. 1 as well
     * when there are too few photos to leave any out.
     */
    fun temperature(slda: SldaClassifier, examples: List<Example>, groups: List<Int>): Float {
        require(examples.size == groups.size) { "One group per example" }
        // Every class spread evenly over the folds
        val foldOf = HashMap<Pair<Int, Int>, Int>()
        val seen = HashMap<Int, Int>()
        for (i in examples.indices) foldOf.getOrPut(examples[i].label to groups[i]) {
            val n = seen[examples[i].label] ?: 0
            seen[examples[i].label] = n + 1
            n % FOLDS
        }
        val logits = mutableListOf<FloatArray>()
        val labels = mutableListOf<Int>()
        for (fold in 0 until FOLDS) {
            val (left, kept) = examples.indices.partition { foldOf.getValue(examples[it].label to groups[it]) == fold }
            val known = kept.mapTo(HashSet()) { examples[it].label }
            // A class with nothing left to learn from can't be recognised, whatever the temperature
            val tested = left.filter { examples[it].label in known }
            if (tested.isEmpty() || known.size < 2) continue
            val head = slda.without(left.map { examples[it] }).head()
            for (i in tested) {
                logits += head.logits(normalized(examples[i].embedding))
                labels += examples[i].label
            }
        }
        return if (logits.isEmpty()) 1f else fit(logits, labels)
    }

    /** The temperature from 1 to [MAX_TEMPERATURE] with the lowest log loss, by golden-section search on its logarithm. */
    internal fun fit(logits: List<FloatArray>, labels: List<Int>): Float {
        val ratio = (sqrt(5.0) - 1) / 2
        var low = 0.0
        var high = ln(MAX_TEMPERATURE)
        var a = high - ratio * (high - low)
        var b = low + ratio * (high - low)
        var lossA = logLoss(logits, labels, exp(a))
        var lossB = logLoss(logits, labels, exp(b))
        repeat(SEARCH_STEPS) {
            if (lossA <= lossB) {
                high = b
                b = a
                lossB = lossA
                a = high - ratio * (high - low)
                lossA = logLoss(logits, labels, exp(a))
            } else {
                low = a
                a = b
                lossA = lossB
                b = low + ratio * (high - low)
                lossB = logLoss(logits, labels, exp(b))
            }
        }
        val best = exp((low + high) / 2)
        return if (logLoss(logits, labels, 1.0) <= logLoss(logits, labels, best)) 1f else best.toFloat()
    }

    /** Mean negative log probability of the right class, computed from the logits so it can't overflow. */
    private fun logLoss(logits: List<FloatArray>, labels: List<Int>, temperature: Double): Double {
        var sum = 0.0
        for (i in logits.indices) {
            val row = logits[i]
            val max = row.max().toDouble()
            var total = 0.0
            for (v in row) total += exp((v - max) / temperature)
            sum += ln(total) - (row[labels[i]] - max) / temperature
        }
        return sum / logits.size
    }
}
