// Top-level build file. Plugins are declared here once so every module shares one classloader.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.kmp.library) apply false
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.compose.multiplatform) apply false
    alias(libs.plugins.compose.compiler) apply false
    alias(libs.plugins.roborazzi) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.google.services) apply false
    alias(libs.plugins.firebase.crashlytics) apply false
    alias(libs.plugins.firebase.appdistribution) apply false
    alias(libs.plugins.sqldelight) apply false
    alias(libs.plugins.herblens.module.rules)
}

// Kotlin/JS tooling pulls in versions of these with advisories (Dependabot); none is in the web bundle.
// Mocha 11, the test runner: serialize-javascript, diff. Firebase's Node build: undici and gRPC (the
// browser build uses fetch and WebChannel). webpack-dev-server and Karma: ws. Drop each as its
// dependent catches up.
plugins.withType<org.jetbrains.kotlin.gradle.targets.js.yarn.YarnPlugin> {
    the<org.jetbrains.kotlin.gradle.targets.js.yarn.YarnRootExtension>().apply {
        resolution("serialize-javascript", "7.1.3")
        resolution("diff", "8.0.3")
        resolution("undici", "6.29.1")
        resolution("@grpc/grpc-js", "1.13.6")
        resolution("ws", "8.23.1")
        // webpack-dev-server: launch-editor, follow-redirects, fast-uri, qs. body-parser (Karma and
        // Express 5) is updated in the lock file instead, as each needs a different major.
        resolution("launch-editor", "2.14.2")
        resolution("follow-redirects", "1.16.2")
        resolution("fast-uri", "3.1.9")
        resolution("qs", "6.16.1")
        // December 2026 advisories. webpack-dev-server: http-proxy-middleware, websocket-driver (via
        // sockjs). Karma: engine.io. Webpack: terser. cross-spawn for the test and build tooling.
        resolution("http-proxy-middleware", "4.2.2")
        resolution("websocket-driver", "0.8.3")
        resolution("engine.io", "6.6.13")
        resolution("terser", "5.51.4")
        resolution("cross-spawn", "7.1.2")
    }
}
