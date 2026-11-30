package com.uri.lee.dl.core.ml

import com.uri.lee.dl.domain.media.ImageCompressor
import com.uri.lee.dl.domain.ml.ClassifierFileLoader
import com.uri.lee.dl.domain.ml.HerbClassifier
import com.uri.lee.dl.domain.ml.ImageCropper
import com.uri.lee.dl.domain.ml.ImageEmbedderLoader
import com.uri.lee.dl.domain.ml.ObjectFinder
import com.uri.lee.dl.domain.ml.PhotoReader
import com.uri.lee.dl.domain.moderation.PlantCheck
import com.uri.lee.dl.domain.training.PhotoFiles
import android.net.Uri
import java.io.File
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.Module
import org.koin.dsl.module

actual val mlModule: Module = module {
    single<HerbClassifier> { MlKitHerbClassifier(get(), androidContext()) }
    single<ObjectFinder> { MlKitObjectFinder() }
    single<ImageCropper> { AndroidImageCropper() }
    single<PlantCheck> { MlKitPlantCheck(androidContext()) }
    single<PhotoReader> { AndroidPhotoReader(androidContext()) }
    // A file:// URI, which the photo reader and Coil open like a picked photo
    single<PhotoFiles> { PhotoFiles { files, name -> UriImage(Uri.fromFile(File(files.location(name)))) } }
    single<ImageCompressor> { AndroidImageCompressor(androidContext()) }
    single<ImageEmbedderLoader> { LiteRtEmbedderLoader() }
    single<ClassifierFileLoader> { MlKitClassifierFileLoader() }
}
