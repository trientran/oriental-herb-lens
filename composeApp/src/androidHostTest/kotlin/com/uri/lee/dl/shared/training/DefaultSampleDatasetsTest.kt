package com.uri.lee.dl.shared.training

import io.ktor.client.HttpClient
import kotlinx.coroutines.test.runTest
import okio.ByteString.Companion.toByteString
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class DefaultSampleDatasetsTest {

    private val sha = "a".repeat(64)
    private fun sample(id: String = "flowers", url: String = "https://example.org/flowers.zip", sha256: String = sha, classes: Int = 5) =
        """{"id":"$id","name":"Flowers","field":"plants","classes":$classes,"photos":100,"testPhotos":20,"size":1000,"licence":"CC0","credit":"Photos: someone","url":"$url","sha256":"$sha256"}"""

    @Test
    fun `without a Remote Config value the built-in samples and links are offered`() {
        val catalog = DefaultSampleDatasets.parse("")
        assertEquals(listOf("invasive-plants", "birds-australia"), catalog.samples.map { it.id })
        assertTrue(catalog.links.isNotEmpty())
    }

    @Test
    fun `every built-in sample can be downloaded and checked`() {
        DefaultSampleDatasets.BUILT_IN.forEach {
            assertTrue(it.url.startsWith("https://"), it.id)
            assertEquals(64, it.sha256.length, it.id)
            assertTrue(it.url.contains(it.sha256.take(8)), "${it.id}: the file name carries its checksum")
        }
    }

    @Test
    fun `Remote Config's samples replace the built-in ones and links stay built in`() {
        val catalog = DefaultSampleDatasets.parse("""{"samples":[${sample()}]}""")
        assertEquals(listOf("flowers"), catalog.samples.map { it.id })
        assertEquals(DefaultSampleDatasets.BUILT_IN_LINKS, catalog.links)
    }

    @Test
    fun `an empty list hides the samples`() {
        assertEquals(emptyList(), DefaultSampleDatasets.parse("""{"samples":[]}""").samples)
    }

    @Test
    fun `samples that can't be checked or downloaded safely are left out`() {
        val catalog = DefaultSampleDatasets.parse(
            """{"samples":[${sample(sha256 = "xyz")},${sample(id = "Bad id")},${sample(url = "ftp://x/y.zip")},${sample(url = "../y.zip")},${sample(classes = 1)},${sample(id = "ok")}]}""",
        )
        assertEquals(listOf("ok"), catalog.samples.map { it.id })
    }

    @Test
    fun `links need a name and a web address`() {
        val catalog = DefaultSampleDatasets.parse(
            """{"links":[{"name":"Beans","url":"https://huggingface.co/datasets/AI-Lab-Makerere/beans","licence":"MIT"},{"name":"","url":"https://x.org"},{"name":"Bad","url":"javascript:alert(1)"}]}""",
        )
        assertEquals(listOf("Beans"), catalog.links.map { it.name })
        assertEquals("Hugging Face", catalog.links.single().site)
    }

    @Test
    fun `a value that isn't valid falls back to the built-in samples`() {
        assertEquals(DefaultSampleDatasets.BUILT_IN, DefaultSampleDatasets.parse("not json").samples)
    }

    @Test
    fun `a developer's local catalog and pack come first and are checked`() = runTest {
        val pack = ByteArray(10) { it.toByte() }
        val digest = pack.toByteString().sha256().hex()
        val local = object : LocalSamples {
            override suspend fun read(name: String) = when (name) {
                "samples.json" -> """{"samples":[${sample(id = "local", url = "local.zip", sha256 = digest)}]}""".encodeToByteArray()
                "local.zip" -> pack
                else -> null
            }
        }
        val samples = DefaultSampleDatasets(config = { error("not asked") }, http = HttpClient(), local = local)
        val catalog = samples.catalog()
        assertEquals(listOf("local"), catalog.samples.map { it.id })
        assertContentEquals(pack, samples.download(catalog.samples.single()))

        val wrong = catalog.samples.single().copy(sha256 = sha)
        assertFailsWith<IllegalStateException> { samples.download(wrong) }
    }
}
