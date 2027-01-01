package com.uri.lee.dl.shared.research

import com.uri.lee.dl.core.training.ResearchPlan
import com.uri.lee.dl.core.training.ResourceMonitor
import com.uri.lee.dl.core.training.ResourceSample
import com.uri.lee.dl.domain.media.LocalImage
import com.uri.lee.dl.domain.ml.ClassifierImage
import com.uri.lee.dl.domain.ml.ImageEmbedder
import com.uri.lee.dl.domain.training.AppFiles
import com.uri.lee.dl.domain.training.Backbones
import com.uri.lee.dl.domain.training.Dataset
import com.uri.lee.dl.testing.fakes.MemoryAppFiles
import java.lang.reflect.Proxy
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

class ResearchControllerTest {

    /** Reads like the real files do: on another thread, so it throws in a cancelled job. */
    private class DeviceFiles(private val memory: AppFiles) : AppFiles by memory {
        override suspend fun read(name: String) = withContext(Dispatchers.IO) { memory.read(name) }
    }

    @Test
    fun stoppedRunCanBeResumed() = runBlocking {
        val embedding = CompletableDeferred<Unit>()
        val platform = ResearchPlatform(
            device = "Test", platform = "test", monitor = ResourceMonitor { ResourceSample() }, files = DeviceFiles(MemoryAppFiles()),
            pickDatasetFolder = { null }, saveArchive = { _, _ -> }, keepAwake = {},
        )
        val backbones = object : Backbones {
            override val available = listOf("backbone")
            override suspend fun location(name: String, onDownloading: (Long, Long?) -> Unit) = name
            override suspend fun isDownloaded(name: String) = true
            override suspend fun read(name: String) = ByteArray(0)
        }
        val embedder = object : ImageEmbedder {
            override suspend fun embed(image: ClassifierImage) = FloatArray(4)
        }
        val controller = ResearchController(platform, { embedding.complete(Unit); awaitCancellation() }, { embedder }, backbones, "1.0")
        val photo = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(LocalImage::class.java)) { _, _, _ -> null } as LocalImage
        controller.choose(Dataset.fromPaths("weeds", (1..5).flatMap { c -> (1..4).map { "species $c/$it.jpg" to photo } }))

        controller.start(ResearchPlan(), listOf("backbone"))
        withTimeout(10_000) {
            embedding.await()
            controller.stop()
            val stopped = controller.state.first { !it.running && it.status.startsWith("Stopped") }
            assertFalse(assertNotNull(stopped.pending, "Nothing to resume").finished)
        }
    }
}
