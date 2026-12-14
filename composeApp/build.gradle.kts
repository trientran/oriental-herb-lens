plugins {
    alias(libs.plugins.herblens.kmp.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.roborazzi)
}

// The shared app: App() with navigation, and the Koin graph for Android, iOS and the web.
kotlin {
    // The iOS app links this as a static framework; Swift sees the exported modules' types
    // (the ML Kit bridge interfaces in core:ml) under their own names.
    targets.withType<org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget>().configureEach {
        binaries.framework {
            baseName = "ComposeApp"
            isStatic = true
            export(projects.core.ml)
            export(projects.core.domain)
        }
    }
    sourceSets {
        commonMain.dependencies {
            api(projects.core.common)
            api(projects.core.domain)
            api(projects.core.designsystem)
            implementation(projects.core.data)
            implementation(projects.core.datastore)
            implementation(projects.core.network)
            implementation(projects.core.firebase)
            api(projects.core.ml)
            // api: the platforms implement its ResourceMonitor for research mode
            api(projects.core.training)
            api(projects.core.location)
            api(projects.feature.auth)
            api(projects.feature.browse)
            api(projects.feature.contribute)
            api(projects.feature.herbdetails)
            api(projects.feature.profile)
            api(projects.feature.saved)
            api(projects.feature.scan)
            api(projects.feature.training)
            api(project.dependencies.platform(libs.koin.bom))
            api(libs.koin.core)
            implementation(libs.koin.compose)
            implementation(libs.koin.compose.viewmodel)
            implementation(libs.jetbrains.lifecycle.viewmodel.compose)
            implementation(libs.jetbrains.lifecycle.runtime.compose)
            implementation(libs.jetbrains.navigation.compose)
            implementation(libs.androidx.navigationevent.compose)
            implementation(libs.compose.material3.adaptive.navigation.suite)
            implementation(libs.compose.material3.adaptive.layout)
            implementation(libs.compose.material3.adaptive.navigation)
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.okio)
            implementation(libs.kermit)
        }
        getByName("mobileMain").dependencies {
            implementation(projects.core.database)
        }
        // The web entry starts Firebase itself (and App Check, which GitLive doesn't wrap)
        jsMain.dependencies {
            implementation(libs.gitlive.firebase.auth)
        }
        commonTest.dependencies {
            implementation(projects.core.testing)
            implementation(libs.koin.test)
        }
        // Screenshot tests: Robolectric renders each screen on the JVM, Roborazzi compares it
        // with the PNGs in src/androidHostTest/screenshots. Record new ones with
        // ./gradlew :composeApp:testAndroidHostTest -Proborazzi.test.record=true
        getByName("androidHostTest").dependencies {
            implementation(libs.junit4)
            // Runs kotlin.test tests (the view model tests) on JUnit
            implementation(libs.kotlin.test.junit)
            implementation(libs.robolectric)
            implementation(libs.roborazzi)
            implementation(libs.roborazzi.compose)
            implementation(libs.roborazzi.junit.rule)
            implementation(libs.androidx.compose.ui.test.junit4)
            implementation(libs.androidx.compose.ui.test.manifest)
        }
    }
}

roborazzi {
    outputDir.set(file("src/androidHostTest/screenshots"))
}

// Robolectric downloads its Android jar from Maven Central while the tests run, which fails now
// and then in CI. Gradle fetches it instead (cached, retried like any dependency) and Robolectric
// runs offline from that folder. Bump libs.robolectric.android.all with Robolectric or the test SDK.
val robolectricRuntime: Configuration by configurations.creating { isTransitive = false }
dependencies { robolectricRuntime(libs.robolectric.android.all) }
val robolectricJars = tasks.register<Sync>("robolectricJars") {
    from(robolectricRuntime)
    into(layout.buildDirectory.dir("robolectric-jars"))
}

// Robolectric reaches into JDK internals that recent JDKs keep closed by default
tasks.withType<Test>().configureEach {
    dependsOn(robolectricJars)
    systemProperty("robolectric.offline", "true")
    systemProperty("robolectric.dependency.dir", layout.buildDirectory.dir("robolectric-jars").get().asFile.absolutePath)
    jvmArgs(
        "--add-exports=java.base/jdk.internal.access=ALL-UNNAMED",
        "--add-opens=java.base/java.io=ALL-UNNAMED",
        "--add-opens=java.base/java.lang=ALL-UNNAMED",
    )
}
