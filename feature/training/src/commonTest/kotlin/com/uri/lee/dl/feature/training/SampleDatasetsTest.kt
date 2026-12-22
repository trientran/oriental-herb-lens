package com.uri.lee.dl.feature.training

import com.uri.lee.dl.core.common.ApplicationScope
import com.uri.lee.dl.core.training.StoredArchive
import com.uri.lee.dl.domain.analytics.Analytics
import com.uri.lee.dl.domain.analytics.AnalyticsEvent
import com.uri.lee.dl.domain.analytics.NoAnalytics
import com.uri.lee.dl.domain.media.LocalImage
import com.uri.lee.dl.domain.ml.ClassifierImage
import com.uri.lee.dl.domain.ml.ImageEmbedder
import com.uri.lee.dl.domain.ml.ImageEmbedderLoader
import com.uri.lee.dl.domain.ml.ReadPhoto
import com.uri.lee.dl.domain.notification.UploadNotifier
import com.uri.lee.dl.domain.training.Backbones
import com.uri.lee.dl.domain.training.DatasetLink
import com.uri.lee.dl.domain.training.PhotoFiles
import com.uri.lee.dl.domain.training.SampleCatalog
import com.uri.lee.dl.domain.training.SampleDataset
import com.uri.lee.dl.domain.training.SampleDatasetRepository
import com.uri.lee.dl.testing.MainDispatcherTest
import com.uri.lee.dl.testing.fakes.FakeAuthRepository
import com.uri.lee.dl.testing.fakes.FakeCommunityModelRepository
import com.uri.lee.dl.testing.fakes.FakeSettingsRepository
import com.uri.lee.dl.testing.fakes.MemoryAppFiles
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SampleDatasetsTest : MainDispatcherTest() {

    private class FileImage(override val uri: String) : LocalImage
    private class Pixels(val value: Float) : ClassifierImage

    private val files = MemoryAppFiles()
    private val photoFiles = PhotoFiles { appFiles, name -> FileImage(appFiles.location(name)) }
    private val store = UserModelStore(files, photoFiles)

    private val sample = SampleDataset(
        id = "invasive-plants", name = "Invasive plants", field = "plants", classes = 2, photos = 4, testPhotos = 2,
        sizeBytes = 1_000, licence = "CC BY 4.0", credit = "Photos: Tran, T. P. (2026)", creditUrl = "https://doi.org/10.5281/zenodo.23473624",
        url = "https://example.org/samples/invasive-plants.zip", sha256 = "0".repeat(64),
    )
    private val pack = StoredArchive.write(
        mapOf(
            "pack.json" to "{}".encodeToByteArray(),
            "CREDITS.csv" to "file,class,split,photographer,licence,source\ntest/Mimosa pigra/9.jpg,Mimosa pigra,test,Trien Phat Tran,CC BY 4.0,\n".encodeToByteArray(),
            "train/Mimosa pigra/1.jpg" to byteArrayOf(1),
            "train/Mimosa pigra/2.jpg" to byteArrayOf(2),
            "train/Lantana camara/3.jpg" to byteArrayOf(3),
            "train/Lantana camara/4.jpg" to byteArrayOf(4),
            "test/Mimosa pigra/9.jpg" to byteArrayOf(9),
            "test/Lantana camara/8.jpg" to byteArrayOf(8),
            "preview/Mimosa pigra/0.jpg" to byteArrayOf(10),
            "preview/Lantana camara/0.jpg" to byteArrayOf(11),
            "preview/Lantana camara/1.jpg" to byteArrayOf(12),
        ),
    )

    private inner class Samples(var fail: Boolean = false) : SampleDatasetRepository {
        val downloaded = mutableListOf<String>()
        override suspend fun catalog() = SampleCatalog(listOf(sample), listOf(DatasetLink("Beans", "plant_diseases", "https://huggingface.co/datasets/AI-Lab-Makerere/beans", "MIT")))
        override suspend fun download(sample: SampleDataset, onProgress: (Long, Long?) -> Unit): ByteArray {
            downloaded += sample.id
            onProgress(500, 1_000)
            if (fail) error("offline")
            return pack
        }
    }

    // Each staged photo is read back from the app's files, as the platforms' readers do
    private val reader = com.uri.lee.dl.domain.ml.PhotoReader { photo ->
        files.files[photo.uri]?.let { ReadPhoto(Pixels(it[0].toFloat()), 1, 1) }
    }
    /** Holds the model back while it's set, as a slow device would. */
    private var gate: CompletableDeferred<Unit>? = null
    private val embedders = ImageEmbedderLoader {
        object : ImageEmbedder {
            override suspend fun embed(image: ClassifierImage): FloatArray {
                gate?.await()
                return floatArrayOf((image as Pixels).value, 1f)
            }
        }
    }
    private val backbones = object : Backbones {
        override val available = listOf("dinov2_vits14")
        override suspend fun location(name: String, onDownloading: (received: Long, total: Long?) -> Unit) = name
        override suspend fun isDownloaded(name: String) = true
        override suspend fun read(name: String) = ByteArray(0)
    }
    private val events = mutableListOf<AnalyticsEvent>()
    private val analytics = object : Analytics {
        override fun log(event: AnalyticsEvent) { events += event }
        override fun screen(name: String) = Unit
    }

    private val settings = FakeSettingsRepository()

    private fun viewModel(samples: SampleDatasetRepository): TrainingViewModel {
        val appScope = ApplicationScope(CoroutineScope(testDispatcher))
        val auth = FakeAuthRepository()
        val community = FakeCommunityModelRepository { auth.currentUserId }
        val notifier = object : UploadNotifier {
            override fun uploadFinished(speciesId: Long, speciesName: String?, uploaded: Int, failed: Int) = Unit
            override fun modelShareFinished(modelName: String, shared: Boolean) = Unit
        }
        val shareQueue = ModelShareQueue(MemoryAppFiles(), store, community, notifier, NoAnalytics)
        return TrainingViewModel(
            store, backbones, reader, embedders, cropper = { image, _ -> image }, community = community, auth = auth,
            settings = settings, appScope = appScope, notifier = notifier, shareQueue = shareQueue,
            scheduler = {}, samples = samples, analytics = analytics,
        )
    }

    @Test
    fun `the samples and links to more datasets are offered`() = runTest {
        val vm = viewModel(Samples())
        assertEquals(listOf("invasive-plants"), vm.state.value.catalog?.samples?.map { it.id })
        assertEquals(listOf("Beans"), vm.state.value.catalog?.links?.map { it.name })
    }

    @Test
    fun `a sample becomes a new model ready to train`() = runTest {
        val vm = viewModel(Samples())
        vm.onAction(TrainingAction.AddSample("invasive-plants", "Cây xâm hại"))

        val state = vm.state.value
        val model = assertNotNull(state.model)
        assertEquals(TrainingScreen.Edit(model.id), state.screen)
        assertEquals("Cây xâm hại", model.name)
        assertEquals(listOf("Lantana camara", "Mimosa pigra"), model.classes)
        assertEquals(mapOf("Lantana camara" to 2, "Mimosa pigra" to 2), model.photoCounts)
        assertEquals(Quality.MOST_ACCURATE, model.settings.quality)
        // Not trained: the user taps Train
        assertTrue(!model.isTrained)
        assertNull(state.work)
        assertNull(state.error)
        assertEquals(SampleOrigin("invasive-plants", "Photos: Tran, T. P. (2026)", "https://doi.org/10.5281/zenodo.23473624"), store.load(model.id)?.sample)
        // The held-out photos stay with the model, for Try it
        assertEquals(listOf("Lantana camara", "Mimosa pigra"), state.samplePhotos.map { it.className }.sorted())
        assertEquals("Trien Phat Tran", state.samplePhotos.first { it.className == "Mimosa pigra" }.credit?.photographer)
        // A few of each category's photos are shown on it
        assertEquals(mapOf("Lantana camara" to 2, "Mimosa pigra" to 1), state.thumbnails.mapValues { it.value.size })
        // The photos read into the model aren't kept
        assertTrue(files.files.keys.none { it.startsWith("samples/") })
        assertTrue(events.any { it.name == "add_sample_dataset" })
    }

    @Test
    fun `a model made from a sample keeps its test photos when opened again`() = runTest {
        val vm = viewModel(Samples())
        vm.onAction(TrainingAction.AddSample("invasive-plants", "Invasive plants"))
        val id = assertNotNull(vm.state.value.model).id

        val again = viewModel(Samples())
        again.onAction(TrainingAction.Open(TrainingScreen.Use(id)))
        assertEquals(2, again.state.value.samplePhotos.size)
        assertEquals(setOf("Lantana camara", "Mimosa pigra"), again.state.value.thumbnails.keys)

        again.onAction(TrainingAction.DeleteModel(id))
        assertTrue(files.files.keys.none { it.startsWith("models/$id/") })
    }

    /** A sample's model as it is once trained, and its id. */
    private suspend fun trainedSample(): String {
        val vm = viewModel(Samples())
        vm.onAction(TrainingAction.AddSample("invasive-plants", "Invasive plants"))
        val model = assertNotNull(vm.state.value.model)
        store.save(model.copy(trainedClasses = model.classes))
        return model.id
    }

    @Test
    fun `trying a model made from a sample starts with a photo it has not seen`() = runTest {
        val id = trainedSample()
        val vm = viewModel(Samples())
        vm.onAction(TrainingAction.Open(TrainingScreen.Use(id)))

        assertEquals(vm.state.value.samplePhotos.first().image.uri, vm.state.value.photo)
        assertEquals(2, vm.state.value.predictions.size)

        // The camera is still a tap away, and coming back starts with the photo again
        vm.onAction(TrainingAction.BackToCamera)
        assertNull(vm.state.value.photo)
        vm.onAction(TrainingAction.Back)
        vm.onAction(TrainingAction.Open(TrainingScreen.Use(id)))
        assertNotNull(vm.state.value.photo)
    }

    @Test
    fun `a photo's result is dropped once the user went to the camera`() = runTest {
        val id = trainedSample()
        val slow = CompletableDeferred<Unit>().also { gate = it }
        val vm = viewModel(Samples())
        vm.onAction(TrainingAction.Open(TrainingScreen.Use(id)))
        assertNotNull(vm.state.value.photo)
        vm.onAction(TrainingAction.BackToCamera)
        slow.complete(Unit)

        assertNull(vm.state.value.photo)
        assertEquals(emptyList(), vm.state.value.predictions)
    }

    @Test
    fun `the minimum confidence in Profile applies to trained models too`() = runTest {
        val vm = viewModel(Samples())
        settings.setMinConfidence(0.6f)
        assertEquals(0.6f, vm.state.value.minConfidence)

        val sure = vm.state.value.copy(predictions = listOf("Mimosa pigra" to 0.7f, "Lantana camara" to 0.3f))
        assertEquals(listOf("Mimosa pigra" to 0.7f), sure.shownPredictions)
        assertTrue(!sure.notRecognised)

        val unsure = sure.copy(predictions = listOf("Mimosa pigra" to 0.55f, "Lantana camara" to 0.45f))
        assertEquals(emptyList(), unsure.shownPredictions)
        assertTrue(unsure.notRecognised)

        // Nothing looked at yet isn't "not recognised"
        assertTrue(!vm.state.value.notRecognised)
    }

    @Test
    fun `a failed download says so and makes no model`() = runTest {
        val samples = Samples(fail = true)
        val vm = viewModel(samples)
        vm.onAction(TrainingAction.AddSample("invasive-plants", "Invasive plants"))

        assertEquals(TrainingError.SAMPLE, vm.state.value.error)
        assertNull(vm.state.value.work)
        assertEquals(TrainingScreen.Models, vm.state.value.screen)
        assertEquals(emptyList(), store.list())
    }

    @Test
    fun `an unknown sample does nothing`() = runTest {
        val samples = Samples()
        val vm = viewModel(samples)
        vm.onAction(TrainingAction.AddSample("nothing", "Nothing"))
        assertEquals(emptyList(), samples.downloaded)
        assertEquals(emptyList(), store.list())
    }
}
