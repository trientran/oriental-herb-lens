package com.uri.lee.dl.shared

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.window.ComposeViewport
import com.uri.lee.dl.core.common.AppInfo
import com.uri.lee.dl.core.ml.WebLocalImage
import com.uri.lee.dl.domain.analytics.Analytics
import com.uri.lee.dl.domain.analytics.AnalyticsEvent
import com.uri.lee.dl.domain.media.PhotoPick
import com.uri.lee.dl.domain.notification.UploadNotifier
import dev.gitlive.firebase.FirebaseOptions
import kotlin.js.Promise
import kotlinx.browser.document
import kotlinx.browser.window
import kotlinx.coroutines.await
import org.koin.core.context.startKoin
import com.uri.lee.dl.domain.training.AppFiles
import com.uri.lee.dl.domain.upload.UploadScheduler
import com.uri.lee.dl.domain.model.AppLanguages
import com.uri.lee.dl.domain.model.LanguageSwitchStore
import com.uri.lee.dl.shared.training.LocalBackbones
import com.uri.lee.dl.shared.training.LocalSamples
import org.koin.dsl.module
import org.w3c.dom.HTMLAnchorElement
import org.w3c.dom.HTMLInputElement
import org.w3c.fetch.Response
import org.khronos.webgl.Int8Array
import org.w3c.dom.url.URL
import org.w3c.dom.url.URLSearchParams
import org.w3c.files.Blob
import org.w3c.files.File

/** The web build's settings, from the webApp module. */
class WebConfig(
    val versionName: String,
    val isDebug: Boolean,
    /** The photo-upload Worker; empty when the build has none. */
    val photoUploadUrl: String,
    val firebase: WebFirebaseConfig,
    /** Fraud Defense (reCAPTCHA Enterprise) site key for App Check. */
    val appCheckSiteKey: String,
    /** Where the site is published, for sharing. */
    val siteUrl: String,
)

/** The Firebase web app's config (public by design: Security Rules and App Check guard access). */
class WebFirebaseConfig(
    val apiKey: String,
    val appId: String,
    val projectId: String,
    val senderId: String,
    val measurementId: String,
) {
    internal fun toOptions() = FirebaseOptions(
        applicationId = appId,
        apiKey = apiKey,
        projectId = projectId,
        storageBucket = "$projectId.appspot.com",
        gcmSenderId = senderId,
        authDomain = "$projectId.firebaseapp.com",
        gaTrackingId = measurementId,
    )
}

/** Starts the app in the page's `#app` element. */
@OptIn(ExperimentalComposeUiApi::class)
fun startWebApp(config: WebConfig) {
    applyChosenLanguage()
    startFirebase(config.firebase.toOptions(), config.appCheckSiteKey)
    WebDeviceName.start()
    val app = AppInfo(
        versionName = config.versionName,
        // The web is always the latest version: update prompts don't apply
        versionCode = Long.MAX_VALUE,
        platform = "web",
        isDebug = config.isDebug,
        photoUploadUrl = config.photoUploadUrl,
        // A stand-in for the visitor's country, which the browser doesn't know
        inVietnam = js("Intl.DateTimeFormat().resolvedOptions().timeZone") as? String in setOf("Asia/Ho_Chi_Minh", "Asia/Saigon"),
    )
    val koin = startKoin {
        modules(
            sharedModules(app) + module {
                single<UploadNotifier> { WebUploadNotifier() }
                single<AppFiles> { WebAppFiles() }
                single<LanguageSwitchStore> { WebLanguageSwitch }
                single<UploadScheduler> { InProcessUploadScheduler(get(), get()) }
                if (config.isDebug) single<LocalBackbones> { WebLocalBackbones() }
                if (config.isDebug) single<LocalSamples> { WebLocalSamples() }
            },
        )
    }.koin
    koin.runStartupTasks()
    val openHerbId = speciesInAddress()
    openHerbId?.let { koin.get<Analytics>().log(AnalyticsEvent.OpenedFromSpeciesPage(it)) }
    // /app/#train, the website's link to the Train tab
    val openTrain = window.location.hash == "#train"
    val actions = PlatformActions(
        // Photos are for identifying only: sharing them is in the apps (D19)
        pickPhotos = ::pickPhotos,
        sharePhotos = false,
        requestGoogleSignIn = ::googleSignInPopup,
        onOpenStore = {},
        onExit = {},
        onShareApp = { share(config.siteUrl) },
        // Research mode, listed in Profile in every build
        research = ::webResearch,
        files = webFileActions(),
        setLanguage = ::setLanguage,
        languageName = ::webLanguageName,
    )
    ignoreCancelledRequests()
    ComposeViewport(document.getElementById("app")!!) {
        // Names and details can be selected where they're shown (e.g. a herb's page), not app-wide:
        // a selectable label in a button takes the click as the start of a selection
        CompositionLocalProvider(LocalUriHandler provides WebUriHandler) {
            WithFallbackFonts {
                App(actions, openHerbId = openHerbId, openTrain = openTrain)
                LaunchedEffect(Unit) { removeLoadingScreen() }
            }
        }
    }
}

/** Takes away the page's loading screen (webApp's index.html) once the app has drawn: the second frame starts after the first is on the canvas. */
private suspend fun removeLoadingScreen() {
    repeat(2) { withFrameNanos { } }
    document.getElementById("loading")?.remove()
}

/** Shared with the site's pages (website/language.js), so a choice made on either applies to both. */
private const val LANGUAGE_KEY = "herblens.language"

/** Remote Config's `all_languages`, saved for the next visit (see applyChosenLanguage). */
private const val ALL_LANGUAGES_KEY = "herblens.allLanguages"

private object WebLanguageSwitch : LanguageSwitchStore {
    override fun save(allLanguages: Boolean) {
        runCatching { window.localStorage.setItem(ALL_LANGUAGES_KEY, allLanguages.toString()) }
    }
}

/**
 * The language chosen on the site or in Browse, if any, in place of the browser's: Compose reads
 * the browser's languages for the app's text, so they are replaced before the app starts. While
 * `all_languages` is off, a language other than English or Vietnamese becomes English.
 */
private fun applyChosenLanguage() {
    val all = runCatching { window.localStorage.getItem(ALL_LANGUAGES_KEY) }.getOrNull() != "false"
    val saved = runCatching { window.localStorage.getItem(LANGUAGE_KEY) }.getOrNull()?.takeIf { it in AppLanguages.CODES }
    val browser = window.navigator.language
    val preferred = saved ?: AppLanguages.codeForTag(browser)
    val chosen = AppLanguages.start(all, preferred) ?: saved ?: resourceTag(browser) ?: return
    js("Object.defineProperty(navigator, 'language', { get: function () { return chosen; }, configurable: true })")
    js("Object.defineProperty(navigator, 'languages', { get: function () { return [chosen]; }, configurable: true })")
}

/**
 * The browser's [tag] spelled so that Compose's resources find its interface, or null when it already
 * is: "zh-TW" names no script, which would show Simplified Chinese, so it becomes "zh-Hant-TW"; "no"
 * becomes "nb".
 */
private fun resourceTag(tag: String): String? {
    val rest = tag.substringAfter('-', "").let { if (it.isEmpty()) "" else "-$it" }
    return when {
        AppLanguages.codeForTag(tag) == "zh-Hant" && !tag.contains("Hant", ignoreCase = true) -> "zh-Hant$rest"
        tag.substringBefore('-').lowercase() == "no" -> "nb$rest"
        else -> null
    }
}

/** Remembers [code] and restarts the app in it. */
private fun setLanguage(code: String) {
    runCatching { window.localStorage.setItem(LANGUAGE_KEY, code) }
    window.location.reload()
}

/** Links open in a new tab; mailto: links go to the mail app (through a link, without a blank tab). */
private object WebUriHandler : UriHandler {
    override fun openUri(uri: String) {
        val link = document.createElement("a") as HTMLAnchorElement
        link.href = uri
        if (!uri.startsWith("mailto:")) {
            link.target = "_blank"
            link.rel = "noopener"
        }
        link.click()
    }
}

/**
 * Leaving a page cancels its requests; Ktor then ends the half-read response with the browser's
 * AbortError outside any app code. It only means "cancelled", so it isn't reported as an error.
 */
private fun ignoreCancelledRequests() {
    val isAbort = { error: dynamic -> error != null && error.name == "AbortError" }
    window.addEventListener("error", { event -> if (isAbort(event.asDynamic().error)) event.preventDefault() })
    window.addEventListener("unhandledrejection", { event -> if (isAbort(event.asDynamic().reason)) event.preventDefault() })
}

/** The browser's file chooser, for images; on phones it also offers the camera. */
private fun pickPhotos(pick: PhotoPick) {
    chooseFiles({
        accept = "image/*"
        multiple = true
    }) { files -> pick.onPicked(files.take(MAX_PHOTOS).map(::WebLocalImage)) }
}

/**
 * Opens the browser's file chooser; [onChosen] gets the files, or none when it's cancelled (Chrome
 * and Safari report that). The input stays in the page until then: iOS Safari drops the choice
 * made in a chooser whose input isn't in the page.
 */
internal fun chooseFiles(configure: HTMLInputElement.() -> Unit, onChosen: (List<File>) -> Unit) {
    val input = document.createElement("input") as HTMLInputElement
    input.type = "file"
    input.style.display = "none"
    input.configure()
    fun done(files: List<File>) {
        input.remove()
        onChosen(files)
    }
    input.onchange = {
        val files = input.files
        done((0 until (files?.length ?: 0)).mapNotNull { files?.item(it) })
    }
    input.addEventListener("cancel", { done(emptyList()) })
    document.body?.appendChild(input)
    input.click()
}


/** The species to open, from an address like /app/?species=3035652 (the species pages' "Open" button). */
private fun speciesInAddress(): Long? =
    URLSearchParams(window.location.search).get("species")?.toLongOrNull()

/** The system share sheet where there is one (phones), otherwise the link goes to the clipboard. */
private fun share(url: String) {
    val navigator = window.navigator.asDynamic()
    if (navigator.share != null) {
        // Rejected when the visitor closes the share sheet: nothing to do
        navigator.share(kotlin.js.json("title" to "Med Herb Lens", "url" to url)).catch { _: dynamic -> }
    } else {
        navigator.clipboard?.writeText(url)
    }
}

/** As many as the iOS picker allows. */
private const val MAX_PHOTOS = 20
