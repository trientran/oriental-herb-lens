package com.uri.lee.dl.core.training

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CalibrationTest {

    // Fewer photos than dimensions, and classes that overlap: what a user's own model looks like
    private val data = clusters(classes = 6, perClass = 40, dimensions = 150, spread = 5f, seed = 7)
    private val train = data.filterIndexed { i, _ -> i % 40 < 20 }
    private val test = data.filterIndexed { i, _ -> i % 40 >= 20 }

    @Test
    fun percentagesMatchHowOftenItIsRightAndTheAnswersStayTheSame() {
        val slda = SldaClassifier(150).apply { learn(train) }
        val temperature = Calibration.temperature(slda, train, train.indices.toList())
        val raw = slda.head()
        val soft = raw.softened(temperature)
        val before = Evaluation.of(raw, test, 6)
        val after = Evaluation.of(soft, test, 6)

        assertTrue(temperature > 2f, "temperature $temperature")
        assertEquals(before.confusion.map { it.toList() }, after.confusion.map { it.toList() })
        assertTrue(before.accuracy < 0.95f, "too easy to show anything: ${before.accuracy}")
        assertTrue(after.calibrationError < before.calibrationError / 2, "calibration error ${before.calibrationError} to ${after.calibrationError}")
    }

    @Test
    fun leavingPhotosOutIsTheSameAsNeverHavingSeenThem() {
        val (left, kept) = train.withIndex().partition { it.index % 5 == 0 }.let { (a, b) -> a.map { it.value } to b.map { it.value } }
        val without = SldaClassifier(150).apply { learn(train) }.without(left).head()
        val fresh = SldaClassifier(150).apply { learn(kept) }.head()

        for (e in test) {
            val a = without.probabilities(e.embedding)
            val b = fresh.probabilities(e.embedding)
            for (c in a.indices) assertTrue(abs(a[c] - b[c]) < 1e-2f, "class $c: ${a[c]} vs ${b[c]}")
        }
    }

    @Test
    fun findsTheTemperatureThatFits() {
        // Three times out of four right, with scores that claim far more: ln 3 apart would be honest
        val logits = List(400) { floatArrayOf(20f, 0f) }
        val labels = List(400) { if (it % 4 == 0) 1 else 0 }
        assertEquals(20f / 1.0986f, Calibration.fit(logits, labels), 0.05f)
    }

    @Test
    fun neverMakesAModelSurerThanItWas() {
        assertEquals(1f, Calibration.fit(List(10) { floatArrayOf(0.1f, 0f) }, List(10) { 0 }))
    }

    @Test
    fun worksWithTooFewPhotosToLeaveAnyOut() {
        val two = listOf(train.first { it.label == 0 }, train.first { it.label == 1 })
        val slda = SldaClassifier(150).apply { learn(two) }
        assertEquals(1f, Calibration.temperature(slda, two, listOf(0, 1)))
    }
}
