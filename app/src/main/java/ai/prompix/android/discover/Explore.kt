package ai.prompix.android.discover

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
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import ai.prompix.android.LocalArtworkSourcesEnabled
import ai.prompix.android.LocalGalleryMotionEnabled
import ai.prompix.android.galleryPush
import ai.prompix.android.galleryPop
import ai.prompix.android.gallerySwitch
import ai.prompix.android.galleryTurn
import androidx.activity.compose.BackHandler
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.staggeredgrid.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.semantics.Role
import ai.prompix.android.letter.Grounds
import ai.prompix.android.letter.PLAIN_GROUND
import androidx.compose.ui.BiasAlignment
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import androidx.compose.ui.zIndex
import androidx.lifecycle.viewmodel.compose.viewModel
import ai.prompix.android.R
import ai.prompix.android.LocalGalleryBackEnabled
import ai.prompix.android.data.*
import ai.prompix.android.reader.FeedbackSheet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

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

/**
 * The room the rail takes. Only a tab's own page gives way to it, and it keeps that room while the rail fades, so neither
 * page moves during a change. Written and read while laying out, it is never a frame late.
 */
private class RailRoom {
    var taken by mutableIntStateOf(0)

    fun rail(shown: Boolean) = Modifier.layout { measurable, constraints ->
        val rail = measurable.measure(constraints)
        if (shown) taken = rail.width
        layout(rail.width, rail.height) { rail.place(0, 0) }
    }

    fun page() = Modifier.layout { measurable, constraints ->
        val page = measurable.measure(constraints.offset(-taken, 0))
        layout(constraints.maxWidth, constraints.maxHeight) { page.placeRelative(taken, 0) }
    }.fillMaxSize()
}

/** Changes when the place one is in is tapped again. */
internal val LocalPageAgain = compositionLocalOf { 0 }

@Composable
fun Explore(repository: PrompixRepository, library: LibraryState, onOpen: (Work) -> Unit, onTheme: (String) -> Unit,
            onOpened: () -> Unit = {}, onHome: (Work) -> Unit = onOpen,
            onOpenVersion: (Work, String) -> Unit = { work, _ -> onOpen(work) }) {
    val context = LocalContext.current
    val model: ExploreModel = viewModel(factory = remember(repository, context) { ExploreModel.factory(repository, context) })
    if (!model.opened) return
    LaunchedEffect(Unit) { onOpened() }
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
    fun open(work: Work) = onOpen(work)
    LaunchedEffect(model.theme) { onTheme(model.theme) }
    val effectiveRoute = if (model.tourComplete) route else "welcome"
    val destination = if (effectiveRoute.isEmpty()) ExploreDestination(tab, "", "", "", 0)
        else ExploreDestination(tab, effectiveRoute, subject, title, 1 + trail.size / 3)
    val motion = LocalGalleryMotionEnabled.current
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
    val activeEntry = LocalGalleryBackEnabled.current
    var finishing by remember { mutableStateOf(false) }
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
        (route != "welcome" || !model.savingInterests && !finishing)) {
        if (route.isNotEmpty()) {
            submittedChoices = null
            back()
        } else tab = "home"
    }
    val showTabs = effectiveRoute.isEmpty()
    val railRoom = remember { RailRoom() }
    val tabsEnter = if (motion) fadeIn(tween(220)) else EnterTransition.None
    val tabsExit = if (motion) fadeOut(tween(180)) else ExitTransition.None
    val barScroll = rememberBarScroll()
    LaunchedEffect(destination.key) { barScroll.show() }
    // Counts the taps on the place one is in already: its page goes back to its top.
    var again by remember { mutableIntStateOf(0) }
    // Kept as one function for the whole life of the bar, so it has to ask for the present state.
    val canPick by rememberUpdatedState(showTabs)
    val pick = remember { { id: String -> if (canPick) { if (tab == id) { again++; barScroll.show() } else tab = id } } }
    val ground = MaterialTheme.colorScheme.background
    // The first page of the gallery is asked for while the introduction still covers it.
    if (effectiveRoute == "welcome") AwaitHome(model, repository, library)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 720.dp
        val systemFoot = LocalPageFoot.current
        val foot = if (!wide && showTabs) systemFoot + GalleryBarRoom else systemFoot
        Box(Modifier.fillMaxSize()) {
            // Measured before the pages and drawn above them.
            if (wide) AnimatedVisibility(showTabs, Modifier.zIndex(1f).then(railRoom.rail(shown = showTabs)),
                enter = tabsEnter, exit = tabsExit) {
                NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
                    Spacer(Modifier.height(20.dp))
                    for (place in galleryPlaces) RailPlace(place, tab == place.id) { pick(place.id) }
                }
            }
            AnimatedContent(destination, modifier = Modifier.fillMaxSize().nestedScroll(barScroll),
                    contentKey = { it.key }, label = "Gallery section",
                    transitionSpec = {
                        when {
                            initialState.route == "welcome" || targetState.route == "welcome" -> galleryTurn(motion)
                            targetState.depth > initialState.depth -> galleryPush(motion, direction)
                            targetState.depth < initialState.depth -> galleryPop(motion, direction)
                            else -> gallerySwitch(motion)
                        }
                    }
                ) { page ->
                    val current = page.key == destination.key
                    val (_, route, subject, title) = page
                    CompositionLocalProvider(LocalArtworkSourcesEnabled provides current,
                        LocalGalleryBackEnabled provides (activeEntry && current),
                        LocalPageFoot provides if (!wide && page.depth == 0) systemFoot + GalleryBarRoom else systemFoot,
                        LocalPageAgain provides if (current) again else 0) {
                        Box((if (wide && page.depth == 0) railRoom.page() else Modifier.fillMaxSize()).background(ground)
                            .windowInsetsPadding(WindowInsets.ime)) {
                            if (route == "welcome") {
                                // A replay starts at its first artwork. Only a currently open tour restores its step.
                                Box(Modifier.padding(bottom = LocalPageFoot.current)) { WelcomeTour(initialInterests = model.interests, saving = model.savingInterests || finishing,
                                    failedInterests = model.failedInterests, onChoose = model::prepareHome) { choices ->
                                    finishing = true
                                    scope.launch {
                                        try {
                                            // Rather a moment more here than a gallery of empty frames.
                                            withTimeoutOrNull(450) { model.prepareHome(choices) }
                                            if (model.tourComplete) submittedChoices = choices.toList()
                                            model.updateInterests(choices, finishTour = true)
                                        } finally { finishing = false }
                                    }
                                } }
                            } else holder.SaveableStateProvider(page.key) {
                                when {
                                    route == "settings" -> Settings(model, repository, library, ::back, { navigate("welcome", "", "") },
                                        { feedback = true }, { work -> action(work) })
                                    route == "creators" -> CreatorDirectory(repository, library, ::back,
                                        { creator -> model.retain(creator); navigate("creator", creator.id, creator.name) })
                                    route == "issue" -> DailyIssueScreen(repository, library, subject, ::back, ::open, model.openedIssue)
                                    route == "deck" -> CollectionPage(repository, library, subject, ::back,
                                        ::open, { work -> action(work) })
                                    route.substringBefore('/') in listOf("facet", "model", "creator") -> {
                                        NamedWall(model, repository, library, route, subject, title, ::back, ::open, { block -> action(block) })
                                    }
                                    page.tab == "home" -> Home(model, repository, library, { navigate("settings", "", "") }, ::navigate, ::open, { block -> action(block) },
                                        onHome, onOpenVersion)
                                    page.tab == "search" -> Search(model, repository, library, ::navigate, ::open, { block -> action(block) })
                                    else -> Saved(repository, library, ::navigate, { tab = "home" }, ::open, onOpenVersion, { block -> action(block) })
                                }
                            }
                        }
                    }
                }
            if (!wide) GalleryBar(tab, shown = showTabs && !barScroll.away, ground = effectiveRoute != "welcome", systemFoot, pick,
                Modifier.align(Alignment.BottomCenter))
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = foot))
        }
    }
    if (feedback) FeedbackSheet(onDismiss = { feedback = false })
}

/** Everything under one word, by one model or by one person. The name is the first piece of the wall and holds what can be done with it. */
@Composable
private fun NamedWall(model: ExploreModel, repository: PrompixRepository, library: LibraryState, route: String, subject: String, title: String,
                      back: () -> Unit, open: (Work) -> Unit, action: Action) {
    val type = route.substringBefore('/')
    val category = route.substringAfter('/', "").ifBlank { null }
    var sort by rememberSaveable { mutableStateOf("heat") }
    var kind by rememberSaveable { mutableStateOf("") }
    val query = FeedQuery(kind = category ?: kind.ifBlank { null }, facet = subject.takeIf { type == "facet" }, modelFamily = subject.takeIf { type == "model" },
        creator = subject.takeIf { type == "creator" }, sort = sort.takeIf { type != "creator" })
    val creator = if (type != "creator") null else
        library.creators.firstOrNull { it.id == subject } ?: model.creator(subject) ?: Creator(subject, title)
    val facet = if (type == "creator") null else knownFacet(model, repository, library, category, type, subject)
    val name = if (type == "facet") facetName(subject, title) else title
    val place = remember { NamePlace() }
    var confirmHide by remember { mutableStateOf(false) }
    // The colour the name was tapped in, or that of the first work here. Once found it stays.
    val tapped = Grounds.known(facet?.coverUrl ?: creator?.previewUrl)?.ground
    val works = model.displayedWall(query).items
    val first = works.firstOrNull(library::visible)
    // The kinds a person has works of, from the first look at all of them.
    var kinds by rememberSaveable { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(works) {
        if (type == "creator" && kind.isEmpty() && works.isNotEmpty()) kinds = kindLabels.keys.filter { id -> id.isEmpty() || works.any { it.kind == id } }
    }
    var kept by rememberSaveable { mutableStateOf(tapped) }
    val found = groundOf(first)
    LaunchedEffect(found) { if (kept == null) kept = found }
    Column {
        WallBar(name, back, place) {
            if (creator != null) IconButton(onClick = { confirmHide = true }) {
                Icon(Icons.Outlined.VisibilityOff, stringResource(R.string.discover_hide_creator))
            }
        }
        CompositionLocalProvider(LocalNamePlace provides place) {
            RemoteWall(model, repository, query, library, open, action) {
                NameSheet(name, kept ?: found ?: PLAIN_GROUND, count = (facet?.count ?: creator?.count)?.takeIf { it > 0 },
                    lead = creator?.let { { CreatorFace(it, 60.dp) } }) {
                    if (creator != null) {
                        val saved = library.creators.any { it.id == subject }
                        val shade = MaterialTheme.colorScheme
                        Row(Modifier.padding(horizontal = 14.dp, vertical = 6.dp).fillMaxWidth().heightIn(min = 48.dp)
                            .background(if (saved) shade.surfaceContainerHigh else shade.inverseSurface)
                            .clickable(role = Role.Button) { action { repository.saveCreator(creator, !saved) } }.padding(horizontal = 12.dp),
                            Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
                            val ink = if (saved) shade.onSurface else shade.inverseOnSurface
                            Icon(if (saved) Icons.Outlined.Bookmark else Icons.Outlined.BookmarkBorder, null, Modifier.size(20.dp), tint = ink)
                            Text(stringResource(if (saved) R.string.reader_unsave_creator else R.string.reader_save_creator), color = ink,
                                style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    if (type != "creator") Chips(listOf("heat", "latest"), sort, { stringResource(sortLabels.getValue(it)) }, inset = 2.dp) { sort = it }
                    else if (kinds.size > 2) Chips(kinds, kind, { stringResource(kindLabels.getValue(it)) }, inset = 2.dp) { kind = it }
                }
            }
        }
    }
    if (confirmHide && creator != null) AlertDialog(onDismissRequest = { confirmHide = false },
        title = { Text(stringResource(R.string.discover_hide_creator)) }, text = { Text(creator.name) },
        confirmButton = { TextButton(onClick = {
            confirmHide = false; action { repository.hideCreator(creator, true); back() }
        }) { Text(stringResource(R.string.discover_hide_creator)) } },
        dismissButton = { TextButton(onClick = { confirmHide = false }) { Text(stringResource(R.string.discover_cancel)) } })
}

@Composable
internal fun EmptyState(message: String, modifier: Modifier = Modifier, retry: (() -> Unit)? = null) {
    Column(modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (retry != null) OutlinedButton(onClick = retry, shape = RectangleShape) { Text(stringResource(R.string.discover_retry)) }
    }
}

/** A list with nothing in it yet says so in the middle of its page. */
@Composable
internal fun LazyItemScope.EmptyPlace(message: String, action: String? = null, onAction: () -> Unit = {}) {
    Column(Modifier.fillParentMaxSize().padding(horizontal = 40.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp, BiasAlignment.Vertical(-.16f))) {
        Text(message, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        if (action != null) Button(onClick = onAction, shape = RectangleShape) { Text(action) }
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
