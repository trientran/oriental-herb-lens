package com.uri.lee.dl.core.ml

import com.uri.lee.dl.domain.media.ImageCompressor
import com.uri.lee.dl.domain.ml.HerbClassifier
import com.uri.lee.dl.domain.ml.ImageCropper
import com.uri.lee.dl.domain.ml.ImageEmbedderLoader
import com.uri.lee.dl.domain.ml.ObjectFinder
import com.uri.lee.dl.domain.ml.PhotoReader
import com.uri.lee.dl.domain.moderation.PlantCheck
import com.uri.lee.dl.domain.training.PhotoFiles
import platform.Foundation.NSURL
import org.koin.core.module.Module
import org.koin.dsl.module

/**
 * Needs the Swift [NativeHerbLabeler], [NativeObjectDetector], [NativeGeneralLabeler] and
 * [NativeEmbedder] in the graph (see startKoinIos).
 */
actual val mlModule: Module = module {
    single<HerbClassifier> { IosHerbClassifier(get(), get()) }
    single<ObjectFinder> { IosObjectFinder(get()) }
    single<ImageCropper> { IosImageCropper() }
    single<PlantCheck> { IosPlantCheck(get()) }
    single<PhotoReader> { IosPhotoReader() }
    // A file:// URL, as picked photos have: the reader and Coil open it
    single<PhotoFiles> {
        PhotoFiles { files, name ->
            val path = files.location(name)
            IosPickedImage(NSURL.fileURLWithPath(path).absoluteString ?: path)
        }
    }
    single<ImageCompressor> { IosImageCompressor() }
    single<ImageEmbedderLoader> { IosEmbedderLoader(get()) }
}
