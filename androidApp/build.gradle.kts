import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.google.services)
    alias(libs.plugins.firebase.crashlytics)
    alias(libs.plugins.firebase.appdistribution)
    alias(libs.plugins.compose.compiler)
}

// Builds without the project's Firebase config (a fresh clone, a reviewer): use a placeholder so the
// app builds and runs. Identification, browsing and training work offline; sign-in, sharing and
// analytics don't. The real file is git-ignored and comes from the maintainers.
run {
    val real = file("google-services.json")
    if (!real.exists()) {
        logger.warn("WARNING: androidApp/google-services.json is missing; using google-services.placeholder.json (no Firebase).")
        file("google-services.placeholder.json").copyTo(real)
    }
}

val localProps = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use(::load)
}

/** Reads a secret from local.properties, falling back to an environment variable (CI). */
fun secret(name: String): String {
    val value = localProps.getProperty(name) ?: System.getenv(name)
    if (value.isNullOrEmpty()) {
        logger.warn("WARNING: $name is not set in local.properties or the environment; builds will use an empty value.")
        return ""
    }
    return value
}

android {
    namespace = "com.uri.lee.dl"
    compileSdk {
        version = release(37)
    }
    signingConfigs {
        create("release") {
            val storePath = secret("RELEASE_STORE_FILE")
            if (storePath.isNotEmpty()) {
                storeFile = rootProject.file(storePath)
            }
            storePassword = secret("RELEASE_STORE_PASSWORD")
            keyAlias = secret("RELEASE_KEY_ALIAS")
            keyPassword = secret("RELEASE_KEY_PASSWORD")
        }
    }
    defaultConfig {
        applicationId = "com.uri.lee.dl"
        minSdk = 26
        targetSdk = 37
        // Release builds in CI pass -PversionCode and -PversionName (.github/workflows/release.yml)
        versionCode = (findProperty("versionCode") as String?)?.toInt() ?: 9
        versionName = findProperty("versionName") as String? ?: "2.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables.useSupportLibrary = true
        // workers/photo-upload, e.g. https://herb-lens-photo-upload.<account>.workers.dev
        buildConfigField("String", "PHOTO_UPLOAD_URL", "\"${secret("PHOTO_UPLOAD_URL")}\"")
        signingConfig = signingConfigs.getByName("release")
    }
    buildTypes {
        release {
            // R8: drops unused code and resources (most of the icon set, unused library code)
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    androidResources {
        noCompress += "tflite"
    }
    sourceSets.getByName("main") {
        assets.directories.apply { clear(); add("assets") }
    }
    lint {
        // Issues that predate the migration; new ones still fail the build.
        baseline = file("lint-baseline.xml")
    }
    buildFeatures {
        buildConfig = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
    }
}

dependencies {
    implementation(projects.composeApp)
    implementation(libs.kermit)
    implementation(libs.androidx.activity.compose)
    implementation(libs.compose.ui)
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.play.services)
    implementation(platform(libs.koin.bom))
    implementation(libs.koin.android)
    implementation(libs.koin.androidx.workmanager)
    implementation(libs.androidx.work.runtime.ktx)

    // Android-only services behind PlatformActions
    implementation(libs.play.services.location)
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services)
    implementation(libs.googleid)

    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.crashlytics)
    implementation(libs.firebase.appcheck.playintegrity)
    implementation(libs.firebase.appcheck.debug)

    testImplementation(projects.core.testing)
    testImplementation(projects.core.firebase)
    testImplementation(libs.ktor.client.core)
    testImplementation(libs.okio)
    testImplementation(platform(libs.koin.bom))
    testImplementation(libs.koin.test.junit4)
}

