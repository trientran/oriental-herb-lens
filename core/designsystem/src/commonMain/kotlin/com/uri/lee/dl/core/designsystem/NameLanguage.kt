package com.uri.lee.dl.core.designsystem

import androidx.compose.runtime.staticCompositionLocalOf

/** The language species are named in, an ISO 639-1 code (AppLanguages): the interface's. Set once by the app (see App.kt). */
val LocalNameLanguage = staticCompositionLocalOf { "en" }

/**
 * A language's name for menus, from its ISO 639-1 code: on Android and iOS its own name ("Français"), on the
 * web its name in the page's language, as the browser canvas has fonts for that language's script only.
 */
val LocalLanguageName = staticCompositionLocalOf<(String) -> String> { { it } }
