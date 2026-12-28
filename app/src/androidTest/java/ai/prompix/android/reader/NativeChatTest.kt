package ai.prompix.android.reader

import ai.prompix.android.R
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.os.Build
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NativeChatTest {
    @get:Rule val compose = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val component = ComponentName("com.openai.chatgpt", "ExampleActivity")
    private val prompt = "A + B? #100% & x=q\n画・☁️"
    private val launches = mutableListOf<Intent>()

    @Test fun onlyTheExplicitNativeComponentReceivesTheWholeText() {
        assertTrue(openNativeChat(prompt, component) { launches.add(it) })
        val intent = launches.single()
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals(component, intent.component)
        assertEquals(component.packageName, intent.`package`)
        if (Build.VERSION.SDK_INT >= 30) assertTrue(intent.flags and Intent.FLAG_ACTIVITY_REQUIRE_NON_BROWSER != 0)
        val uri = requireNotNull(intent.data)
        assertEquals("https", uri.scheme)
        assertEquals("chatgpt.com", uri.host)
        assertEquals("/", uri.path)
        assertEquals(setOf("q"), uri.queryParameterNames)
        assertTrue(uri.encodedQuery.orEmpty().startsWith("q=A%20%2B%20B%3F%20%23100%25%20%26%20x%3Dq%0A"))
        assertEquals("q=%21%27%28%29%2A", chatUrl("!'()*")?.encodedQuery)
        assertNull(uri.fragment)
        assertEquals(prompt, uri.getQueryParameter("q"))
    }

    @Test fun unavailableOrOversizeNeverUsesAnotherHandlerNorTruncates() {
        assertFalse(openNativeChat(prompt, null) { fail() })
        assertFalse(openNativeChat(prompt, ComponentName("browser", "Web")) { fail() })
        assertFalse(openNativeChat(" ", component) { fail() })
        assertFalse(openNativeChat("画".repeat(1500), component) { fail() })
        val fit = "x".repeat(13_000 - "https://chatgpt.com/?q=".length)
        assertEquals(fit, chatUrl(fit)?.getQueryParameter("q"))
        assertNull(chatUrl(fit + "x"))
        assertFalse(openNativeChat(prompt, component) { launches.add(it); throw ActivityNotFoundException() })
        assertFalse(openNativeChat(prompt, component) { launches.add(it); throw SecurityException() })
        assertEquals(listOf(component, component), launches.map { it.component })
        assertEquals(ChatApp.CHATGPT, regionalApp("image", "US", "America/New_York"))
        for (country in listOf("CN", "HK", "MO")) assertNotEquals(ChatApp.CHATGPT, regionalApp("image", country, "UTC"))
        for (zone in listOf("Asia/Shanghai", "Asia/Macau", "Asia/Hong_Kong")) assertNotEquals(ChatApp.CHATGPT, regionalApp("image", "US", zone))
    }

    private fun offer(
        receipt: MutableState<CopyReceipt?>,
        app: ChatApp = ChatApp.CHATGPT,
        receiver: () -> ComponentName? = { component },
    ) {
        compose.setContent {
            MaterialTheme {
                val host = remember { SnackbarHostState() }
                SnackbarHost(host)
                receipt.value?.let { AfterCopy(it, prompt, host, app, { receiver() }) { intent -> launches.add(intent) } }
            }
        }
    }

    private fun text(id: Int): SemanticsNodeInteraction {
        val label = context.getString(id)
        compose.waitUntil(5000) { compose.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
        return compose.onNodeWithText(label)
    }

    @Test fun anOfferIsOptionalAndAlwaysRequiresExplicitConfirmation() {
        val receipt = mutableStateOf<CopyReceipt?>(CopyReceipt(true))
        offer(receipt)
        text(R.string.chat_open).performClick()
        text(R.string.chat_consent).assertIsDisplayed()
        text(R.string.discover_cancel).performClick()
        compose.runOnIdle { assertTrue(launches.isEmpty()); receipt.value = CopyReceipt(false) }
        text(R.string.chat_open).performClick()
        text(R.string.chat_continue).performClick()
        compose.runOnIdle { assertEquals(prompt, launches.single().data?.getQueryParameter("q")) }
    }

    @Test fun editingRevokesConsentAndAnUninstallLeavesOnlyPaste() {
        val receipt = mutableStateOf<CopyReceipt?>(CopyReceipt(false))
        var available = true
        offer(receipt) { component.takeIf { available } }
        text(R.string.chat_open).performClick()
        text(R.string.chat_consent).assertIsDisplayed()
        compose.runOnIdle { receipt.value = null }
        compose.onNodeWithText(context.getString(R.string.chat_consent)).assertDoesNotExist()
        compose.runOnIdle { receipt.value = CopyReceipt(false) }
        text(R.string.chat_open).performClick()
        compose.runOnIdle { available = false }
        text(R.string.chat_continue).performClick()
        text(R.string.chat_paste).assertIsDisplayed()
        compose.runOnIdle { assertTrue(launches.isEmpty()) }
    }

    @Test fun regionalExclusionsWinOverConflictingSignals() {
        for (country in listOf("HK", "MO")) {
            assertNull(regionalApp("image", country, "Asia/Shanghai"))
            assertNull(regionalApp("video", country, "PRC"))
        }
        for (zone in listOf("Asia/Hong_Kong", "Hongkong", "Asia/Macau", "Asia/Macao")) {
            assertNull(regionalApp("image", "CN", zone))
        }
        assertNull(regionalApp("image", "", "UTC"))
        assertNull(regionalApp("video", "US", "UTC"))
        assertNull(regionalApp("game", "CN", "Asia/Shanghai"))
        assertNull(regionalApp("web", "US", "UTC"))
        assertEquals(ChatApp.DOUBAO, regionalApp("video", "CN", "UTC"))
        assertEquals(ChatApp.DOUBAO, regionalApp("image", "", "Asia/Shanghai"))
    }

    @Test fun mainlandPrefillsOnlyTextInANewDoubaoConversation() {
        val app = ChatApp.DOUBAO
        val receiver = ComponentName("com.larus.nova", "ExampleChatActivity")
        assertEquals(app, regionalApp("image", "CN", "UTC"))
        assertEquals(app, regionalApp("image", "US", "Asia/Shanghai"))
        assertNull(regionalApp("image", "HK", "Asia/Hong_Kong"))
        assertNull(regionalApp("image", "MO", "Asia/Macau"))
        assertFalse(openNativeChat(prompt, component, app) { fail() })
        assertFalse(openNativeChat("画".repeat(1600), receiver, app) { fail() })
        offer(mutableStateOf(CopyReceipt(false)), app) { receiver }
        text(R.string.doubao_open).performClick()
        text(R.string.doubao_consent).assertIsDisplayed()
        compose.runOnIdle { assertTrue(launches.isEmpty()) }
        text(R.string.chat_continue).performClick()
        compose.runOnIdle {
            val intent = launches.single()
            assertEquals(receiver, intent.component)
            assertEquals(receiver.packageName, intent.`package`)
            val uri = requireNotNull(intent.data)
            assertEquals("doubao", uri.scheme)
            assertEquals("flow", uri.host)
            assertEquals("/chat/chat_page", uri.path)
            assertEquals(setOf("open_new_conversation", "input_text"), uri.queryParameterNames)
            assertEquals("1", uri.getQueryParameter("open_new_conversation"))
            assertEquals(prompt, uri.getQueryParameter("input_text"))
            assertNull(uri.getQueryParameter("auto_send_text"))
        }
    }
}
