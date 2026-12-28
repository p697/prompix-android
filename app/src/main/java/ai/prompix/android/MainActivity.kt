package ai.prompix.android

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewTreeObserver
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.togetherWith
import androidx.activity.ComponentActivity
import androidx.core.view.WindowCompat
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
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
import ai.prompix.android.data.contentLocale
import ai.prompix.android.discover.GalleryWallMemory
import ai.prompix.android.discover.LocalGalleryWallMemory
import ai.prompix.android.discover.Explore
import ai.prompix.android.discover.LocalPageFoot
import ai.prompix.android.discover.DailyIssueScreen
import ai.prompix.android.letter.LetterDesk
import ai.prompix.android.reader.EarlyDetail
import ai.prompix.android.reader.Reader
import ai.prompix.android.reader.ReaderSnapshot
import kotlinx.coroutines.async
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
        // The pages carry their own ground down to the window's edge; the system would lay a white bar over it.
        if (android.os.Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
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
        // The system keeps its opening picture until the first frame is drawn, and that one should be a gallery with works in it.
        val content = findViewById<View>(android.R.id.content)
        val latest = SystemClock.uptimeMillis() + 600
        content.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                if (!opened && SystemClock.uptimeMillis() < latest) return false
                content.viewTreeObserver.removeOnPreDrawListener(this)
                return true
            }
        })
        setContent {
            val separatingHinge by hinge.collectAsStateWithLifecycle(initialValue = null)
            var appearance by remember { mutableStateOf(getSharedPreferences("explore", MODE_PRIVATE).getString("theme", "system") ?: "system") }
            var dark by remember { mutableStateOf<Boolean?>(null) }
            // A page on its own ground has light signs in either theme, except over a pale picture.
            var pageSigns by remember { mutableStateOf<Boolean?>(null) }
            val lightSigns = pageSigns ?: dark
            LaunchedEffect(lightSigns, dark) {
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                lightSigns?.let { controller.isAppearanceLightStatusBars = !it }
                (if (pageSigns != null) true else dark)?.let { controller.isAppearanceLightNavigationBars = !it }
            }
            PrompixTheme(appearance, onDarkChanged = { dark = it }) {
                Surface(Modifier.fillMaxSize()) {
                    Gallery(repository, incoming, separatingHinge, { incoming = null }, { appearance = it }, { pageSigns = it }, { opened = true })
                }
            }
        }
    }

    private var opened = false
    /** Asked when a finger comes down: whether the page on top has just made room for the one below. */
    internal var giveWay: (() -> Boolean)? = null
    private var held: ArrayList<MotionEvent>? = null

    /** The page below is on top only a frame later, so what the finger does until then is kept for it. */
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        held?.let { it += MotionEvent.obtain(event); return true }
        if (event.actionMasked != MotionEvent.ACTION_DOWN || giveWay?.invoke() != true) return super.dispatchTouchEvent(event)
        held = arrayListOf(MotionEvent.obtain(event))
        val view = window.decorView
        view.postOnAnimation { view.postOnAnimation {
            val events = held.orEmpty()
            held = null
            events.forEach { super.dispatchTouchEvent(it); it.recycle() }
        } }
        return true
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
private class GallerySession(private val repository: PrompixRepository) : ViewModel() {
    val library = repository.library.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val cards = mutableStateMapOf<String, Work>()
    val details = mutableStateMapOf<String, ReaderSnapshot>()
    val origins = mutableStateMapOf<String, String>()
    val fromHome = mutableStateMapOf<String, Boolean>()
    private val early = HashMap<String, EarlyDetail>()

    /** Asks for a work before its page exists. The page takes the answer once and asks for itself from then on. */
    fun askEarly(route: String, work: Work) {
        val revision = work.revision.takeIf(String::isNotBlank)
        val locale = contentLocale()
        // The finger that came down on the card has asked already.
        if (early[route]?.let { it.revision == revision && it.locale == locale && android.os.SystemClock.elapsedRealtime() - it.asked < 30_000 } == true) return
        dropEarly(route)
        early[route] = EarlyDetail(revision, locale, viewModelScope.async { runCatching { repository.detail(work.id, revision, locale) } })
    }
    /** Only the last card touched is worth waiting for. */
    fun expect(work: Work) {
        if (work.sample != null) return
        val route = "work/" + work.id
        expected?.takeIf { it != route }?.let(::dropEarly)
        expected = route
        askEarly(route, work)
    }
    private var expected: String? = null
    fun takeEarly(route: String): EarlyDetail? = early.remove(route)
    fun dropEarly(route: String) { early.remove(route)?.answer?.cancel() }
}

@Composable
private fun Gallery(repository: PrompixRepository, incoming: String?, hinge: android.graphics.Rect?, consume: () -> Unit, onTheme: (String) -> Unit,
                    onSigns: (Boolean?) -> Unit, onOpened: () -> Unit) {
    var stack by rememberSaveable { mutableStateOf<List<String>>(arrayListOf("gallery")) }
    val session = viewModel<GallerySession> { GallerySession(repository) }
    val held = session.library.collectAsStateWithLifecycle()
    if (held.value == null) return
    val cards = session.cards
    val origins = session.origins
    val wallMemory = rememberSaveable(saver = GalleryWallMemory.Saver) { GalleryWallMemory() }
    val anchor = remember { ArtworkAnchor() }
    val desk = remember {
        LetterDesk(origin = { route -> origins[route]?.let { ArtworkKey(it, route.split('/')[1]) } }) {
            if (stack.size > 1) stack = ArrayList(stack.dropLast(1))
        }
    }
    fun open(work: Work, from: String, version: String? = null, home: Boolean = false) {
        val route = workRoute(work.id, version, work.sample)
        // Two fingers may come down on two cards at once. Only the page on top opens another.
        if (route == stack.last() || desk.single && from != stack.last()) return
        if (cards[route]?.revision != work.revision) session.details.remove(route)
        cards[route] = work
        session.fromHome[route] = home && version == null && work.revision.isNotBlank()
        if (version == null && work.sample == null) session.askEarly(route, work)
        val anchored = anchor.matches(from, work.id)
        if (anchored) origins[route] = from else origins.remove(route)
        desk.open(route, if (anchored) ArtworkKey(from, work.id) else null)
        stack = ArrayList(stack.filter { it != route } + route)
    }
    fun back() = desk.close(stack.last())
    if (stack.size > 1) SideEffect(onOpened)
    val touches = LocalActivity.current as? MainActivity
    DisposableEffect(touches) {
        touches?.giveWay = { desk.giveWay(stack.last()) }
        onDispose { touches?.giveWay = null }
    }
    LaunchedEffect(incoming) {
        if (incoming != null) {
            if (stack.last() != incoming) {
                origins.remove(incoming)
                session.fromHome.remove(incoming)
                desk.open(incoming, null)
                stack = ArrayList(stack.filter { it != incoming } + incoming)
            }
            consume()
        }
    }
    val motion = rememberMotionEnabled()
    var leftInWindow by remember { mutableFloatStateOf(0f) }
    val room = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
    BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned { leftInWindow = it.positionInWindow().x }) {
        val density = LocalDensity.current
        val layout = LocalLayoutDirection.current
        val edge = with(density) { room.getLeft(density, layout).toDp() }
        val width = maxWidth - edge - with(density) { room.getRight(density, layout).toDp() }
        val left = hinge?.let { with(density) { (it.left - leftInWindow).toDp() } - edge }
        val gap = hinge?.let { with(density) { it.width().toDp() } } ?: 0.dp
        val canSplitAtHinge = left != null && left >= 280.dp && width - left - gap >= 280.dp
        val wide = canSplitAtHinge || width >= 840.dp
        val split = if (canSplitAtHinge && left != null) {
            if (layout == LayoutDirection.Rtl) width - left - gap else left
        } else null
        val strategy = remember(wide, split, gap, motion, desk) { GalleryLayout(wide, desk, split, gap, motion) }
        val upright = maxWidth < 600.dp && maxWidth < maxHeight
        SideEffect { desk.single = !wide; desk.folds = motion && !wide && upright }
        val signs = if (wide) null else desk.lightSigns(stack)
        LaunchedEffect(signs) { onSigns(signs) }
        // A page is made once for as long as the stack stands, so what changes under it is read inside it.
        val nowMotion by rememberUpdatedState(motion)
        val nowWide by rememberUpdatedState(wide)
        // Pages on the desk move themselves, and the panes of a wide window animate inside their scene.
        val still = EnterTransition.None togetherWith ExitTransition.None
        NavDisplay(
            backStack = stack,
            modifier = if (wide) Modifier.windowInsetsPadding(room) else Modifier,
            onBack = ::back,
            sceneStrategy = strategy,
            transitionSpec = { still },
            popTransitionSpec = { still },
            predictivePopTransitionSpec = { still },
            entryProvider = { route ->
                NavEntry(route) {
                    val library = held.value ?: return@NavEntry
                    val motion = nowMotion
                    val wide = nowWide
                    DisposableEffect(route) {
                        onDispose {
                            if (route !in stack) {
                                cards.remove(route)
                                session.details.remove(route)
                                session.fromHome.remove(route)
                                session.dropEarly(route)
                                desk.forget(route)
                                origins.remove(route)?.let { from ->
                                    desk.posters.release(from, route.substringAfter('/').substringBefore('/'))
                                }
                            }
                        }
                    }
                    CompositionLocalProvider(
                        LocalGalleryWallMemory provides wallMemory,
                        LocalGalleryBackEnabled provides (route == stack.last()),
                        LocalGalleryMotionEnabled provides motion,
                        LocalGalleryTwoPane provides wide,
                        LocalArtworkNavigation provides if (wide) null else
                            ArtworkNavigation(route, origins[route], desk.posters, desk.places, session::expect) { id, action -> anchor.open(route, id, action) }
                    ) {
                        // A work's page reaches every edge of the window. Every other page stays clear of the system's signs.
                        val bounds = when {
                            route.startsWith("work/") -> Modifier
                            wide -> Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
                            // Their lists run on under the system's signs and end above them.
                            else -> Modifier.background(MaterialTheme.colorScheme.surface)
                                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                        }
                        val foot = if (wide) 0.dp else WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                        CompositionLocalProvider(LocalPageFoot provides foot) { Box(Modifier.fillMaxSize().then(bounds)) {
                            when {
                                route == "gallery" -> Explore(repository, library, { open(it, route) }, onTheme, onOpened,
                                    onHome = { open(it, route, home = true) }) { work, version ->
                                    open(work, route, version)
                                }
                                route.startsWith("daily/") -> DailyIssueScreen(repository, library, route.substringAfter('/'),
                                    ::back, { open(it, route) })
                                else -> {
                                    val id = route.substringAfter('/').substringBefore('/')
                                    val parts = route.split('/')
                                    val sample = parts.getOrNull(3)?.toIntOrNull()
                                    Reader(cards[route] ?: Work(id = id, sample = sample), repository, library, ::back,
                                        { open(it, route) }, initialVersionId = parts.getOrNull(2)?.ifEmpty { null },
                                        initialDetail = session.details[route], fromHome = session.fromHome[route] == true,
                                        onResolved = { snapshot ->
                                            if (snapshot == null) session.details.remove(route)
                                            else if (route in stack) session.details[route] = snapshot
                                        }, early = { session.takeEarly(route) })
                                }
                            }
                        } }
                    }
                }
            }
        )
    }
}
