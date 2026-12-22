package com.uri.lee.dl.core.training

import kotlinx.coroutines.yield

/**
 * Tells whether a photo is unlike the ones a model learned from, which the model's own
 * probabilities can't: it names one of its classes whatever it's shown, often at 100 %.
 *
 * A photo's score is its mean cosine similarity to its [NEIGHBOURS] most similar training photos.
 * The cutoff is the model's own: the score that 99 % of its training photos reach against the
 * others. In our tests with DINOv2 embeddings (two datasets, 2 to 10 classes of 10 or 20 photos)
 * it caught 98–100 % of everyday and generated pictures and flagged 1–8 % of good new photos, but
 * let many look-alikes through; with the small MobileNet it was too unreliable to use.
 */
class Familiarity private constructor(private val photos: List<FloatArray>, val cutoff: Float) {

    fun isUnfamiliar(embedding: FloatArray): Boolean = score(photos, normalized(embedding), skip = -1) < cutoff

    companion object {
        /** Fewer training photos than this say too little about how much photos vary. */
        const val MIN_PHOTOS = 20
        private const val NEIGHBOURS = 3
        private const val QUANTILE = 0.01f

        /** Photos the cutoff is worked out from, at most: spread evenly, so big models don't take long. */
        private const val MAX_SCORED = 300

        /** From the training photos' [embeddings] (whole photos, not crops of them), or null if there are too few. */
        suspend fun of(embeddings: List<FloatArray>): Familiarity? {
            if (embeddings.size < MIN_PHOTOS) return null
            val photos = embeddings.map(::normalized)
            val scored = minOf(photos.size, MAX_SCORED)
            val scores = FloatArray(scored) {
                // Lets the web page draw: it has one thread
                yield()
                val i = (it.toLong() * photos.size / scored).toInt()
                score(photos, photos[i], skip = i)
            }
            return Familiarity(photos, quantile(scores.apply { sort() }, QUANTILE))
        }

        private fun score(photos: List<FloatArray>, x: FloatArray, skip: Int): Float {
            // The highest similarities so far, highest first
            val best = FloatArray(NEIGHBOURS) { -1f }
            for (p in photos.indices) {
                if (p == skip) continue
                val y = photos[p]
                var similarity = 0f
                for (d in x.indices) similarity += x[d] * y[d]
                var at = NEIGHBOURS
                while (at > 0 && similarity > best[at - 1]) at--
                if (at == NEIGHBOURS) continue
                for (i in NEIGHBOURS - 1 downTo at + 1) best[i] = best[i - 1]
                best[at] = similarity
            }
            return best.average().toFloat()
        }

        /** Between the two nearest of the [sorted] values, as NumPy does. */
        private fun quantile(sorted: FloatArray, share: Float): Float {
            val position = share * (sorted.size - 1)
            val below = position.toInt()
            val above = minOf(below + 1, sorted.size - 1)
            return sorted[below] + (sorted[above] - sorted[below]) * (position - below)
        }
    }
}
