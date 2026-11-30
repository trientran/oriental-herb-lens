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
        val developer = runCatching { local?.read(LOCAL_CATALOG)?.decodeToString() }.getOrNull()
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
                sizeBytes = 33_171_679,
                licence = "CC BY 4.0",
                credit = "Photos: Tran, T. P., Ud Din, F., Brankovic, L., Sanin, C. & Hester, S. M. (2026). Invasive Plants of Vietnam and Australia: Smartphone Images. Zenodo.",
                creditUrl = "https://doi.org/10.5281/zenodo.23473624",
                url = "$R2/samples/invasive-plants-046e9bb2.zip",
                sha256 = "046e9bb26ee9e86c1c630087bde2cf08247e97309a48bb03995a9b87177237d8",
            ),
            SampleDataset(
                id = "birds-australia",
                name = "Birds in Australia",
                field = "birds",
                classes = 10,
                photos = 200,
                testPhotos = 40,
                sizeBytes = 33_462_854,
                licence = "CC BY 4.0 and CC0",
                credit = "Photos: iNaturalist observers, through GBIF; each photographer is named in the pack's CREDITS.csv.",
                creditUrl = null,
                url = "$R2/samples/birds-australia-085b1583.zip",
                sha256 = "085b1583f044e95ed2bc67810d96c303fe3f8222c0d06fb8ccd692e03f054b59",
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
            )
        }

        private fun Link.toLink(): DatasetLink? {
            // Opened as it is: web links only
            if (name.isBlank() || !(url.startsWith("https://") || url.startsWith("http://"))) return null
            return DatasetLink(name.trim(), field.trim(), url.trim(), licence?.trim()?.takeIf { it.isNotEmpty() }, classes, photos)
        }
    }
}
