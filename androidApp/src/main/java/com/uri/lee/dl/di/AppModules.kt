package com.uri.lee.dl.di

import com.uri.lee.dl.AndroidAppFiles
import com.uri.lee.dl.AndroidLanguageSwitch
import com.uri.lee.dl.AndroidLocalBackbones
import com.uri.lee.dl.AndroidLocalSamples
import com.uri.lee.dl.AndroidUploadNotifier
import com.uri.lee.dl.BuildConfig
import com.uri.lee.dl.core.common.AppInfo
import com.uri.lee.dl.data.content.ContentSyncWorker
import com.uri.lee.dl.data.content.LegacyCleanup
import com.uri.lee.dl.domain.model.LanguageSwitchStore
import com.uri.lee.dl.domain.notification.UploadNotifier
import com.uri.lee.dl.domain.training.AppFiles
import com.uri.lee.dl.shared.sharedModules
import com.uri.lee.dl.shared.training.LocalBackbones
import com.uri.lee.dl.shared.training.LocalSamples
import java.io.File
import org.koin.android.ext.koin.androidContext
import org.koin.androidx.workmanager.dsl.workerOf
import com.uri.lee.dl.PendingUploadsWorker
import com.uri.lee.dl.WorkManagerUploadScheduler
import com.uri.lee.dl.domain.upload.UploadScheduler
import org.koin.dsl.module

val appInfo = AppInfo(
    versionName = BuildConfig.VERSION_NAME,
    versionCode = BuildConfig.VERSION_CODE.toLong(),
    platform = "android",
    isDebug = BuildConfig.DEBUG,
    photoUploadUrl = BuildConfig.PHOTO_UPLOAD_URL,
)

/** Android-only services: background content sync, clean-up after older versions, notifications. */
val androidModule = module {
    single { LegacyCleanup(androidContext()) }
    single<UploadNotifier> { AndroidUploadNotifier(androidContext(), get()) }
    workerOf(::ContentSyncWorker)
    workerOf(::PendingUploadsWorker)
    single<UploadScheduler> { WorkManagerUploadScheduler(androidContext()) }
    single<AppFiles> { AndroidAppFiles(File(androidContext().filesDir, "app")) }
    single<LanguageSwitchStore> { AndroidLanguageSwitch(androidContext()) }
    if (BuildConfig.DEBUG) single<LocalBackbones> { AndroidLocalBackbones(androidContext()) }
    if (BuildConfig.DEBUG) single<LocalSamples> { AndroidLocalSamples(androidContext()) }
}

val appModules = sharedModules(appInfo) + androidModule
