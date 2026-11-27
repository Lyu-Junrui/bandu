package cn.aibandu.discussion

import android.graphics.Bitmap
import android.graphics.Rect
import android.os.SystemClock
import android.test.ActivityInstrumentationTestCase2
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.RadioButton
import android.widget.TextView
import cn.aibandu.MainActivity
import cn.aibandu.ai.AiEngine
import cn.aibandu.ai.AiTasks
import cn.aibandu.data.Store
import cn.aibandu.data.obj
import cn.aibandu.data.objects
import cn.aibandu.reader.ReaderView
import cn.aibandu.reader.ReadingPreferences
import cn.aibandu.ui.UiKit
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@Suppress("DEPRECATION")
class ChatWelcomeDeviceTest : ActivityInstrumentationTestCase2<MainActivity>(MainActivity::class.java) {
    private val initialConversation = "welcome-conversation"
    private val greeting = "让每一次阅读，都有回声。"

    private fun views(view: View): List<View> = listOf(view) +
        if (view is ViewGroup) (0 until view.childCount).flatMap { views(view.getChildAt(it)) }
        else emptyList()

    private fun main(action: () -> Unit) {
        var failure: Throwable? = null
        instrumentation.runOnMainSync {
            try { action() } catch (error: Throwable) { failure = error }
        }
        instrumentation.waitForIdleSync()
        failure?.let { throw it }
    }

    private fun waitUntil(message: String, condition: () -> Boolean) {
        for (attempt in 0..240) {
            instrumentation.waitForIdleSync()
            if (condition()) return
            SystemClock.sleep(50)
        }
        fail(message)
    }

    private fun control(label: String) = views(activity.window.decorView).single { it.contentDescription == label }
    private fun input() = views(activity.window.decorView).filterIsInstance<EditText>().single()
    private fun choice(label: String) = views(activity.window.decorView).filterIsInstance<RadioButton>()
        .single { it.text.toString() == label }

    private fun selector() = views(activity.window.decorView).single { it.tag == "chat-scope-selector" }

    private fun waitForScope(previous: View, label: String) {
        waitUntil("Scope transition finishes at $label") {
            val all = views(activity.window.decorView)
            all.any { it.tag == "chat-scope-selector" && it !== previous } &&
                all.filterIsInstance<RadioButton>().any { it.text.toString() == label && it.isChecked }
        }
    }

    private fun select(label: String) {
        val previous = selector()
        main { choice(label).performClick() }
        waitForScope(previous, label)
    }

    private fun scopeGesture(target: View, deltaX: Float, deltaY: Float = 0f, cancel: Boolean = false,
        duringDrag: (() -> Unit)? = null) {
        val start = SystemClock.uptimeMillis()
        val indicator = views(target).single { it.tag == "chat-scope-indicator" }
        val startX = indicator.x + indicator.width / 2f
        val startY = target.height / 2f
        val location = IntArray(2)
        main { target.getLocationInWindow(location) }
        fun event(action: Int, x: Float, y: Float) {
            main {
                val touch = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action,
                    location[0] + x, location[1] + y, 0)
                activity.window.decorView.dispatchTouchEvent(touch)
                touch.recycle()
            }
        }
        event(MotionEvent.ACTION_DOWN, startX, startY)
        SystemClock.sleep(25)
        event(MotionEvent.ACTION_MOVE, startX + deltaX / 2, startY + deltaY / 2)
        SystemClock.sleep(25)
        event(MotionEvent.ACTION_MOVE, startX + deltaX, startY + deltaY)
        duringDrag?.invoke()
        SystemClock.sleep(25)
        event(if (cancel) MotionEvent.ACTION_CANCEL else MotionEvent.ACTION_UP,
            startX + deltaX, startY + deltaY)
    }

    private fun open(id: String, scope: String = "book", conversation: String = initialConversation) {
        val method = MainActivity::class.java.getDeclaredMethod("chat", String::class.java, String::class.java,
            String::class.java, Boolean::class.javaPrimitiveType).apply { isAccessible = true }
        main { method.invoke(activity, id, scope, conversation, false) }
    }

    private fun current(store: Store, id: String): JSONObject {
        val book = store.read(id)
        return AiEngine.findConversation(book, book.getString("lastConversation"))
    }

    private fun currentScope(store: Store, id: String): JSONObject = store.read(id).getJSONObject("scopes")
        .getJSONObject(current(store, id).getString("scope"))

    private fun fixture(configured: Boolean = true, action: (Store, String) -> Unit) {
        val currentActivity = activity
        val store = Store.get(currentActivity)
        val id = "book:chat-welcome-${System.nanoTime()}"
        val original = store.config().toString()
        val source = "阅读让我们停下来，认真理解自己的经验。".repeat(60)
        val scope = obj("id" to "book", "type" to "book", "title" to "全书", "start" to 0, "end" to 1)
        val book = obj("id" to id, "title" to "阅读的回声", "author" to "测试", "cover" to "",
            "analysisPaused" to true, "analysisComplete" to true, "status" to "全书理解完成",
            "bookOverview" to obj("text" to "阅读与日常经验。", "at" to 1),
            "segments" to JSONArray().put(obj("id" to "s0", "text" to source, "html" to "<p>$source</p>")),
            "chapters" to JSONArray().put(obj("id" to "c0", "title" to "第一章", "start" to 0, "end" to 1)),
            "position" to obj("segment" to "s0", "offset" to 0), "locations" to JSONObject(),
            "scopes" to JSONObject().put("book", scope), "notes" to JSONArray(),
            "conversations" to JSONArray().put(obj("id" to initialConversation, "scope" to "book",
                "created" to System.currentTimeMillis(), "draft" to "", "messages" to JSONArray())))
        store.update("config") {
            ReadingPreferences().writeTo(it)
            it.put("baseUrl", "https://fixture.invalid").put("model", "fixture").put("budget", 64000)
            if (configured) it.put("encryptedKey", "fixture") else it.remove("encryptedKey")
        }
        store.update(id) { saved -> book.keys().forEach { saved.put(it, book.get(it)) } }
        try {
            open(id)
            action(store, id)
        } finally {
            AiTasks.stopBook(id)
            main { currentActivity.shelf() }
            store.delete(id)
            store.update("config") { saved ->
                saved.keys().asSequence().toList().forEach { saved.remove(it) }
                val old = JSONObject(original)
                old.keys().forEach { saved.put(it, old.get(it)) }
            }
        }
    }

    private fun assertWelcome(selected: String) {
        val all = views(activity.window.decorView)
        assertTrue(all.filterIsInstance<TextView>().any { it.text.toString() == greeting && it.isShown })
        assertEquals(1, all.count { it.tag == "chat-scope-selector" })
        listOf("全书", "本章", "本页").forEach { label ->
            val button = choice(label)
            assertTrue("Scope choice is visible: $label", button.isShown)
            assertTrue("Scope choice is enabled: $label", button.isEnabled)
            assertEquals("Correct selected scope: $label", label == selected, button.isChecked)
        }
    }

    private fun assertNoRequest(store: Store, id: String) {
        assertEquals(0, current(store, id).getJSONArray("messages").length())
        assertFalse(AiTasks.active.keys.any { it.startsWith("$id:") })
    }

    private fun screenshot(name: String) {
        SystemClock.sleep(350)
        val image = instrumentation.uiAutomation.takeScreenshot()
        File(instrumentation.targetContext.filesDir, name).outputStream().use {
            image.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        image.recycle()
    }

    fun testEmptyWelcomeMatchesReferenceAndFitsViewport() = fixture { store, id ->
        assertWelcome("全书")
        val selector = views(activity.window.decorView).single { it.tag == "chat-scope-selector" }
        val ui = UiKit(activity)
        val welcome = views(activity.window.decorView).single { it.tag == "chat-welcome" }
        assertEquals("The welcome group shifts upward through bottom spacing", ui.chatDp(48), welcome.paddingBottom)
        assertEquals("Original selector width", ui.chatDp(248), selector.width)
        val track = views(selector).single { it.tag == "chat-scope-track" }
        assertEquals("Thin visible track height", ui.chatDp(50), track.height)
        assertTrue("The thin track is vertically centered inside its touch area",
            kotlin.math.abs(track.top + track.bottom - selector.height) <= 1)
        assertTrue("The selector retains its touch height", selector.height >= ui.dp(48))
        val indicator = views(selector).single { it.tag == "chat-scope-indicator" }
        assertEquals("The sliding pill fits inside the thin track",
            track.height - 2 * ui.chatDp(3), indicator.height)
        val heading = views(activity.window.decorView).filterIsInstance<TextView>().single { it.text.toString() == greeting }
        val expectedTextSize = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP,
            24f * ui.chatScale, activity.resources.displayMetrics)
        assertEquals("Greeting follows the reference width", expectedTextSize, heading.textSize, .5f)
        val bounds = Rect()
        assertTrue(selector.getGlobalVisibleRect(bounds))
        assertEquals("Whole selector remains visible", selector.width, bounds.width())
        assertEquals("Whole selector remains visible", selector.height, bounds.height())
        assertEquals(choice("全书").top, choice("本章").top)
        assertEquals(choice("本章").top, choice("本页").top)
        assertTrue("Choices are laid out in reading order", choice("全书").left < choice("本章").left)
        assertTrue("Choices are laid out in reading order", choice("本章").left < choice("本页").left)
        val optionTextSize = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP,
            17f * ui.chatScale, activity.resources.displayMetrics)
        listOf("全书", "本章", "本页").forEach { label ->
            val option = choice(label)
            assertEquals("Original option text size", optionTextSize, option.textSize, .5f)
            assertTrue("The scope option retains its touch height", option.height >= ui.dp(48))
            assertTrue("The scope label fits inside its segment", option.paint.measureText(label) <=
                option.width - option.totalPaddingLeft - option.totalPaddingRight)
        }
        assertNoRequest(store, id)
        screenshot("chat-welcome-empty.png")
    }

    fun testUnconfiguredWelcomeKeepsGreetingAndScopeChoices() = fixture(configured = false) { store, id ->
        assertWelcome("全书")
        select("本章")
        assertWelcome("本章")
        assertNoRequest(store, id)
        screenshot("chat-welcome-unconfigured.png")
        main { input().setText("暂存这个阅读问题"); control("发送").performClick() }
        assertEquals("暂存这个阅读问题", input().text.toString())
        assertNoRequest(store, id)
    }

    fun testKeyboardKeepsWelcomeReachableAndSelectedScopeDoesNothing() = fixture { store, id ->
        val editor = input()
        val keyboard = activity.getSystemService(android.content.Context.INPUT_METHOD_SERVICE)
            as android.view.inputmethod.InputMethodManager
        val fullWindow = Rect()
        main { activity.window.decorView.getWindowVisibleDisplayFrame(fullWindow) }
        val visibleWindow = Rect()
        val before = store.read(id).getJSONArray("conversations").length()
        try {
            main {
                editor.setText("还在斟酌的阅读问题")
                editor.requestFocus()
                keyboard.showSoftInput(editor, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
            }
            waitUntil("Real keyboard opens beneath the empty conversation") {
                main { activity.window.decorView.getWindowVisibleDisplayFrame(visibleWindow) }
                visibleWindow.bottom < fullWindow.bottom - 100
            }
            assertWelcome("全书")
            listOf<View>(choice("全书"), choice("本章"), choice("本页"), editor, control("发送")).forEach { target ->
                val position = IntArray(2)
                main { target.getLocationOnScreen(position) }
                assertTrue("Control remains above the keyboard", position[1] + target.height <= visibleWindow.bottom)
                assertTrue("Control remains below the status area", position[1] >= visibleWindow.top)
            }
            main { choice("全书").performClick() }
            assertSame("Selecting the active scope preserves the composer", editor, input())
            assertEquals("Selecting the active scope preserves its draft", "还在斟酌的阅读问题", input().text.toString())
            assertTrue("Selecting the active scope preserves input focus", editor.hasFocus())
            assertEquals(before, store.read(id).getJSONArray("conversations").length())
            assertEquals(initialConversation, current(store, id).getString("id"))
            assertWelcome("全书")
            assertNoRequest(store, id)
            screenshot("chat-welcome-keyboard.png")
        } finally {
            main { keyboard.hideSoftInputFromWindow(editor.windowToken, 0); editor.clearFocus() }
            waitUntil("Keyboard closes after welcome verification") {
                main { activity.window.decorView.getWindowVisibleDisplayFrame(visibleWindow) }
                visibleWindow.bottom >= fullWindow.bottom
            }
        }
    }

    fun testToolbarNewConversationStartsEmptyAndBackRestoresDraft() = fixture { store, id ->
        val draft = "保留上一段阅读的想法"
        main { input().setText(draft); control("新开对话").performClick() }
        assertWelcome("全书")
        assertFalse(initialConversation == current(store, id).getString("id"))
        assertEquals("", input().text.toString())
        assertEquals(draft, AiEngine.findConversation(store.read(id), initialConversation).optString("draft"))
        assertNoRequest(store, id)
        main { activity.onBackPressed() }
        assertEquals(draft, input().text.toString())
        assertEquals(initialConversation, current(store, id).getString("id"))
    }

    fun testChapterChoiceUsesReadingChapterAndPreservesSourceDraft() = fixture { store, id ->
        val draft = "尚未发送的读书问题"
        main { input().setText(draft) }
        select("本章")
        assertWelcome("本章")
        val scope = currentScope(store, id)
        assertEquals("chapter", scope.getString("type"))
        assertEquals("chapter:c0", scope.getString("id"))
        assertEquals(0, scope.getInt("start"))
        assertEquals(1, scope.getInt("end"))
        assertNoRequest(store, id)
        assertEquals(draft, AiEngine.findConversation(store.read(id), initialConversation).optString("draft"))
        main { activity.onBackPressed() }
        assertEquals(draft, input().text.toString())
        assertWelcome("全书")
    }

    fun testBookChoiceFromChapterCreatesFreshBookConversation() = fixture { store, id ->
        select("本章")
        assertWelcome("本章")
        select("全书")
        assertWelcome("全书")
        assertEquals("book", currentScope(store, id).getString("type"))
        assertFalse(initialConversation == current(store, id).getString("id"))
        assertNoRequest(store, id)
    }

    fun testHorizontalDragsSwitchAllScopesOnceAndKeepSourceDraft() = fixture { store, id ->
        val draft = "滑动之前尚未发送的问题"
        main { input().setText(draft) }
        val initialCount = store.read(id).getJSONArray("conversations").length()

        val bookSelector = selector()
        val indicator = views(bookSelector).single { it.tag == "chat-scope-indicator" }
        val originalX = indicator.x
        scopeGesture(bookSelector, bookSelector.width / 3f * .8f, duringDrag = {
            assertTrue("The white pill follows the finger before release", indicator.x > originalX)
            assertEquals("The scope commits after release", initialConversation, current(store, id).getString("id"))
            assertEquals(initialCount, store.read(id).getJSONArray("conversations").length())
        })
        waitForScope(bookSelector, "本章")
        assertWelcome("本章")
        assertEquals("chapter", currentScope(store, id).getString("type"))
        assertEquals(initialCount + 1, store.read(id).getJSONArray("conversations").length())
        assertEquals(draft, AiEngine.findConversation(store.read(id), initialConversation).optString("draft"))

        val chapterSelector = selector()
        scopeGesture(chapterSelector, chapterSelector.width / 3f * .8f)
        waitForScope(chapterSelector, "本页")
        assertWelcome("本页")
        assertEquals("page", currentScope(store, id).getString("type"))
        assertTrue(currentScope(store, id).getJSONArray("current").length() > 0)
        assertEquals(initialCount + 2, store.read(id).getJSONArray("conversations").length())
        screenshot("chat-welcome-swiped-page.png")

        val pageSelector = selector()
        scopeGesture(pageSelector, -pageSelector.width / 3f * .8f)
        waitForScope(pageSelector, "本章")
        assertWelcome("本章")
        assertEquals("chapter", currentScope(store, id).getString("type"))
        assertEquals(initialCount + 3, store.read(id).getJSONArray("conversations").length())
        assertNoRequest(store, id)
    }

    fun testCancelledShortAndVerticalDragsKeepCurrentConversation() = fixture { store, id ->
        val originalSelector = selector()
        val indicator = views(originalSelector).single { it.tag == "chat-scope-indicator" }
        val originalIndicatorX = indicator.x
        val count = store.read(id).getJSONArray("conversations").length()
        val step = originalSelector.width / 3f

        fun assertUnchanged() {
            // Observe after the snap-back animation so a delayed commit cannot pass this check.
            SystemClock.sleep(250)
            instrumentation.waitForIdleSync()
            assertSame(originalSelector, selector())
            assertWelcome("全书")
            assertEquals(initialConversation, current(store, id).getString("id"))
            assertEquals(count, store.read(id).getJSONArray("conversations").length())
            assertEquals(originalIndicatorX, indicator.x, 1f)
            assertNoRequest(store, id)
        }

        scopeGesture(originalSelector, step * .85f, cancel = true)
        assertUnchanged()
        scopeGesture(originalSelector, step * .2f)
        assertUnchanged()
        scopeGesture(originalSelector, 0f, originalSelector.height * .8f)
        assertUnchanged()
        scopeGesture(originalSelector, -step * .8f)
        assertUnchanged()
    }

    fun testPageChoiceWaitsForRealPagination() = fixture { store, id ->
        select("本页")
        waitUntil("Current-page choice opens a paginated page conversation") {
            currentScope(store, id).optString("type") == "page" &&
                views(activity.window.decorView).any { it.tag == "chat-scope-selector" }
        }
        assertWelcome("本页")
        val scope = currentScope(store, id)
        assertTrue(scope.getString("id").startsWith("page:"))
        assertTrue(scope.getJSONArray("current").length() > 0)
        assertEquals("s0", scope.getJSONObject("from").getString("segment"))
        assertTrue(scope.getJSONObject("to").getInt("offset") > scope.getJSONObject("from").getInt("offset"))
        assertNoRequest(store, id)
        screenshot("chat-welcome-page.png")
    }

    fun testPageChoiceUsesRetainedReaderCapture() = fixture { store, id ->
        main { activity.read(id) }
        val reader = views(activity.window.decorView).filterIsInstance<ReaderView>().single()
        waitUntil("Reader finishes pagination") { reader.ready }
        val captured = CountDownLatch(1)
        var expected: JSONObject? = null
        main { reader.capture { expected = it; captured.countDown() } }
        assertTrue(captured.await(10, TimeUnit.SECONDS))
        assertNotNull(expected)
        open(id)
        select("本页")
        waitUntil("Retained page capture opens a new conversation") {
            currentScope(store, id).optString("type") == "page" &&
                views(activity.window.decorView).any { it.tag == "chat-scope-selector" }
        }
        val scope = currentScope(store, id)
        assertEquals(expected!!.getJSONObject("from").toString(), scope.getJSONObject("from").toString())
        assertEquals(expected!!.getJSONObject("to").toString(), scope.getJSONObject("to").toString())
        assertWelcome("本页")
        assertNoRequest(store, id)
        main { control("更多").performClick() }
        val menu = MainActivity::class.java.getDeclaredField("chatMoreDialog")
            .apply { isAccessible = true }.get(activity) as android.app.AlertDialog
        try {
            waitUntil("Page menu completes layout") { menu.window!!.decorView.width > 0 }
            val label = views(menu.window!!.decorView).filterIsInstance<TextView>()
                .single { it.tag == "chat-more-scope" }
            assertEquals("Saved page uses the reader's zero-based pagination",
                "第 ${expected!!.getInt("page") + 1} 页", label.text.toString())
            screenshot("chat-menu-page-number.png")
        } finally { main { menu.dismiss() } }
    }

    fun testPageWithoutTextRestoresSliderAndKeepsDraft() = fixture { store, id ->
        main { activity.read(id) }
        val reader = views(activity.window.decorView).filterIsInstance<ReaderView>().single()
        waitUntil("Reader finishes pagination") { reader.ready }
        val injected = CountDownLatch(1)
        main { reader.evaluateJavascript("window.savedCapture = capture; capture = () => ({current:[]})") { injected.countDown() } }
        assertTrue(injected.await(10, TimeUnit.SECONDS))
        try {
            open(id)
            val originalSelector = selector()
            val count = store.read(id).getJSONArray("conversations").length()
            main { input().setText("捕获失败时保留的问题"); choice("本页").performClick() }
            SystemClock.sleep(600)
            instrumentation.waitForIdleSync()
            assertSame(originalSelector, selector())
            assertWelcome("全书")
            val indicator = views(originalSelector).single { it.tag == "chat-scope-indicator" }
            assertEquals(0f, indicator.translationX, 1f)
            assertEquals(count, store.read(id).getJSONArray("conversations").length())
            assertEquals("捕获失败时保留的问题", input().text.toString())
            assertNoRequest(store, id)
        } finally {
            main { reader.evaluateJavascript("capture = window.savedCapture", null) }
        }
    }

    fun testFirstSendRemovesWelcomeAndKeepsAnswerInSameConversation() = fixture { store, id ->
        val engineField = MainActivity::class.java.getDeclaredField("engine").apply { isAccessible = true }
        val previous = engineField.get(activity)
        val response = obj("retrieve" to JSONArray(), "answer" to "阅读会留下可以继续追问的线索。").toString()
        val engine = AiEngine(store) { _, _, delta -> delta(response); response }
        main { engineField.set(activity, engine) }
        try {
            main { input().setText("阅读给我们带来什么？"); control("发送").performClick() }
            waitUntil("The local fixture answer completes") {
                current(store, id).getJSONArray("messages").objects().lastOrNull()?.optBoolean("complete") == true &&
                    !AiTasks.active.keys.any { it.startsWith("$id:") } &&
                    views(activity.window.decorView).filterIsInstance<TextView>()
                        .any { it.text.toString() == "阅读会留下可以继续追问的线索。" }
            }
            assertEquals(initialConversation, current(store, id).getString("id"))
            assertFalse(views(activity.window.decorView).any { it.tag == "chat-scope-selector" })
            assertFalse(views(activity.window.decorView).filterIsInstance<TextView>().any { it.text.toString() == greeting })
            assertTrue(views(activity.window.decorView).filterIsInstance<TextView>()
                .any { it.text.toString() == "阅读会留下可以继续追问的线索。" })
        } finally {
            waitUntil("Fixture task finishes before restoring engine") {
                !AiTasks.active.keys.any { it.startsWith("$id:") }
            }
            main { engineField.set(activity, previous) }
        }
    }
}
