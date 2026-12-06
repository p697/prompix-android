package ai.prompix.android

import android.graphics.Bitmap
import coil3.asImage
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.ui.NavDisplay
import androidx.navigationevent.NavigationEvent
import androidx.navigationevent.NavigationEventInput
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ArtworkReturnTest {
    @get:Rule val compose = createComposeRule()

    private class Gesture : NavigationEventInput() {
        fun start() = dispatchOnBackStarted(NavigationEvent(swipeEdge = NavigationEvent.EDGE_LEFT))
        fun drag() = dispatchOnBackProgressed(NavigationEvent(swipeEdge = NavigationEvent.EDGE_LEFT, progress = .55f))
        fun cancel() = dispatchOnBackCancelled()
        fun commit() = dispatchOnBackCompleted()
    }

    @OptIn(ExperimentalSharedTransitionApi::class)
    @Test fun cancelledBackKeepsReaderAndCommittedBackRestoresOriginalArtwork() {
        val gesture = Gesture()
        var pops = 0
        lateinit var gallery: LazyListState
        compose.setContent {
            val activity = LocalActivity.current as ComponentActivity
            DisposableEffect(activity) {
                activity.navigationEventDispatcher.addInput(gesture)
                onDispose { activity.navigationEventDispatcher.removeInput(gesture) }
            }
            var stack by remember { mutableStateOf(listOf("gallery")) }
            val anchor = remember { ArtworkAnchor() }
            val poster = remember { Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).asImage() }
            var source by remember { mutableStateOf<String?>(null) }
            SharedTransitionLayout {
                val shared = this
                NavDisplay(backStack = stack, onBack = { pops++; stack = stack.dropLast(1) },
                    sceneStrategy = GalleryLayout(false),
                    transitionSpec = { galleryPush(true, 1) },
                    popTransitionSpec = { galleryPop(true, 1) },
                    predictivePopTransitionSpec = { galleryPop(true, 1) },
                    entryProvider = { route -> NavEntry(route) {
                        CompositionLocalProvider(LocalArtworkNavigation provides ArtworkNavigation(shared, route, source) {
                            id, action -> anchor.open(route, id, action)
                        }) {
                            if (route == "gallery") {
                                gallery = rememberLazyListState()
                                LazyColumn(Modifier.fillMaxSize().testTag("gallery"), state = gallery) {
                                    items(80, key = { it }) { index ->
                                        val id = "work-$index"
                                        val open = artworkOpen(id, poster) {
                                            source = route.takeIf { anchor.matches(it, id) }
                                            stack = stack + id
                                        }
                                        Box(Modifier.fillMaxWidth().height(120.dp).workArtworkSource(id)
                                            .background(Color.Blue).testTag(id).clickable(onClick = open))
                                    }
                                }
                            } else Box(Modifier.fillMaxSize().workArtworkDestination(route)
                                .background(Color.Blue).testTag("reader"))
                        }
                    } })
            }
        }
        compose.onNodeWithTag("gallery").performScrollToIndex(24)
        val position = compose.runOnIdle { gallery.firstVisibleItemIndex to gallery.firstVisibleItemScrollOffset }
        compose.onNodeWithTag("work-24").performClick()
        compose.onNodeWithTag("reader").assertIsDisplayed()
        compose.runOnIdle { gesture.start() }
        compose.runOnIdle { gesture.drag() }
        compose.onNodeWithTag("work-24").assertExists()
        compose.runOnIdle { gesture.cancel() }
        compose.onNodeWithTag("reader").assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, pops); gesture.start() }
        compose.runOnIdle { gesture.drag() }
        compose.runOnIdle { gesture.commit() }
        compose.onNodeWithTag("work-24").assertIsDisplayed()
        compose.onNodeWithTag("reader").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(1, pops)
            assertEquals(position, gallery.firstVisibleItemIndex to gallery.firstVisibleItemScrollOffset)
        }
    }
}
