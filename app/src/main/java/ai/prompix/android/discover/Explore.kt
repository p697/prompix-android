package ai.prompix.android.discover

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import ai.prompix.android.LocalArtworkSourcesEnabled
import ai.prompix.android.LocalGalleryMotionEnabled
import ai.prompix.android.galleryPush
import ai.prompix.android.galleryPop
import androidx.activity.compose.BackHandler
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.staggeredgrid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.viewmodel.compose.viewModel
import ai.prompix.android.R
import ai.prompix.android.LocalGalleryBackEnabled
import ai.prompix.android.data.*
import ai.prompix.android.reader.FeedbackSheet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal val interestLabels = linkedMapOf(
    "portrait" to R.string.discover_portrait, "fashion" to R.string.discover_fashion,
    "illustration" to R.string.discover_illustration, "product" to R.string.discover_product,
    "cinema" to R.string.discover_cinema, "lifestyle" to R.string.discover_lifestyle
)
internal val kindLabels = linkedMapOf("" to R.string.discover_all, "image" to R.string.discover_image,
    "video" to R.string.discover_video, "game" to R.string.discover_game)
private data class ExploreDestination(val tab: String, val route: String, val subject: String, val title: String, val depth: Int) {
    val key get() = if (route.isEmpty()) tab else "$route/$subject"
}

private data class Tab(val id: String, val title: Int, val icon: ImageVector)
private val tabs = listOf(Tab("home", R.string.discover_discover, Icons.Outlined.Explore),
    Tab("search", R.string.discover_search, Icons.Outlined.Search),
    Tab("saved", R.string.discover_saved, Icons.Outlined.Bookmarks))

/**
 * The room the tabs take: a bar's height or a rail's width. Only a tab's own page gives way to them, and it keeps that room while
 * the tabs fade, so neither page moves during a change. Written and read while laying out, it is never a frame late.
 */
private class TabRoom {
    var taken by mutableIntStateOf(0)

    fun tabs(rail: Boolean, shown: Boolean) = Modifier.layout { measurable, constraints ->
        val tabs = measurable.measure(constraints)
        if (shown) taken = if (rail) tabs.width else tabs.height
        layout(tabs.width, tabs.height) { tabs.place(0, 0) }
    }

    fun page(rail: Boolean) = Modifier.layout { measurable, constraints ->
        val start = if (rail) taken else 0
        val page = measurable.measure(constraints.offset(-start, if (rail) 0 else -taken))
        layout(constraints.maxWidth, constraints.maxHeight) { page.placeRelative(start, 0) }
    }.fillMaxSize()
}

@SuppressLint("UnusedMaterial3ScaffoldPaddingParameter")
@Composable
fun Explore(repository: PrompixRepository, library: LibraryState, onOpen: (Work) -> Unit, onTheme: (String) -> Unit,
            onOpenVersion: (Work, String) -> Unit = { work, _ -> onOpen(work) }) {
    val context = LocalContext.current
    val model: ExploreModel = viewModel(factory = remember(repository, context) { ExploreModel.factory(repository, context) })
    // The containing activity owns edge-to-edge insets and applies the selected theme.
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val failed = stringResource(R.string.discover_failed)
    fun action(block: suspend () -> Unit) {
        scope.launch {
            try { block() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { snackbar.showSnackbar(failed) }
        }
    }
    var tab by rememberSaveable { mutableStateOf("home") }
    var route by rememberSaveable { mutableStateOf("") }
    var subject by rememberSaveable { mutableStateOf("") }
    var title by rememberSaveable { mutableStateOf("") }
    var feedback by rememberSaveable { mutableStateOf(false) }
    val holder = rememberSaveableStateHolder()
    var trail by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    fun navigate(type: String, id: String, label: String) {
        if (route.isNotEmpty()) trail = trail + listOf(route, subject, title)
        route = type; subject = id; title = label
    }
    fun back() {
        if (trail.size >= 3) {
            val previous = trail.takeLast(3)
            route = previous[0]; subject = previous[1]; title = previous[2]
            trail = trail.dropLast(3)
        } else route = ""
    }
    fun open(work: Work) { model.learn(work); onOpen(work) }
    LaunchedEffect(model.theme) { onTheme(model.theme) }
    val effectiveRoute = if (model.tourComplete) route else "welcome"
    val destination = if (effectiveRoute.isEmpty()) ExploreDestination(tab, "", "", "", 0)
        else ExploreDestination(tab, effectiveRoute, subject, title, 1 + trail.size / 3)
    val motion = LocalGalleryMotionEnabled.current
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
    val activeEntry = LocalGalleryBackEnabled.current
    var submittedChoices by rememberSaveable { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(submittedChoices, model.savingInterests, model.failedInterests, model.interests) {
        if (route == "welcome" && submittedChoices?.toSet() == model.interests &&
            !model.savingInterests && model.failedInterests == null) {
            submittedChoices = null
            route = ""
            trail = emptyList()
            tab = "home"
        }
    }
    BackHandler(activeEntry && model.tourComplete && (route.isNotEmpty() || tab != "home") &&
        (route != "welcome" || !model.savingInterests)) {
        if (route.isNotEmpty()) {
            submittedChoices = null
            back()
        } else tab = "home"
    }
    val showTabs = effectiveRoute.isEmpty()
    val tabRoom = remember { TabRoom() }
    val tabsEnter = if (motion) fadeIn(tween(220)) else EnterTransition.None
    val tabsExit = if (motion) fadeOut(tween(180)) else ExitTransition.None
    fun pick(id: String) { if (showTabs) tab = id }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 720.dp
        Box(Modifier.fillMaxSize()) {
            // Measured before the pages and drawn above them.
            if (wide) AnimatedVisibility(showTabs, Modifier.zIndex(1f).then(tabRoom.tabs(rail = true, shown = showTabs)),
                enter = tabsEnter, exit = tabsExit) {
                NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
                    Spacer(Modifier.height(20.dp))
                    for (destination in tabs) NavigationRailItem(selected = tab == destination.id,
                        onClick = { pick(destination.id) }, icon = { Icon(destination.icon, null) },
                        label = { Text(stringResource(destination.title)) })
                }
            }
            Scaffold(contentWindowInsets = WindowInsets(0, 0, 0, 0),
                snackbarHost = {
                    SnackbarHost(snackbar, Modifier.offset { IntOffset(if (wide && showTabs) tabRoom.taken / 2 else 0, 0) })
                },
                bottomBar = {
                    if (!wide) AnimatedVisibility(showTabs, tabRoom.tabs(rail = false, shown = showTabs),
                        enter = tabsEnter, exit = tabsExit) {
                        NavigationBar(containerColor = MaterialTheme.colorScheme.surface, windowInsets = WindowInsets(0, 0, 0, 0)) {
                            for (destination in tabs) NavigationBarItem(selected = tab == destination.id,
                                onClick = { pick(destination.id) }, icon = { Icon(destination.icon, null) },
                                label = { Text(stringResource(destination.title)) })
                        }
                    }
                }) { _ -> // The pages take their room from TabRoom.
                AnimatedContent(destination, modifier = Modifier.fillMaxSize(),
                    contentKey = { it.key }, label = "Gallery section",
                    transitionSpec = {
                        when {
                            !motion -> galleryPush(false, direction)
                            targetState.depth > initialState.depth -> galleryPush(true, direction)
                            targetState.depth < initialState.depth -> galleryPop(true, direction)
                            else -> fadeIn(tween(150)) togetherWith fadeOut(tween(120))
                        }
                    }
                ) { page ->
                    val current = page.key == destination.key
                    val (_, route, subject, title) = page
                    CompositionLocalProvider(LocalArtworkSourcesEnabled provides current,
                        LocalGalleryBackEnabled provides (activeEntry && current)) {
                        Box(if (page.depth == 0) tabRoom.page(rail = wide) else Modifier.fillMaxSize()) {
                            if (route == "welcome") {
                                // A replay starts at its first artwork. Only a currently open tour restores its step.
                                WelcomeTour(initialInterests = model.interests, saving = model.savingInterests,
                                    failedInterests = model.failedInterests) { choices ->
                                    if (model.tourComplete) submittedChoices = choices.toList()
                                    model.updateInterests(choices, finishTour = true)
                                }
                            } else holder.SaveableStateProvider(page.key) {
                                when {
                                    route == "settings" -> Settings(model, repository, library, ::back, { navigate("welcome", "", "") },
                                        { feedback = true }, { work -> action(work) })
                                    route == "creators" -> CreatorDirectory(repository, library, ::back,
                                        { creator -> model.retain(creator); navigate("creator", creator.id, creator.name) })
                                    route == "issue" -> DailyIssueScreen(repository, library, subject, ::back, ::open)
                                    route == "deck" -> CollectionPage(repository, library, subject, ::back,
                                        ::open, { work -> action(work) })
                                    route.substringBefore('/') in listOf("facet", "model", "creator") -> {
                                        Column {
                                            Heading(if (route.substringBefore('/') == "facet") facetName(subject, title) else title, back = ::back)
                                            if (route == "creator") {
                                                val creator = library.creators.firstOrNull { it.id == subject } ?: model.creator(subject) ?: Creator(subject, title)
                                                val isSaved = library.creators.any { it.id == subject }
                                                var confirmHide by remember { mutableStateOf(false) }
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                TextButton(onClick = { action { repository.saveCreator(creator, !isSaved) } },
                                                    modifier = Modifier.padding(horizontal = 12.dp)) {
                                                    Icon(if (isSaved) Icons.Outlined.Bookmark else Icons.Outlined.BookmarkBorder, null)
                                                    Spacer(Modifier.width(6.dp))
                                                    Text(stringResource(if (isSaved) R.string.reader_unsave_creator else R.string.reader_save_creator))
                                                }
                                                IconButton(onClick = { confirmHide = true }) { Icon(Icons.Outlined.VisibilityOff, stringResource(R.string.discover_hide_creator)) }
                                                }
                                                if (confirmHide) AlertDialog(onDismissRequest = { confirmHide = false },
                                                    title = { Text(stringResource(R.string.discover_hide_creator)) }, text = { Text(creator.name) },
                                                    confirmButton = { TextButton(onClick = {
                                                        confirmHide = false; action { repository.hideCreator(creator, true); back() }
                                                    }) { Text(stringResource(R.string.discover_hide_creator)) } },
                                                    dismissButton = { TextButton(onClick = { confirmHide = false }) { Text(stringResource(R.string.discover_cancel)) } })
                                            }
                                            val category = route.substringAfter('/', "").ifBlank { null }
                                            val query = FeedQuery(kind = category, facet = subject.takeIf { route.substringBefore('/') == "facet" },
                                                modelFamily = subject.takeIf { route.substringBefore('/') == "model" }, creator = subject.takeIf { route == "creator" })
                                            RemoteWall(model, repository, query, library, ::open, { block -> action(block) })
                                        }
                                    }
                                    page.tab == "home" -> Home(model, repository, library, { navigate("settings", "", "") }, ::navigate, ::open, { block -> action(block) })
                                    page.tab == "search" -> Search(model, repository, library, ::navigate, ::open, { block -> action(block) })
                                    else -> Saved(repository, library, ::navigate, { tab = "home" }, ::open, onOpenVersion, { block -> action(block) })
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (feedback) FeedbackSheet(onDismiss = { feedback = false })
}

@Composable
internal fun EmptyState(message: String, modifier: Modifier = Modifier, retry: (() -> Unit)? = null) {
    Column(modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (retry != null) OutlinedButton(onClick = retry) { Text(stringResource(R.string.discover_retry)) }
    }
}

internal fun Context.copyPrompt(value: String) {
    requireNotNull(getSystemService(ClipboardManager::class.java)).setPrimaryClip(ClipData.newPlainText("Prompt", value))
}

internal fun Context.visit(path: String) {
    val prefix = if (resources.configuration.locales[0].language == "zh") "/zh" else ""
    openPage("https://prompix.ai$prefix/$path")
}

internal fun Context.openPage(url: String) {
    CustomTabsIntent.Builder().build().launchUrl(this, Uri.parse(url))
}
