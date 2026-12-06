package ai.prompix.android.discover

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import ai.prompix.android.R
import ai.prompix.android.data.FeedTransport
import ai.prompix.android.data.LibraryDatabase
import ai.prompix.android.data.LibraryState
import ai.prompix.android.data.PrompixRepository
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class DailyIssueReturnTest {
    @get:Rule val compose = createComposeRule()

    @Test fun returningShowsTheScrolledIssueWhileRevalidatingAndDropsItOnForbidden() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = "issue-return-" + UUID.randomUUID()
        val db = LibraryDatabase(context, database)
        val requests = AtomicInteger()
        val checking = CountDownLatch(1)
        val release = CountDownLatch(1)
        val date = LocalDate.now().toString()
        val items = JSONArray()
        repeat(25) { index ->
            items.put(JSONObject().put("id", "test-issue-$index").put("kind", "image").put("revision", "a".repeat(64))
                .put("title", "Study $index"))
        }
        val body = JSONObject().put("schemaVersion", 3).put("date", date).put("title", "Edition")
            .put("theme", JSONObject().put("en", "Edition")).put("items", items).toString()
        val transport = FeedTransport(OkHttpClient.Builder().addInterceptor { chain ->
            val status = if (requests.incrementAndGet() == 1) 200 else {
                checking.countDown()
                check(release.await(20, TimeUnit.SECONDS))
                403
            }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(status).message("Fixture")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }.build())
        val repo = PrompixRepository(context, db, transport)
        try {
            compose.setContent {
                val entries = rememberSaveableStateHolder()
                var reading by remember { mutableStateOf(false) }
                MaterialTheme {
                    Box(Modifier.size(360.dp, 460.dp)) {
                        if (reading) TextButton(onClick = { reading = false }) { Text("Back to issue") }
                        else entries.SaveableStateProvider("issue") {
                            DailyIssueScreen(repo, LibraryState(), date, {}, { reading = true })
                        }
                    }
                }
            }
            compose.waitUntil(5_000) { compose.onAllNodesWithText("Edition").fetchSemanticsNodes().isNotEmpty() }
            compose.onNode(hasScrollAction()).performScrollToKey("test-issue-14")
            val card = compose.onNodeWithText("Study 14")
            val position = card.getUnclippedBoundsInRoot()
            card.performClick()
            compose.onNodeWithText("Back to issue").performClick()
            // Drive the Compose return frame before observing the LaunchedEffect on OkHttp's thread.
            // The held response guarantees these pixels and coordinates came from the retained issue.
            assertEquals(position, card.getUnclippedBoundsInRoot())
            compose.waitUntil(5_000) { checking.count == 0L }
            release.countDown()
            val error = context.getString(R.string.discover_load_error)
            compose.waitUntil(5_000) { compose.onAllNodesWithText(error).fetchSemanticsNodes().isNotEmpty() }
            card.assertDoesNotExist()
        } finally {
            release.countDown()
            db.close()
            context.deleteDatabase(database)
        }
    }
}
