package com.uri.lee.dl.shared

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.RateReview
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import androidx.window.core.layout.WindowSizeClass
import com.uri.lee.dl.core.common.AppInfo
import com.uri.lee.dl.core.designsystem.LocalLanguageName
import com.uri.lee.dl.core.designsystem.LocalSharesPhotos
import com.uri.lee.dl.core.designsystem.LocalVietnameseFirst
import com.uri.lee.dl.core.designsystem.component.AiTerm
import com.uri.lee.dl.core.designsystem.component.DialogLayer
import com.uri.lee.dl.core.designsystem.component.LocalTipViewed
import com.uri.lee.dl.core.designsystem.resources.Res
import com.uri.lee.dl.core.designsystem.resources.nav_browse
import com.uri.lee.dl.core.designsystem.resources.nav_identify
import com.uri.lee.dl.core.designsystem.resources.nav_profile
import com.uri.lee.dl.core.designsystem.resources.nav_saved
import com.uri.lee.dl.core.designsystem.resources.nav_train
import com.uri.lee.dl.core.designsystem.resources.ok
import com.uri.lee.dl.core.designsystem.resources.status_later
import com.uri.lee.dl.core.designsystem.resources.status_suspended
import com.uri.lee.dl.core.designsystem.resources.status_update
import com.uri.lee.dl.core.designsystem.resources.status_update_recommended
import com.uri.lee.dl.core.designsystem.resources.status_update_required
import com.uri.lee.dl.core.designsystem.resources.survey_close
import com.uri.lee.dl.core.designsystem.resources.survey_letter
import com.uri.lee.dl.core.designsystem.resources.survey_not_now
import com.uri.lee.dl.core.designsystem.resources.survey_start
import com.uri.lee.dl.core.designsystem.resources.survey_title
import com.uri.lee.dl.core.designsystem.theme.HerbLensTheme
import com.uri.lee.dl.domain.analytics.Analytics
import com.uri.lee.dl.domain.analytics.AnalyticsEvent
import com.uri.lee.dl.domain.ml.ImageEmbedderLoader
import com.uri.lee.dl.domain.ml.PhotoReader
import com.uri.lee.dl.domain.model.AppLanguages
import com.uri.lee.dl.domain.model.NamePreference
import com.uri.lee.dl.domain.model.UpdatePolicy
import com.uri.lee.dl.domain.training.Backbones
import com.uri.lee.dl.feature.auth.DeleteAccountRoute
import com.uri.lee.dl.feature.auth.SignInRoute
import com.uri.lee.dl.feature.browse.BrowseRoute
import com.uri.lee.dl.feature.contribute.ContributePlatform
import com.uri.lee.dl.feature.contribute.ContributeRoute
import com.uri.lee.dl.feature.herbdetails.HerbDetailsRoute
import com.uri.lee.dl.feature.profile.ProfileActions
import com.uri.lee.dl.feature.profile.ProfileRoute
import com.uri.lee.dl.feature.saved.SavedRoute
import com.uri.lee.dl.feature.scan.CameraPreview
import com.uri.lee.dl.feature.scan.ScanRoute
import com.uri.lee.dl.feature.training.TrainingPlatform
import com.uri.lee.dl.feature.training.TrainingRoute
import com.uri.lee.dl.shared.research.ResearchController
import com.uri.lee.dl.shared.research.ResearchDialog
import kotlin.reflect.KClass
import kotlinx.serialization.Serializable
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.getKoin
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

@Serializable data object IdentifyDestination
/** Browse; [needsPhotos] opens it on the species that need photos (Identify's "help it learn"). */
@Serializable data class BrowseDestination(val openHerbId: Long? = null, val needsPhotos: Boolean = false)
@Serializable data object SavedDestination
@Serializable data object TrainDestination
@Serializable data object ProfileDestination
@Serializable data object SignInDestination
@Serializable data object DeleteAccountDestination
@Serializable data class ContributeDestination(val herbId: Long)
@Serializable data class SpeciesDestination(val herbId: Long)

private enum class TopLevel(val route: Any, val routeClass: KClass<*>, val icon: ImageVector, val label: StringResource) {
    IDENTIFY(IdentifyDestination, IdentifyDestination::class, Icons.Filled.CameraAlt, Res.string.nav_identify),
    BROWSE(BrowseDestination(), BrowseDestination::class, Icons.Filled.Search, Res.string.nav_browse),
    SAVED(SavedDestination, SavedDestination::class, Icons.Filled.Bookmarks, Res.string.nav_saved),
    TRAIN(TrainDestination, TrainDestination::class, Icons.Filled.Psychology, Res.string.nav_train),
    PROFILE(ProfileDestination, ProfileDestination::class, Icons.Filled.Person, Res.string.nav_profile),
}

/**
 * The whole app. Four destinations: a bottom bar on phones, a rail on wider windows. Browse and
 * Saved show the species beside the list when there's room.
 *
 * @param openHerbId a species to show, e.g. one picked on a scan screen; null shows nothing extra.
 * @param openTrain opens on the Train tab instead of Browse (the website's link to it).
 */
@Composable
fun App(actions: PlatformActions, openHerbId: Long? = null, openTrain: Boolean = false) {
    val vietnameseFirst = koinInject<NamePreference>().vietnameseFirst()
    val analytics = koinInject<Analytics>()
    val tipViewed = remember(analytics) { { term: AiTerm -> analytics.log(AnalyticsEvent.TipViewed(term.name.lowercase())) } }
    HerbLensTheme {
        // Right to left for Arabic, Persian, Hebrew and Urdu everywhere: Android does it itself, iOS and the web follow this
        val language = Locale.current.let { AppLanguages.codeFor(it.language, it.script, it.region) }
        val direction = if (AppLanguages.isRightToLeft(language)) LayoutDirection.Rtl else LocalLayoutDirection.current
        CompositionLocalProvider(
            LocalVietnameseFirst provides vietnameseFirst,
            LocalSharesPhotos provides actions.sharePhotos,
            LocalTipViewed provides tipViewed,
            LocalLayoutDirection provides direction,
            LocalLanguageName provides (actions.languageName ?: { code -> AppLanguages.of(code)?.nativeName ?: code }),
        ) {
            AppContent(actions, openHerbId, openTrain)
        }
    }
}

@Composable
private fun AppContent(actions: PlatformActions, openHerbId: Long?, openTrain: Boolean) {
    val navController = rememberNavController()
    val appInfo = koinInject<AppInfo>()
    val isDebug = appInfo.isDebug
    var showResearch by remember { mutableStateOf(false) }
    LaunchedEffect(openHerbId) {
        if (openHerbId != null) navController.navigateTopLevel(BrowseDestination(openHerbId))
    }
    LaunchedEffect(openTrain) {
        if (openTrain) navController.navigateTopLevel(TrainDestination)
    }
    val current = navController.currentBackStackEntryAsState().value?.destination
    val analytics = koinInject<Analytics>()
    val screen = current?.route?.let(::screenName)
    LaunchedEffect(screen) { screen?.let(analytics::screen) }
    // A rail from 600dp wide (tablets, foldables, phones in landscape); the bottom bar below
    // that; none on full-screen flows (sign-in, contributing)
    val wide = currentWindowAdaptiveInfo().windowSizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND)
    val fullScreen = listOf(SignInDestination::class, DeleteAccountDestination::class, ContributeDestination::class, SpeciesDestination::class).any { current?.hasRoute(it) == true }
    val signIn = { navController.navigate(SignInDestination) { launchSingleTop = true } }
    val appViewModel = koinViewModel<AppViewModel>()
    val surveyAvailable = appViewModel.state.collectAsStateWithLifecycle().value.surveyAvailable
    val addPhotos = if (actions.sharePhotos) { herbId: Long -> navController.navigate(ContributeDestination(herbId)) } else null
    NavigationSuiteScaffold(
        layoutType = when {
            fullScreen -> NavigationSuiteType.None
            wide -> NavigationSuiteType.NavigationRail
            else -> NavigationSuiteType.NavigationBar
        },
        navigationSuiteItems = {
            TopLevel.entries.forEach { item ->
                item(
                    selected = current?.hasRoute(item.routeClass) == true,
                    onClick = { navController.navigateTopLevel(item.route) },
                    icon = { Icon(item.icon, contentDescription = null) },
                    label = { Text(stringResource(item.label)) },
                )
            }
        },
    ) {
        NavHost(navController, startDestination = BrowseDestination(), modifier = Modifier.fillMaxSize()) {
            composable<IdentifyDestination> {
                ScanRoute(
                    pickPhotos = actions.pickPhotos,
                    onOpenSpecies = { navController.navigate(SpeciesDestination(it)) },
                    canSharePhotos = actions.sharePhotos,
                    // Photos can only be shared from the apps
                    onHelpLearn = if (actions.sharePhotos) { { navController.navigateTopLevel(BrowseDestination(needsPhotos = true)) } } else null,
                )
            }
            composable<SpeciesDestination> { entry ->
                HerbDetailsRoute(
                    herbId = entry.toRoute<SpeciesDestination>().herbId,
                    onBack = { navController.popBackStack() },
                    onAddPhotos = addPhotos,
                    onSignIn = signIn,
                )
            }
            composable<BrowseDestination> { entry ->
                val route = entry.toRoute<BrowseDestination>()
                SpeciesListDetail(route.openHerbId, addPhotos, signIn) { selected, open ->
                    BrowseRoute(
                        onOpenSpecies = open, selectedId = selected, onVoiceSearch = actions.onVoiceSearch, onSetLanguage = actions.setLanguage,
                        needsPhotos = route.needsPhotos, modifier = Modifier.statusBarsPadding(),
                    )
                }
            }
            composable<SavedDestination> {
                SpeciesListDetail(null, addPhotos, signIn) { selected, open ->
                    SavedRoute(onOpenSpecies = open, selectedId = selected, modifier = Modifier.statusBarsPadding())
                }
            }
            composable<TrainDestination> {
                val files = actions.files
                TrainingRoute(
                    TrainingPlatform(
                        pickPhotos = actions.pickPhotos,
                        pickDatasetFolder = files?.pickDatasetFolder,
                        pickDatasetZip = files?.pickDatasetZip,
                        pickModelFile = files?.pickModelFile,
                        saveFile = files?.saveFile ?: { _, _ -> },
                        camera = { onFrame, modifier -> CameraPreview(onFrame, modifier) },
                        signIn = signIn,
                    ),
                    modifier = Modifier.statusBarsPadding(),
                )
            }
            composable<ProfileDestination> {
                ProfileRoute(
                    ProfileActions(
                        onSignIn = signIn,
                        onShareApp = actions.onShareApp,
                        onOpenLanguageSettings = actions.onOpenLanguageSettings,
                        onDeleteAccount = { navController.navigate(DeleteAccountDestination) { launchSingleTop = true } },
                        onOpenSurvey = if (surveyAvailable) { { appViewModel.onAction(AppAction.ShowSurveyInvite) } } else null,
                        debugTools = listOfNotNull(
                            actions.research?.let { "Research mode" to { showResearch = true } },
                        ),
                    ),
                    modifier = Modifier.statusBarsPadding(),
                )
            }
            composable<SignInDestination> {
                SignInRoute(actions.requestGoogleSignIn, onDone = { navController.popBackStack() }, requestAppleSignIn = actions.requestAppleSignIn)
            }
            composable<DeleteAccountDestination> {
                DeleteAccountRoute(
                    requestGoogleSignIn = actions.requestGoogleSignIn,
                    onDone = { navController.popBackStack() },
                    requestAppleSignIn = actions.requestAppleSignIn,
                    revokeAppleToken = actions.revokeAppleToken,
                )
            }
            composable<ContributeDestination> { entry ->
                ContributeRoute(
                    herbId = entry.toRoute<ContributeDestination>().herbId,
                    platform = ContributePlatform(actions.pickPhotos, actions.currentLocation, actions.requestNotificationPermission),
                    onSignIn = signIn,
                    onDone = { navController.popBackStack() },
                )
            }
        }
    }
    StatusDialogs(actions)
    val research = actions.research
    if (showResearch && research != null) {
        val reader = koinInject<PhotoReader>()
        val embedders = koinInject<ImageEmbedderLoader>()
        val backbones = koinInject<Backbones>()
        // One for the app: a run carries on when the screen closes
        val controller = remember { ResearchController.shared(research(), reader, embedders, backbones, appInfo.versionName, analytics) }
        DialogLayer { ResearchDialog(controller) { showResearch = false } }
    }
}

/** Switching tabs keeps each tab's own state (scroll position, open species). */
private fun NavHostController.navigateTopLevel(route: Any) = navigate(route) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    restoreState = route !is BrowseDestination || (route.openHerbId == null && !route.needsPhotos)
}

@Composable
private fun StatusDialogs(actions: PlatformActions) {
    val viewModel = koinViewModel<AppViewModel>()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val noDismiss = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)
    DialogLayer {
        when {
            state.status.isSuspended -> AlertDialog(
                onDismissRequest = {},
                properties = noDismiss,
                text = { Text(stringResource(Res.string.status_suspended)) },
                confirmButton = { TextButton(onClick = actions.onExit) { Text(stringResource(Res.string.ok)) } },
            )
            state.showUpdate -> {
                val required = state.status.update == UpdatePolicy.REQUIRED
                AlertDialog(
                    onDismissRequest = { if (!required) viewModel.onAction(AppAction.DismissUpdate) },
                    properties = if (required) noDismiss else DialogProperties(),
                    text = { Text(stringResource(if (required) Res.string.status_update_required else Res.string.status_update_recommended)) },
                    confirmButton = { TextButton(onClick = actions.onOpenStore) { Text(stringResource(Res.string.status_update)) } },
                    dismissButton = if (required) null else {
                        { TextButton(onClick = { viewModel.onAction(AppAction.DismissUpdate) }) { Text(stringResource(Res.string.status_later)) } }
                    },
                )
            }
            else -> state.visibleSurveyInvite?.let { source ->
                SurveyInvite(source, state.links?.surveyLink(Locale.current.language), viewModel::onAction)
            }
        }
    }
}

/** The approved recruitment letter, then the survey in the browser. */
@Composable
private fun SurveyInvite(source: SurveyInviteSource, link: String?, onAction: (AppAction) -> Unit) {
    val uriHandler = LocalUriHandler.current
    val close = { onAction(AppAction.SurveyInviteClosed) }
    AlertDialog(
        onDismissRequest = close,
        icon = { Icon(Icons.Filled.RateReview, contentDescription = null) },
        title = { Text(stringResource(Res.string.survey_title)) },
        text = { Text(stringResource(Res.string.survey_letter), Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = {
            TextButton(
                onClick = {
                    onAction(AppAction.SurveyStarted)
                    link?.let(uriHandler::openUri)
                },
                enabled = link != null,
            ) { Text(stringResource(Res.string.survey_start)) }
        },
        dismissButton = {
            TextButton(onClick = close) {
                Text(stringResource(if (source == SurveyInviteSource.PROFILE) Res.string.survey_close else Res.string.survey_not_now))
            }
        },
    )
}

/** "com.uri.lee.dl.shared.SpeciesDestination/{herbId}" → "species", for usage statistics. */
internal fun screenName(route: String): String =
    route.substringBefore('/').substringBefore('?').substringAfterLast('.').removeSuffix("Destination")
        .replace(Regex("([a-z])([A-Z])"), "$1_$2").lowercase()
