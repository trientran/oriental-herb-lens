package com.uri.lee.dl.domain.training

import com.uri.lee.dl.domain.media.LocalImage

/**
 * A ready-made dataset to train a first model from, without collecting photos: a small pack of
 * photos (a zip, see `tools/make_sample_pack.py`) on the app's R2 storage, checked by its SHA-256.
 * [photos] train the model; [testPhotos] are held out, for trying it.
 */
data class SampleDataset(
    /** Names the pack: lowercase letters, digits and dashes; also picks its translated name. */
    val id: String,
    /** Shown when the app has no translation for [id]. */
    val name: String,
    /** What the photos are of: plants, birds… (translated where the app knows it). */
    val field: String,
    val classes: Int,
    val photos: Int,
    val testPhotos: Int,
    val sizeBytes: Long,
    val licence: String,
    /** Whom the photos are by, in one line; not translated. */
    val credit: String,
    val creditUrl: String? = null,
    val url: String,
    val sha256: String,
    /** A picture of some of its photos, shown before it's downloaded (the built-in packs have theirs in the app). */
    val previewUrl: String? = null,
)

/** A larger dataset elsewhere (Kaggle, Hugging Face) the user downloads themselves and imports as a zip or folder. */
data class DatasetLink(
    val name: String,
    val field: String,
    val url: String,
    val licence: String? = null,
    val classes: Int? = null,
    val photos: Int? = null,
) {
    /** The site, from the link: "Kaggle", "Hugging Face", or its host. */
    val site: String
        get() {
            val host = url.substringAfter("://").substringBefore('/').removePrefix("www.")
            return when {
                host == "kaggle.com" -> "Kaggle"
                host == "huggingface.co" -> "Hugging Face"
                host == "zenodo.org" || url.contains("10.5281/zenodo") -> "Zenodo"
                host == "github.com" -> "GitHub"
                host == "data.mendeley.com" -> "Mendeley Data"
                else -> host
            }
        }
}

data class SampleCatalog(val samples: List<SampleDataset> = emptyList(), val links: List<DatasetLink> = emptyList())

/** The sample datasets on offer, and other datasets to explore. */
interface SampleDatasetRepository {
    suspend fun catalog(): SampleCatalog

    /**
     * The pack's bytes, checked against its SHA-256 (an error if they don't match);
     * [onProgress] reports the bytes received and the size, when known.
     */
    suspend fun download(sample: SampleDataset, onProgress: (received: Long, total: Long?) -> Unit = { _, _ -> }): ByteArray
}

/** A photo saved in the app's files, as one the photo reader and image loader open (to train on, and show). */
fun interface PhotoFiles {
    suspend fun photo(files: AppFiles, name: String): LocalImage
}
