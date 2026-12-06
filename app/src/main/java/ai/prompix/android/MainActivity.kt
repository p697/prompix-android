package ai.prompix.android

import android.content.Intent
import android.os.Bundle
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.navigationevent.NavigationEvent
import androidx.activity.ComponentActivity
import androidx.core.view.WindowCompat
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalDensity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import kotlinx.coroutines.flow.map
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.ui.NavDisplay
import ai.prompix.android.data.PrompixRepository
import ai.prompix.android.data.Work
import ai.prompix.android.discover.GalleryWallMemory
import ai.prompix.android.discover.LocalGalleryWallMemory
import ai.prompix.android.discover.Explore
import ai.prompix.android.discover.DailyIssueScreen
import ai.prompix.android.reader.Reader
import ai.prompix.android.reader.ReaderSnapshot
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private var incoming by mutableStateOf<String?>(null)
    private val repository get() = (application as PrompixApplication).repository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val transparent = android.graphics.Color.TRANSPARENT
        val style = SystemBarStyle.auto(transparent, transparent)
        enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
        if (savedInstanceState == null) accept(intent)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                try {
                    repository.syncRemovals()
                    repository.refreshSavedPreviews()
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    android.util.Log.w("Prompix", "Catalogue refresh failed: " + error.javaClass.simpleName)
                    // The next foreground visit resumes from the last committed checkpoint.
                }
            }
        }
        val hinge = WindowInfoTracker.getOrCreate(this).windowLayoutInfo(this).map { layout ->
            layout.displayFeatures.filterIsInstance<FoldingFeature>().firstOrNull {
                it.isSeparating && it.orientation == FoldingFeature.Orientation.VERTICAL
            }?.bounds
        }
        setContent {
            val separatingHinge by hinge.collectAsStateWithLifecycle(initialValue = null)
            var appearance by remember { mutableStateOf(getSharedPreferences("explore", MODE_PRIVATE).getString("theme", "system") ?: "system") }
            PrompixTheme(appearance, onDarkChanged = { dark ->
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }) {
                Surface(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxSize().windowInsetsPadding(
                        WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
                    )) {
                        Gallery(repository, incoming, separatingHinge, { incoming = null }, { appearance = it })
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        accept(intent)
    }

    private fun accept(intent: Intent) {
        if (intent.action != Intent.ACTION_VIEW) return
        incoming = intent.dataString?.let(::galleryRouteFromLink)
    }
}

/** One current library snapshot for both sides of navigation. Prompt bodies stay out of the saved-state Bundle. */
private class GallerySession(repository: PrompixRepository) : ViewModel() {
    val library = repository.library.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val cards = mutableStateMapOf<String, Work>()
    val details = mutableStateMapOf<String, ReaderSnapshot>()
    val origins = mutableStateMapOf<String, String>()
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun Gallery(repository: PrompixRepository, incoming: String?, hinge: android.graphics.Rect?, consume: () -> Unit, onTheme: (String) -> Unit) {
    var stack by rememberSaveable { mutableStateOf<List<String>>(arrayListOf("gallery")) }
    val session = viewModel<GallerySession> { GallerySession(repository) }
    val library = session.library.collectAsStateWithLifecycle().value ?: return
    val cards = session.cards
    val origins = session.origins
    val wallMemory = rememberSaveable(saver = GalleryWallMemory.Saver) { GalleryWallMemory() }
    val anchor = remember { ArtworkAnchor() }
    val posters = remember { ArtworkPosters() }
    fun open(work: Work, from: String, version: String? = null) {
        val route = if (version == null) "work/" + work.id else "work/" + work.id + "/" + version
        if (route == stack.last()) return
        if (cards[route]?.revision != work.revision) session.details.remove(route)
        cards[route] = work
        if (anchor.matches(from, work.id)) origins[route] = from else origins.remove(route)
        stack = ArrayList(stack.filter { it != route } + route)
    }
    fun back() {
        if (stack.size > 1) stack = ArrayList(stack.dropLast(1))
    }
    LaunchedEffect(incoming) {
        if (incoming != null) {
            if (stack.last() != incoming) {
                origins.remove(incoming)
                stack = ArrayList(stack.filter { it != incoming } + incoming)
            }
            consume()
        }
    }
    val motion = rememberMotionEnabled()
    var leftInWindow by remember { mutableFloatStateOf(0f) }
    BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned { leftInWindow = it.positionInWindow().x }) {
        val density = LocalDensity.current
        val left = hinge?.let { with(density) { (it.left - leftInWindow).toDp() } }
        val gap = hinge?.let { with(density) { it.width().toDp() } } ?: 0.dp
        val canSplitAtHinge = left != null && left >= 280.dp && maxWidth - left - gap >= 280.dp
        val wide = canSplitAtHinge || maxWidth >= 840.dp
        val split = if (canSplitAtHinge && left != null) {
            if (LocalLayoutDirection.current == LayoutDirection.Rtl) maxWidth - left - gap else left
        } else null
        val strategy = remember(wide, split, gap, motion) { GalleryLayout(wide, split, gap, motion) }
        val direction = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
        SharedTransitionLayout(Modifier.fillMaxSize()) {
            val shared = this
            NavDisplay(
                backStack = stack,
                onBack = ::back,
                sceneStrategy = strategy,
                transitionSpec = { galleryPush(motion && !wide, direction) },
                popTransitionSpec = { galleryPop(motion && !wide, direction) },
                predictivePopTransitionSpec = { edge ->
                    galleryPop(motion && !wide, if (edge == NavigationEvent.EDGE_RIGHT) -1 else 1)
                },
                entryProvider = { route ->
                    NavEntry(route) {
                        // Keep the outgoing card through the entire pop, including a cancelled back gesture.
                        DisposableEffect(route) {
                            onDispose {
                                if (route !in stack) {
                                    cards.remove(route)
                                    session.details.remove(route)
                                    origins.remove(route)?.let { from ->
                                        posters.release(from, route.substringAfter('/').substringBefore('/'))
                                    }
                                }
                            }
                        }
                        CompositionLocalProvider(
                            LocalGalleryWallMemory provides wallMemory,
                            LocalGalleryBackEnabled provides (route == stack.last()),
                            LocalGalleryMotionEnabled provides motion,
                            LocalGalleryTwoPane provides wide,
                            LocalArtworkNavigation provides if (motion && !wide)
                                ArtworkNavigation(shared, route, origins[route], posters) { id, action -> anchor.open(route, id, action) } else null
                        ) {
                            val entryInsets = if (route.startsWith("work/")) Modifier else
                                Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
                            Box(Modifier.fillMaxSize().then(entryInsets)) {
                                when {
                                    route == "gallery" -> Explore(repository, library, { open(it, route) }, onTheme) { work, version ->
                                        open(work, route, version)
                                    }
                                    route.startsWith("daily/") -> DailyIssueScreen(repository, library, route.substringAfter('/'),
                                        ::back, { open(it, route) })
                                    else -> {
                                        val id = route.substringAfter('/').substringBefore('/')
                                        Reader(cards[route] ?: Work(id = id), repository, library, ::back,
                                            { open(it, route) }, initialVersionId = route.split('/').getOrNull(2),
                                            initialDetail = session.details[route],
                                            onResolved = { snapshot ->
                                                if (snapshot == null) session.details.remove(route)
                                                else if (route in stack) session.details[route] = snapshot
                                            })
                                    }
                                }
                            }
                        }
                    }
                }
            )
        }
    }
}
