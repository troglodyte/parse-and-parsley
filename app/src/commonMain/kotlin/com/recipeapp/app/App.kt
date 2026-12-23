package com.recipeapp.app

import androidx.navigation.NavBackStackEntry
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.toRoute
import com.recipeapp.app.backup.createBackupState
import com.recipeapp.app.detail.DetailScreen
import com.recipeapp.app.library.LibraryScreen
import com.recipeapp.app.library.LibraryState
import com.recipeapp.app.consent.ConsentDialog
import com.recipeapp.app.importing.ImportPhase
import com.recipeapp.app.importing.ImportScreen
import com.recipeapp.app.importing.WaitingShareDialog
import com.recipeapp.app.importing.createImportState
import com.recipeapp.app.review.ReviewScreen
import com.recipeapp.app.edit.EditScreen
import com.recipeapp.app.edit.EditState
import com.recipeapp.app.drafts.Draft
import com.recipeapp.app.drafts.DraftAutosave
import com.recipeapp.app.drafts.DraftCard
import com.recipeapp.app.drafts.DraftKeeper
import com.recipeapp.app.importing.ImportState
import com.recipeapp.app.settings.SettingsScreen
import com.recipeapp.app.settings.SettingsState
import com.recipeapp.app.shopping.ShoppingScreen
import com.recipeapp.app.ui.AppTheme
import com.recipeapp.core.importing.ImportSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.ui.platform.LocalDensity
import androidx.navigation.NavController
import androidx.navigation.NavDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import com.recipeapp.app.ui.BottomBar
import com.recipeapp.app.ui.MainTab

/** Root composable shared by Android and desktop. */
@Composable
fun App(graph: AppGraph, incoming: Flow<ImportSource> = emptyFlow()) {
    AppTheme {
        val nav = rememberNavController()
        val scope = rememberCoroutineScope()
        // Read once, before any screen, so that a screen restored after the app was killed finds its work.
        val drafts = remember(graph) { DraftKeeper(graph.drafts, graph.repository) }
        val importState = remember(graph) { createImportState(graph, scope, onReviewReady = drafts::keep, onReviewGone = drafts::end) }
        // Held here, so that opening a recipe doesn't forget the filters, the search or the list/grid choice.
        val libraryState = remember(graph) { LibraryState(graph.repository, scope) }
        // Held here, not by Settings, so leaving that screen never cuts a backup or restore off.
        val backupState = remember(graph) { createBackupState(graph, scope) }
        // Shared links, text and files (Android share target) only fill the Import screen; the user presses Import.
        fun openShare(source: ImportSource) {
            if (source is ImportSource.Rejected) importState.fail(source.message) else importState.prefill(source)
            // Replaces an open Import, and the Review above it, whose recipe the new share has just cleared.
            nav.navigate(Import) { popUpTo<Import> { inclusive = true }; launchSingleTop = true }
        }
        var openEdit by remember { mutableStateOf<EditState?>(null) } // the recipe on the Edit screen
        fun editHasUnsavedWork() =
            nav.currentDestination?.hasRoute<RecipeEdit>() == true && openEdit?.let { it.editor.isDirty && !it.saved.value } == true
        // An unsaved import counts even when untouched: making it again takes time, and may cost a cloud AI call.
        fun reviewIsUnsaved() = (importState.phase.value as? ImportPhase.Reviewing)?.review?.savedId?.let { it.value == null } == true
        // A share that arrived during unsaved work, until the user chooses. A newer share takes its place.
        var waitingShare by remember { mutableStateOf<ImportSource?>(null) }
        LaunchedEffect(importState, incoming) {
            incoming.collect { source -> if (editHasUnsavedWork() || reviewIsUnsaved()) waitingShare = source else openShare(source) }
        }
        waitingShare?.let { source ->
            WaitingShareDialog(
                source,
                onOpen = {
                    waitingShare = null
                    if (editHasUnsavedWork()) {
                        openEdit?.let(drafts::end)
                        nav.popBackStack() // so Back from Import goes to the recipe, not a fresh editor
                    }
                    openShare(source)
                },
                onKeepEditing = { waitingShare = null },
            )
        }
        DraftAutosave(drafts, openEdit, importState)
        ConsentDialog(graph.consentBroker)
        // Android draws the app behind the system bars, so keep every screen clear of them (and of the keyboard) here, once.
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            WithBottomBar(nav) {
                NavHost(nav, startDestination = Library) {
                    composable<Library> {
                        LibraryScreen(
                            graph, libraryState,
                            onOpen = { nav.navigate(RecipeDetail(it)) },
                            onImport = { importState.reset(); nav.navigate(Import) },
                            banner = { DraftCard(drafts) { nav.continueDraft(it, drafts, importState) } },
                        )
                    }
                    composable<RecipeDetail> { entry ->
                        DetailScreen(
                            graph, entry.toRoute<RecipeDetail>().id,
                            onBack = { nav.leave(entry) }, onEdit = { nav.navigate(RecipeEdit(it)) },
                            onViewList = { nav.navigate(Shopping) { launchSingleTop = true } },
                        )
                    }
                    composable<RecipeEdit> { entry ->
                        val id = entry.toRoute<RecipeEdit>().id
                        val edit = remember(graph, id) { drafts.openEdit(id) }
                        DisposableEffect(edit) { openEdit = edit; onDispose { if (openEdit === edit) openEdit = null } }
                        if (edit == null) LaunchedEffect(Unit) { nav.popBackStack() }
                        else {
                            val done = { drafts.end(edit); nav.leave(entry) }
                            EditScreen(edit, onLeave = done, onSaved = done)
                        }
                    }
                    composable<Import> { entry ->
                        ImportScreen(
                            importState, graph.filePicker, graph.documentScanner, graph.imagePicker,
                            onBack = { nav.leave(entry) },
                            onReview = { nav.navigate(Review) },
                            onSettings = { nav.navigate(Settings) { launchSingleTop = true } },
                        )
                    }
                    composable<Review> {
                        // Restored by the system after the app was killed: the review comes back from its draft.
                        remember {
                            if (importState.phase.value == ImportPhase.Idle && nav.currentDestination?.hasRoute<Review>() == true) {
                                drafts.resumeReview(importState)
                            }
                        }
                        val review = (importState.phase.collectAsState().value as? ImportPhase.Reviewing)?.review
                        if (review == null) {
                            // Only while Review is the open screen: after a share, Import has already taken its place.
                            LaunchedEffect(Unit) { if (nav.currentDestination?.hasRoute<Review>() == true) nav.popBackStack(Library, inclusive = false) }
                        } else {
                            ReviewScreen(
                                review, graph.cropper,
                                onLeave = { importState.reset(); nav.popBackStack(Library, inclusive = false) },
                                onSaved = { id ->
                                    drafts.end(review)
                                    // The finished review stays in importState until the next import resets it.
                                    nav.navigate(RecipeDetail(id)) { popUpTo<Library>() }
                                },
                            )
                        }
                    }
                    composable<Shopping> { entry -> ShoppingScreen(graph, onBack = backUnlessFromLibrary(nav, entry)) }
                    composable<Settings> { entry ->
                        val settingsScope = rememberCoroutineScope()
                        val settings = remember(graph) {
                            SettingsState(
                                graph.keyVault, graph.keyTester::test, graph.consent, graph.clock, graph.importService.hasOnDevice, settingsScope,
                            )
                        }
                        SettingsScreen(settings, backupState, onBack = backUnlessFromLibrary(nav, entry))
                    }
                }
            }
        }
    }
}

/** Opens the waiting draft with the screens under it that Back should return to. */
private fun NavController.continueDraft(draft: Draft, drafts: DraftKeeper, imports: ImportState) {
    if (currentDestination?.hasRoute<Library>() != true) return // a second tap while the first opens
    when (draft) {
        is Draft.Edit -> { navigate(RecipeDetail(draft.recipeId)); navigate(RecipeEdit(draft.recipeId)) }
        is Draft.Review -> if (drafts.resumeReview(imports)) navigate(Review)
    }
}

/** [content] inside the safe area, above the bar on the screens that have one. The bar makes way for the keyboard. */
@Composable
private fun WithBottomBar(nav: NavHostController, content: @Composable () -> Unit) {
    val entry by nav.currentBackStackEntryAsState()
    val keyboardOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val tab = entry?.destination?.mainTab()?.takeUnless { keyboardOpen }
    // With the bar there, the bottom inset is its business.
    val padded = if (tab == null) WindowInsets.safeDrawing else WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)
    Column(Modifier.fillMaxSize()) {
        // Everything is consumed, so that no screen pads for the system bars a second time.
        Box(Modifier.weight(1f).fillMaxWidth().windowInsetsPadding(padded).consumeWindowInsets(WindowInsets.safeDrawing)) { content() }
        tab?.let { selected -> BottomBar(selected) { if (it != selected) nav.open(it) } }
    }
}

private fun NavDestination.mainTab() = when {
    hasRoute<Library>() -> MainTab.RECIPES
    hasRoute<Shopping>() -> MainTab.SHOPPING
    hasRoute<Settings>() -> MainTab.SETTINGS
    else -> null
}

/**
 * Leaves [entry]'s screen, once: it stays tappable while it animates away, and a second pop would take the screen
 * underneath too, down to an empty app.
 */
private fun NavController.leave(entry: NavBackStackEntry) {
    if (currentBackStackEntry?.id == entry.id) popBackStack()
}

/** Each tab sits right on the Library, so one Back from it lands there however often the bar was used. */
private fun NavController.open(tab: MainTab) {
    fun onLibrary(route: Any) = navigate(route) { popUpTo<Library>(); launchSingleTop = true }
    when (tab) {
        MainTab.RECIPES -> popBackStack(Library, inclusive = false)
        MainTab.SHOPPING -> onLibrary(Shopping)
        MainTab.SETTINGS -> onLibrary(Settings)
    }
}

/** The header's back arrow for Shopping and Settings: none when they sit on the Library, where the bar is the way back. */
@Composable
private fun backUnlessFromLibrary(nav: NavController, entry: NavBackStackEntry): (() -> Unit)? {
    // Read when the screen is first shown, the one time it is sure to be on top, and saved with its entry: a back
    // gesture shows the screen underneath early, and the stack changes under a screen as it animates away.
    val fromLibrary = rememberSaveable(entry.id) { nav.previousBackStackEntry?.destination?.hasRoute<Library>() == true }
    return if (fromLibrary) null else { { nav.leave(entry) } }
}
