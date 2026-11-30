package com.uri.lee.dl.shared.training

import co.touchlab.kermit.Logger
import com.uri.lee.dl.domain.training.DatasetLink
import com.uri.lee.dl.domain.training.SampleCatalog
import com.uri.lee.dl.domain.training.SampleDataset
import com.uri.lee.dl.domain.training.SampleDatasetRepository
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.onDownload
import io.ktor.client.request.get
import io.ktor.client.statement.HttpResponse
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okio.ByteString.Companion.toByteString

/** Sample packs copied in by hand on a developer's device, to try new packs before they're uploaded. */
interface LocalSamples {
    /** A file of the local samples folder (`samples.json`, a pack), or null if it isn't there. */
    suspend fun read(name: String): ByteArray?
}

/**
 * The Train tab's sample datasets and links to more (docs/user-trained-models.md, "Sample datasets").
 * The list built in here is used unless the Remote Config key `sample_datasets` holds one: a JSON
 * object with `samples` (each as [BUILT_IN]'s, with the pack's `url` and `sha256`) and `links`;
 * either may be left out to keep the built-in one, and `"samples": []` hides the samples. On a
 * developer's build, a `samples.json` in [local] comes first, and a pack's `url` there may be just
 * a file name in the same folder.
 */
class DefaultSampleDatasets(
    private val config: suspend () -> String,
    private val http: HttpClient,
    private val local: LocalSamples? = null,
) : SampleDatasetRepository {

    override suspend fun catalog(): SampleCatalog {
        val developer = local?.let {
            runCatching { it.read(LOCAL_CATALOG)?.decodeToString() }
                .onFailure { e -> log.w(e) { "Local $LOCAL_CATALOG unreadable" } }
                .getOrNull()
                .also { found -> log.i { if (found != null) "Using the local $LOCAL_CATALOG" else "No local $LOCAL_CATALOG" } }
        }
        val value = developer ?: try {
            config()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.w(e) { "Remote Config unavailable; using the built-in samples" }
            ""
        }
        return parse(value)
    }

    override suspend fun download(sample: SampleDataset, onProgress: (received: Long, total: Long?) -> Unit): ByteArray {
        val bytes = if ("://" !in sample.url) {
            // A developer's pack next to their samples.json
            local?.read(sample.url) ?: error("No local pack ${sample.url}")
        } else {
            var reported = 0L
            val response: HttpResponse = http.get(sample.url) {
                onDownload { received, total ->
                    if (received - reported >= PROGRESS_STEP || received == total) {
                        reported = received
                        onProgress(received, total ?: sample.sizeBytes.takeIf { it > 0 })
                    }
                }
            }
            check(response.status.isSuccess()) { "HTTP ${response.status.value} for ${sample.url}" }
            response.body<ByteArray>()
        }
        val actual = bytes.toByteString().sha256().hex()
        check(actual.equals(sample.sha256, ignoreCase = true)) { "${sample.id}: SHA-256 $actual, expected ${sample.sha256}" }
        return bytes
    }

    @Serializable
    private class Value(val samples: List<Sample>? = null, val links: List<Link>? = null)

    @Serializable
    private class Sample(
        val id: String = "",
        val name: String = "",
        val field: String = "",
        val classes: Int = 0,
        val photos: Int = 0,
        val testPhotos: Int = 0,
        val size: Long = 0,
        val licence: String = "",
        val credit: String = "",
        val creditUrl: String? = null,
        val url: String = "",
        val sha256: String = "",
        val previewUrl: String? = null,
    )

    @Serializable
    private class Link(
        val name: String = "",
        val field: String = "",
        val url: String = "",
        val licence: String? = null,
        val classes: Int? = null,
        val photos: Int? = null,
    )

    companion object {
        const val KEY = "sample_datasets"
        const val LOCAL_CATALOG = "samples.json"
        private const val PROGRESS_STEP = 256 * 1024L
        private val log = Logger.withTag("Samples")
        private val json = Json { ignoreUnknownKeys = true }
        private const val R2 = "https://pub-394936ea0f444a64a542ff743b102f1f.r2.dev"

        /** The packs made with tools/make_sample_pack.py (tools/samples/), uploaded with tools/publish_content.py sample. */
        val BUILT_IN = listOf(
            SampleDataset(
                id = "invasive-plants",
                name = "Invasive plants",
                field = "plants",
                classes = 10,
                photos = 200,
                testPhotos = 40,
                sizeBytes = 33_803_511,
                licence = "CC BY 4.0",
                credit = "Photos: Tran, T. P., Ud Din, F., Brankovic, L., Sanin, C. & Hester, S. M. (2026). Invasive Plants of Vietnam and Australia: Smartphone Images. Zenodo.",
                creditUrl = "https://doi.org/10.5281/zenodo.23473624",
                url = "$R2/samples/invasive-plants-7155e15f.zip",
                sha256 = "7155e15fcd99c7ed8b679ab29709892967bb485eabbf70447563f2a77820d1e4",
            ),
            SampleDataset(
                id = "birds-australia",
                name = "Birds in Australia",
                field = "birds",
                classes = 10,
                photos = 200,
                testPhotos = 40,
                sizeBytes = 33_924_295,
                licence = "CC BY 4.0 and CC0",
                credit = "Photos: iNaturalist observers, through GBIF; each photographer is named in the pack's CREDITS.csv.",
                creditUrl = null,
                url = "$R2/samples/birds-australia-854916ab.zip",
                sha256 = "854916ab2a3eddce83f226c1f803d07611bd33d4a29a9fa905b6c29e8c0f33e2",
            ),
        )

        /** Larger datasets that may be redistributed, each with a licence to keep to. */
        val BUILT_IN_LINKS = listOf(
            DatasetLink(
                "US-listed Invasive Plants of Vietnam and Australia", "plants",
                "https://www.kaggle.com/datasets/trientran/invasive-plants-vn-au-2026", "CC BY 4.0", classes = 21, photos = 7_269,
            ),
            DatasetLink("Viet Medi Species 2026", "medicinal_plants", "https://www.kaggle.com/datasets/trientran/viet-medi-species-2026"),
            DatasetLink("Beans", "plant_diseases", "https://huggingface.co/datasets/AI-Lab-Makerere/beans", "MIT", classes = 3, photos = 1_295),
            DatasetLink("Oxford-IIIT Pet", "pets", "https://huggingface.co/datasets/timm/oxford-iiit-pet", "CC BY-SA 4.0", classes = 37, photos = 7_349),
            DatasetLink(
                "DeepWeeds: A Multiclass Weed Species Image Dataset", "plants",
                "https://github.com/AlexOlsen/DeepWeeds", "CC BY 4.0", classes = 9, photos = 17_509,
            ),
            DatasetLink("PlantDoc", "plant_diseases", "https://github.com/pratikkayal/PlantDoc-Dataset", "CC BY 4.0", photos = 2_598),
            DatasetLink(
                "Identification of Plant Leaf Diseases (PlantVillage, augmented)", "plant_diseases",
                "https://data.mendeley.com/datasets/tywbtsjrjv/1", "CC0 1.0", classes = 39, photos = 61_486,
            ),
            DatasetLink("Plant Seedlings Dataset", "plants", "https://vision.eng.au.dk/plant-seedlings-dataset/", "CC BY-SA", classes = 12),
            DatasetLink("Fruits-360", "fruits", "https://github.com/fruits-360/fruits-360-100x100", "CC BY-SA 4.0", classes = 278, photos = 200_201),
            DatasetLink("EuroSAT", "land_cover", "https://github.com/phelber/EuroSAT", "MIT", classes = 10, photos = 27_000),
        )

        /** The catalog in a `sample_datasets` value; built-in parts for what it leaves out, or all built in if it isn't valid. */
        fun parse(value: String): SampleCatalog {
            val builtIn = SampleCatalog(BUILT_IN, BUILT_IN_LINKS)
            if (value.isBlank()) return builtIn
            val parsed = try {
                json.decodeFromString<Value>(value)
            } catch (e: Exception) {
                log.w(e) { "$KEY is not valid; using the built-in samples" }
                return builtIn
            }
            val samples = parsed.samples?.mapNotNull { it.toSample() } ?: BUILT_IN
            val links = parsed.links?.mapNotNull { it.toLink() } ?: BUILT_IN_LINKS
            return SampleCatalog(samples, links)
        }

        private val ID = Regex("[a-z0-9][a-z0-9-]*")
        private val SHA256 = Regex("[0-9a-fA-F]{64}")

        private fun Sample.toSample(): SampleDataset? {
            // Without a usable link and checksum it can't be downloaded safely
            val webLink = url.startsWith("https://") || url.startsWith("http://")
            val localFile = url.isNotEmpty() && "/" !in url && "://" !in url
            if (!ID.matches(id) || name.isBlank() || !(webLink || localFile) || !SHA256.matches(sha256) || classes < 2) {
                log.w { "$KEY: sample '$id' left out (needs id, name, url, sha256 and 2+ classes)" }
                return null
            }
            return SampleDataset(
                id, name.trim(), field.trim(), classes, photos, testPhotos, size, licence.trim(), credit.trim(),
                creditUrl?.trim()?.takeIf { it.startsWith("https://") || it.startsWith("http://") }, url.trim(), sha256.lowercase(),
                previewUrl?.trim()?.takeIf { it.startsWith("https://") },
            )
        }

        private fun Link.toLink(): DatasetLink? {
            // Opened as it is: web links only
            if (name.isBlank() || !(url.startsWith("https://") || url.startsWith("http://"))) return null
            return DatasetLink(name.trim(), field.trim(), url.trim(), licence?.trim()?.takeIf { it.isNotEmpty() }, classes, photos)
        }
    }
}
