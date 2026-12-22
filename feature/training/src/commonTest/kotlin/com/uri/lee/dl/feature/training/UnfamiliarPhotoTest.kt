package com.uri.lee.dl.feature.training

import com.uri.lee.dl.core.common.ApplicationScope
import com.uri.lee.dl.domain.analytics.NoAnalytics
import com.uri.lee.dl.domain.media.LocalImage
import com.uri.lee.dl.domain.ml.ClassifierImage
import com.uri.lee.dl.domain.ml.ImageEmbedder
import com.uri.lee.dl.domain.ml.ImageEmbedderLoader
import com.uri.lee.dl.domain.ml.PhotoReader
import com.uri.lee.dl.domain.ml.ReadPhoto
import com.uri.lee.dl.domain.notification.UploadNotifier
import com.uri.lee.dl.domain.training.Backbones
import com.uri.lee.dl.testing.MainDispatcherTest
import com.uri.lee.dl.testing.fakes.FakeAuthRepository
import com.uri.lee.dl.testing.fakes.FakeCommunityModelRepository
import com.uri.lee.dl.testing.fakes.FakeSettingsRepository
import com.uri.lee.dl.testing.fakes.MemoryAppFiles
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Try it warns of photos unlike the ones a model learned from (see [com.uri.lee.dl.core.training.Familiarity]). */
class UnfamiliarPhotoTest : MainDispatcherTest() {

    /** A photo, by its embedding. */
    private class Photo(override val uri: String, val embedding: FloatArray) : LocalImage, ClassifierImage

    private val store = UserModelStore(MemoryAppFiles())
    private val loaded = mutableListOf<String>()
    private var backboneHere = true

    // The backbone gives a photo's embedding; a model's .tflite gives probabilities
    private val embedders = ImageEmbedderLoader { location ->
        loaded += location
        object : ImageEmbedder {
            override suspend fun embed(image: ClassifierImage) = if (location == "backbone") (image as Photo).embedding else floatArrayOf(0.25f, 0.75f)
        }
    }
    private val backbones = object : Backbones {
        override val available = listOf("dinov2_vits14", "mobilenet_v3_small")
        override suspend fun location(name: String, onDownloading: (received: Long, total: Long?) -> Unit): String {
            check(backboneHere) { "Trying a model mustn't download anything" }
            return "backbone"
        }
        override suspend fun isDownloaded(name: String) = backboneHere
        override suspend fun read(name: String) = ByteArray(0)
    }

    private fun viewModel(): TrainingViewModel {
        val auth = FakeAuthRepository()
        val community = FakeCommunityModelRepository { auth.currentUserId }
        val notifier = object : UploadNotifier {
            override fun uploadFinished(speciesId: Long, speciesName: String?, uploaded: Int, failed: Int) = Unit
            override fun modelShareFinished(modelName: String, shared: Boolean) = Unit
        }
        return TrainingViewModel(
            store, backbones, PhotoReader { ReadPhoto(it as Photo, 1, 1) }, embedders, cropper = { image, _ -> image }, community = community, auth = auth,
            settings = FakeSettingsRepository(), appScope = ApplicationScope(CoroutineScope(testDispatcher)), notifier = notifier,
            shareQueue = ModelShareQueue(MemoryAppFiles(), store, community, notifier, NoAnalytics), scheduler = {},
        )
    }

    /** A photo of [category] (0 or 1), or of neither (2). */
    private fun photo(category: Int, random: Random) = FloatArray(12) { if (it / 4 == category) 1f + random.nextFloat() * 0.3f else random.nextFloat() * 0.3f }

    private suspend fun trained(quality: Quality = Quality.MOST_ACCURATE, perCategory: Int = 20): String {
        val random = Random(1)
        val examples = (0 until 2 * perCategory).map { StoredExample(it % 2, it, original = true, embedding = photo(it % 2, random)) }
        val model = UserModel("m1", "Test", listOf("Cats", "Dogs"), settings = TrainingSettings(quality = quality))
        store.save(model)
        store.addExamples(model.id, examples)
        val result = ModelTrainer.train(model, examples, null)
        store.saveTrained(model.copy(trainedThrough = result.trainedThrough, trainedClasses = model.classes), result.head, byteArrayOf(1))
        return model.id
    }

    private suspend fun TrainingViewModel.tryIt(id: String) {
        onAction(TrainingAction.Open(TrainingScreen.Use(id)))
        state.first { it.model?.id == id }
    }

    private suspend fun TrainingViewModel.show(photo: Photo): TrainingState {
        onAction(TrainingAction.ClassifyPhoto(photo))
        return state.first { it.photo == photo.uri && it.predictions.isNotEmpty() }
    }

    private val dog = Photo("dog", photo(1, Random(7)))
    private val teapot = Photo("teapot", photo(2, Random(7)))

    @Test
    fun `a photo unlike the training photos is warned of and still named`() = runTest {
        val vm = viewModel()
        vm.tryIt(trained())

        val known = vm.show(dog)
        assertFalse(known.unfamiliar)
        assertEquals("Dogs", known.predictions.first().first)

        val other = vm.show(teapot)
        assertTrue(other.unfamiliar)
        assertEquals(2, other.predictions.size)
        // One run of one model for both
        assertEquals(listOf("backbone"), loaded)

        assertFalse(vm.show(dog).unfamiliar)
        vm.show(teapot)
        vm.onAction(TrainingAction.BackToCamera)
        assertFalse(vm.state.value.unfamiliar)
    }

    @Test
    fun `one odd camera frame changes nothing`() = runTest {
        val vm = viewModel()
        vm.tryIt(trained())

        fun unfamiliar() = vm.state.value.unfamiliar
        vm.classify(dog)
        vm.classify(teapot)
        assertFalse(unfamiliar())
        vm.classify(dog)
        vm.classify(teapot)
        assertFalse(unfamiliar())
        vm.classify(teapot)
        assertTrue(unfamiliar())
        vm.classify(dog)
        assertTrue(unfamiliar())
        vm.classify(dog)
        assertFalse(unfamiliar())
    }

    @Test
    fun `fast models and models with few photos give only their result`() = runTest {
        for ((quality, perCategory) in listOf(Quality.FAST to 20, Quality.MOST_ACCURATE to 8)) {
            val id = trained(quality, perCategory)
            loaded.clear()
            val vm = viewModel()
            vm.tryIt(id)
            val state = vm.show(teapot)
            assertFalse(state.unfamiliar)
            assertEquals(listOf("Dogs" to 0.75f, "Cats" to 0.25f), state.predictions)
            assertEquals(listOf("models/$id/model.tflite"), loaded)
            store.delete(id)
        }
    }

    @Test
    fun `nothing is downloaded for the check`() = runTest {
        backboneHere = false
        val vm = viewModel()
        // Its .tflite isn't one this app can take the embedding from either
        val id = trained()
        vm.tryIt(id)
        val state = vm.show(teapot)
        assertFalse(state.unfamiliar)
        assertEquals("Dogs", state.predictions.first().first)
    }

    @Test
    fun `test photos and crops are not what a model learned from`() = runTest {
        val model = UserModel("m2", "Test", listOf("Cats", "Dogs"), trainedThrough = 99)
        val examples = (0 until 120).flatMap { i -> listOf(true, false).map { StoredExample(0, i, it, floatArrayOf(i.toFloat())) } }
        val learned = ModelTrainer.learned(model, examples).map { it.single().toInt() }

        assertEquals((0..99).filter { ModelTrainer.share(it, model.settings.expert) != ModelTrainer.Share.TEST }, learned)
    }
}
