package com.uri.lee.dl.core.training

import kotlinx.coroutines.test.runTest
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FamiliarityTest {

    private fun at(degrees: Double, length: Float = 1f): FloatArray {
        val radians = degrees * kotlin.math.PI / 180
        return floatArrayOf(cos(radians).toFloat() * length, sin(radians).toFloat() * length)
    }

    @Test
    fun tellsPhotosUnlikeTheTrainingPhotos() = runTest {
        val all = clusters(classes = 3, perClass = 20, dimensions = 32, spread = 0.4f)
        val seen = all.filterIndexed { i, _ -> i % 20 < 15 }.map { it.embedding }
        val new = all.filterIndexed { i, _ -> i % 20 >= 15 }.map { it.embedding }
        val familiarity = assertNotNull(Familiarity.of(seen))

        assertTrue(new.count(familiarity::isUnfamiliar) <= 2)
        val other = clusters(classes = 4, perClass = 5, dimensions = 32, spread = 0.4f, seed = 99)
        assertTrue(other.all { familiarity.isUnfamiliar(it.embedding) })
    }

    @Test
    fun theCutoffIsTheFirstPercentileOfTheTrainingPhotosAgainstEachOther() = runTest {
        // One degree apart: the two at the ends are 1, 2 and 3 degrees from their nearest three
        val familiarity = assertNotNull(Familiarity.of(List(21) { at(it.toDouble()) }))
        val end = (1..3).map { cos(it * kotlin.math.PI / 180) }.average()

        // Two equal lowest scores, so the first percentile is that score
        assertEquals(end.toFloat(), familiarity.cutoff, 1e-6f)
        assertFalse(familiarity.isUnfamiliar(at(10.5)))
        assertTrue(familiarity.isUnfamiliar(at(25.0)))
    }

    @Test
    fun theLengthOfAnEmbeddingDoesNotMatter() = runTest {
        val familiarity = assertNotNull(Familiarity.of(List(21) { at(it.toDouble(), length = 1f + it) }))

        assertFalse(familiarity.isUnfamiliar(at(10.5, length = 50f)))
        assertTrue(familiarity.isUnfamiliar(at(90.0, length = 50f)))
    }

    @Test
    fun tooFewPhotosSayNothing() = runTest {
        assertNull(Familiarity.of(List(Familiarity.MIN_PHOTOS - 1) { at(it.toDouble()) }))
        assertNotNull(Familiarity.of(List(Familiarity.MIN_PHOTOS) { at(it.toDouble()) }))
    }

    @Test
    fun manyPhotosAreAllComparedWith() = runTest {
        val familiarity = assertNotNull(Familiarity.of(List(1_000) { at(it * 0.09) }))

        for (degrees in listOf(0.0, 30.03, 60.05, 89.9)) assertFalse(familiarity.isUnfamiliar(at(degrees)), "$degrees")
        assertTrue(familiarity.isUnfamiliar(at(120.0)))
    }
}
