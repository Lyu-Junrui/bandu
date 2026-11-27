package cn.aibandu.discussion

import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.os.SystemClock
import android.test.ActivityInstrumentationTestCase2
import android.util.TypedValue
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import cn.aibandu.MainActivity
import cn.aibandu.ai.AiEngine
import cn.aibandu.ai.AiTasks
import cn.aibandu.ai.CancelToken
import cn.aibandu.data.Store
import cn.aibandu.data.obj
import cn.aibandu.data.objects
import cn.aibandu.ui.UiKit
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

@Suppress("DEPRECATION")
class ChatMoreMenuDeviceTest : ActivityInstrumentationTestCase2<MainActivity>(MainActivity::class.java) {
    private val conversation = "more-menu-conversation"
    private val otherConversation = "more-menu-other-conversation"
    private val bookTitle = "阅读与日常经验"
    private val chapterTitle = "第一章 理解自己的经验"
    private val labels = listOf("切换范围", "本书笔记", "设置", "删除")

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
        for (attempt in 0..160) {
            instrumentation.waitForIdleSync()
            if (condition()) return
            SystemClock.sleep(50)
        }
        fail(message)
    }

    private fun more() = views(activity.window.decorView).single { it.contentDescription == "更多" }
    private fun input() = views(activity.window.decorView).filterIsInstance<EditText>().single()
    private fun dialog(): AlertDialog? = MainActivity::class.java.getDeclaredField("chatMoreDialog")
        .apply { isAccessible = true }.get(activity) as? AlertDialog

    private fun menuAction(label: String): AccessibilityNodeInfo? = instrumentation.uiAutomation.rootInActiveWindow
        ?.findAccessibilityNodeInfosByText(label)?.firstOrNull {
            it.isClickable && it.contentDescription?.toString() == label
        }

    private fun openMenu() {
        main { more().performClick() }
        waitForMenu()
    }

    private fun waitForMenu() {
        waitUntil("All four discussion actions are accessible") {
            dialog()?.isShowing == true && labels.all { menuAction(it) != null }
        }
        waitUntil("The menu completes its layout") {
            val panel = views(dialog()!!.window!!.decorView).single { it.tag == "chat-more" }
            panel.width > 0 && panel.height > 0
        }
    }

    private fun tap(x: Float, y: Float) {
        val start = SystemClock.uptimeMillis()
        listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).forEach { action ->
            val touch = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, x, y, 0)
            touch.source = InputDevice.SOURCE_TOUCHSCREEN
            assertTrue("The system accepts touch event $action", instrumentation.uiAutomation.injectInputEvent(touch, true))
            touch.recycle()
            if (action == MotionEvent.ACTION_DOWN) SystemClock.sleep(60)
        }
        instrumentation.waitForIdleSync()
    }

    private fun openMenuWithTouch() {
        val location = IntArray(2)
        val anchor = more()
        main { anchor.getLocationOnScreen(location) }
        tap(location[0] + anchor.width / 2f, location[1] + anchor.height / 2f)
        waitForMenu()
    }

    private fun dismissMenuWithOutsideTouch() {
        SystemClock.sleep(350)
        val windowBounds = Rect().also { instrumentation.uiAutomation.rootInActiveWindow!!.getBoundsInScreen(it) }
        val frame = Rect()
        main { activity.window.decorView.getWindowVisibleDisplayFrame(frame) }
        val x = (frame.left + UiKit(activity).dp(8)).toFloat()
        val y = frame.centerY().toFloat()
        assertFalse("The injected touch is outside the popup", windowBounds.contains(x.toInt(), y.toInt()))
        tap(x, y)
        waitUntil("An outside touch dismisses the popup") { dialog()?.isShowing != true }
    }

    private fun assertMoreFocusMatchesInputMode() {
        main {
            val anchor = more()
            if (anchor.isInTouchMode) {
                assertFalse("Touch dismissal leaves the more button unfocused", anchor.isFocused)
            } else {
                assertTrue("Keyboard dismissal restores focus to the more button", anchor.isFocused)
            }
        }
    }

    private fun dismissMenu() {
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        waitUntil("Back dismisses only the discussion menu") { dialog()?.isShowing != true }
    }

    private fun clickMenu(label: String) {
        val action = menuAction(label) ?: error("Missing discussion action $label")
        assertTrue(action.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        instrumentation.waitForIdleSync()
        waitUntil("The discussion menu closes before navigation") { dialog()?.isShowing != true }
    }

    private fun clickText(label: String) {
        var target: AccessibilityNodeInfo? = null
        waitUntil("The $label action is available") {
            target = instrumentation.uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText(label)
                ?.firstOrNull { it.isClickable && (it.text?.toString() == label || it.contentDescription?.toString() == label) }
            target != null
        }
        assertTrue(target!!.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        instrumentation.waitForIdleSync()
    }

    private fun openChat(id: String, scope: String = "book") {
        val open = MainActivity::class.java.getDeclaredMethod("chat", String::class.java, String::class.java,
            String::class.java, Boolean::class.javaPrimitiveType).apply { isAccessible = true }
        main { open.invoke(activity, id, scope, conversation, false) }
    }

    private fun screenshot(name: String) {
        SystemClock.sleep(350)
        val image = instrumentation.uiAutomation.takeScreenshot()
        File(instrumentation.targetContext.filesDir, name).outputStream().use {
            image.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        image.recycle()
    }

    private fun fixture(action: (Store, String) -> Unit) {
        val current = activity
        val store = Store.get(current)
        val id = "book:more-menu-${System.nanoTime()}"
        val config = store.config().toString()
        val source = "阅读让我们认真理解自己的经验。".repeat(30)
        val scope = obj("id" to "book", "type" to "book", "title" to "全书 · 旧范围标题", "start" to 0, "end" to 1)
        val messages = JSONArray()
            .put(obj("id" to "question", "role" to "user", "text" to "第一性原理如何应用于阅读？", "complete" to true))
            .put(obj("id" to "answer", "role" to "assistant", "text" to
                "先思考一个问题：为什么你认为某件事是正确的？\n\n## 从经验中提出问题\n\n阅读让我们重新理解自己的经验，也帮助我们检查每一个判断。\n\n".repeat(4), "complete" to true))
        val book = obj("id" to id, "title" to bookTitle, "author" to "测试", "cover" to "",
            "analysisPaused" to true, "analysisComplete" to true, "status" to "全书理解完成",
            "bookOverview" to obj("text" to "阅读与日常经验。", "at" to 1),
            "segments" to JSONArray().put(obj("id" to "s0", "text" to source, "html" to "<p>$source</p>")),
            "chapters" to JSONArray().put(obj("id" to "c0", "title" to chapterTitle, "start" to 0, "end" to 1)),
            "position" to obj("segment" to "s0", "offset" to 0), "locations" to JSONObject(),
            "scopes" to JSONObject().put("book", scope),
            "notes" to JSONArray().put(obj("id" to "retained-note", "title" to "保留的笔记", "text" to "从阅读中认识经验。",
                "scope" to "book", "conversation" to conversation, "created" to 1, "updated" to 1)),
            "conversations" to JSONArray()
                .put(obj("id" to conversation, "scope" to "book", "created" to System.currentTimeMillis(),
                    "draft" to "", "messages" to messages))
                .put(obj("id" to otherConversation, "scope" to "book", "created" to 1,
                    "draft" to "其他会话的草稿", "messages" to JSONArray())))
        store.update("config") { it.remove("encryptedKey") }
        store.update(id) { saved -> book.keys().forEach { saved.put(it, book.get(it)) } }
        try {
            openChat(id)
            action(store, id)
        } finally {
            main { dialog()?.dismiss() }
            val confirmation = instrumentation.uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText("确认")
                ?.any { it.isClickable && it.text?.toString() == "确认" } == true
            if (confirmation) instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            main {
                val keyboard = current.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as InputMethodManager
                keyboard.hideSoftInputFromWindow(current.window.decorView.windowToken, 0)
                current.shelf()
            }
            store.delete(id)
            store.update("config") { saved ->
                saved.keys().asSequence().toList().forEach { saved.remove(it) }
                val original = JSONObject(config)
                original.keys().forEach { saved.put(it, original.get(it)) }
            }
        }
    }

    fun testReferenceFourRowGeometryAndAccessibleTargets() = fixture { _, _ ->
        openMenu()
        val ui = UiKit(activity)
        val panel = views(dialog()!!.window!!.decorView).single { it.tag == "chat-more" }
        val rows = views(panel).filter { it.contentDescription?.toString() in labels }
        val header = views(panel).filterIsInstance<TextView>().single { it.tag == "chat-more-scope" }
        main {
            assertEquals(labels, rows.map { it.contentDescription.toString() })
            assertEquals("Panel follows the reference width", ui.chatDp(239).toFloat(), panel.width.toFloat(), 1f)
            assertEquals("Current scope appears above the four actions", bookTitle, header.text.toString())
            assertEquals(listOf(bookTitle) + labels,
                views(panel).filterIsInstance<TextView>().filter { it.visibility == View.VISIBLE }.map { it.text.toString() })
            val headerSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP,
                17f * ui.chatScale, activity.resources.displayMetrics)
            assertEquals(headerSize, header.textSize, .1f)
            assertFalse(header.typeface.isBold)
            assertTrue("The scope uses gray text", Color.red(header.currentTextColor) > 100)
            rows.forEach { row ->
                assertTrue("Menu action is focusable and clickable", row.isFocusable && row.isClickable && row.isShown)
                assertTrue("Menu action has a 48dp touch target", row.height >= ui.dp(48) && row.width >= ui.dp(48))
                assertEquals("Row follows the reference spacing", maxOf(ui.dp(48), ui.chatDp(56)).toFloat(), row.height.toFloat(), 1f)
                val icon = views(row).filterIsInstance<ImageView>().single()
                assertEquals(ui.chatDp(28), icon.width)
                assertEquals(icon.width, icon.height)
                assertNull("Line icons have no circular background", icon.background)
                val label = views(row).filterIsInstance<TextView>().single()
                val expectedSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP,
                    18f * ui.chatScale, activity.resources.displayMetrics)
                assertEquals(expectedSize, label.textSize, .1f)
                assertFalse("Action labels use regular weight", label.typeface.isBold)
                val iconPosition = IntArray(2)
                val labelPosition = IntArray(2)
                icon.getLocationOnScreen(iconPosition)
                label.getLocationOnScreen(labelPosition)
                assertEquals("Icon-to-label spacing follows the reference", ui.chatDp(17), labelPosition[0] - iconPosition[0] - icon.width)
            }
            val deleteLabel = views(rows.last()).filterIsInstance<TextView>().single()
            assertTrue("Delete is red", Color.red(deleteLabel.currentTextColor) > Color.green(deleteLabel.currentTextColor) * 2)
            val bounds = Rect()
            assertTrue(panel.getGlobalVisibleRect(bounds))
            assertEquals("The entire menu remains visible", panel.height, bounds.height())
        }
        screenshot("chat-more-reference.png")
        dismissMenu()
    }

    fun testHeaderTracksBookChapterAndCurrentPageScopes() = fixture { store, id ->
        val scopes = listOf(
            obj("id" to "book", "type" to "book", "title" to "全书 · 旧范围标题", "start" to 0, "end" to 1) to bookTitle,
            obj("id" to "chapter:c0", "type" to "chapter", "title" to chapterTitle, "start" to 0, "end" to 1) to chapterTitle,
            obj("id" to "page:16", "type" to "page", "title" to "第 2 页 · 旧范围标题", "page" to 16,
                "start" to 0, "end" to 1, "current" to JSONArray(), "window" to JSONArray()) to "第 17 页",
            obj("id" to "page:0", "type" to "page", "title" to "旧页面标题", "page" to 0,
                "start" to 0, "end" to 1, "current" to JSONArray(), "window" to JSONArray()) to "第 1 页",
            obj("id" to "page:legacy", "type" to "page", "title" to "第 5 页 · 旧范围标题",
                "start" to 0, "end" to 1, "current" to JSONArray(), "window" to JSONArray()) to "页码未记录"
        )
        scopes.forEach { (scope, expected) ->
            val scopeId = scope.getString("id")
            store.update(id) { book ->
                book.getJSONObject("scopes").put(scopeId, scope)
                AiEngine.findConversation(book, conversation).put("scope", scopeId)
            }
            openChat(id, scopeId)
            openMenu()
            val header = views(dialog()!!.window!!.decorView).filterIsInstance<TextView>().single { it.tag == "chat-more-scope" }
            assertEquals(expected, header.text.toString())
            dismissMenu()
        }
    }

    fun testBackAndOutsideDismissPreserveImmediateDraftAndFocus() = fixture { store, id ->
        val draft = "刚输入的阅读问题"
        main { input().setText(draft); more().requestFocus() }
        openMenu()
        assertEquals(draft, AiEngine.findConversation(store.read(id), conversation).optString("draft"))
        dismissMenu()
        assertEquals(draft, input().text.toString())
        assertMoreFocusMatchesInputMode()
        openMenu()
        dismissMenuWithOutsideTouch()
        assertEquals(draft, input().text.toString())
        assertMoreFocusMatchesInputMode()
        assertEquals(draft, AiEngine.findConversation(store.read(id), conversation).optString("draft"))
    }

    fun testRepeatedTouchDismissalLeavesNoFocusedOrPressedMoreButton() = fixture { store, id ->
        val draft = "反复打开菜单仍保留的草稿"
        main { input().setText(draft) }
        repeat(2) {
            openMenuWithTouch()
            dismissMenu()
            main {
                assertTrue("A physical tap enters touch mode", more().isInTouchMode)
                assertFalse("Back leaves no focused blue circle", more().isFocused)
                assertFalse("Back leaves no pressed button", more().isPressed)
                assertFalse("The more button keeps keyboard-only focusability", more().isFocusableInTouchMode)
            }
            openMenuWithTouch()
            dismissMenuWithOutsideTouch()
            main {
                assertTrue("An outside tap keeps touch mode", more().isInTouchMode)
                assertFalse("Outside dismissal leaves no focused blue circle", more().isFocused)
                assertFalse("Outside dismissal leaves no pressed button", more().isPressed)
                assertFalse("Repeated dismissal does not enable touch-mode focus", more().isFocusableInTouchMode)
            }
        }
        assertEquals(draft, input().text.toString())
        assertEquals(draft, AiEngine.findConversation(store.read(id), conversation).optString("draft"))
        screenshot("chat-more-dismissed.png")
    }

    fun testKeyboardOpeningAndBackRestoreMoreButtonFocus() = fixture { _, _ ->
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
        waitUntil("DPAD navigation exits touch mode") { !more().isInTouchMode }
        main { assertTrue("The more button accepts keyboard focus", more().requestFocus()) }
        assertTrue(more().isFocused)
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
        waitForMenu()
        dismissMenu()
        assertFalse("Keyboard navigation stays outside touch mode", more().isInTouchMode)
        assertTrue("Back restores the keyboard focus target", more().isFocused)
        assertFalse("Focus restoration does not enable touch-mode focus", more().isFocusableInTouchMode)
    }

    fun testNotesAndSettingsNavigationReturnToTheSameDraft() = fixture { _, _ ->
        val draft = "保留此讨论的草稿"
        main { input().setText(draft) }
        openMenu()
        clickMenu("本书笔记")
        waitUntil("The book notes page opens") { views(activity.window.decorView).any { it.tag == "notes-page" } }
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        waitUntil("Back restores the discussion") { views(activity.window.decorView).any { it.contentDescription == "更多" } }
        assertEquals(draft, input().text.toString())
        openMenu()
        clickMenu("设置")
        waitUntil("The settings menu opens") {
            views(activity.window.decorView).filterIsInstance<TextView>().any { it.isShown && it.text.toString() == "AI 配置" }
        }
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        waitUntil("Settings returns to the original discussion") { views(activity.window.decorView).any { it.contentDescription == "更多" } }
        assertEquals(draft, input().text.toString())
    }

    fun testSwitchScopeOpensTheExistingRangeSelector() = fixture { _, _ ->
        val draft = "切换前保留的问题"
        main { input().setText(draft) }
        openMenu()
        clickMenu("切换范围")
        waitUntil("Existing scope actions remain available") {
            listOf("全书", "当前章节", "当前页").all { label ->
                instrumentation.uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText(label)
                    ?.any { it.isClickable && it.contentDescription?.toString()?.startsWith(label) == true } == true
            }
        }
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        assertEquals(draft, input().text.toString())
    }

    fun testDeleteCancelAndConfirmAffectOnlyTheCurrentConversation() = fixture { store, id ->
        main { input().setText("待删除的草稿") }
        val original = store.read(id)
        val noteSnapshot = original.getJSONArray("notes").toString()
        val segmentSnapshot = original.getJSONArray("segments").toString()
        val otherSnapshot = AiEngine.findConversation(original, otherConversation).toString()
        openMenu()
        clickMenu("删除")
        clickText("取消")
        assertEquals("Cancel retains the discussion draft", "待删除的草稿", input().text.toString())
        assertEquals(2, store.read(id).getJSONArray("conversations").length())
        assertEquals(2, AiEngine.findConversation(store.read(id), conversation).getJSONArray("messages").length())
        openMenu()
        clickMenu("删除")
        clickText("确认")
        waitUntil("The deleted conversation is removed") {
            store.read(id).getJSONArray("conversations").objects().none { it.optString("id") == conversation }
        }
        waitUntil("An empty replacement discussion is ready") {
            views(activity.window.decorView).any { it.tag == "chat-welcome" }
        }
        val saved = store.read(id)
        assertEquals(bookTitle, saved.getString("title"))
        assertEquals(noteSnapshot, saved.getJSONArray("notes").toString())
        assertEquals(segmentSnapshot, saved.getJSONArray("segments").toString())
        assertEquals(otherSnapshot, AiEngine.findConversation(saved, otherConversation).toString())
        val replacement = AiEngine.findConversation(saved, saved.getString("lastConversation"))
        assertFalse(conversation == replacement.getString("id"))
        assertEquals("book", replacement.getString("scope"))
        assertEquals(0, replacement.getJSONArray("messages").length())
        assertEquals("", replacement.optString("draft"))
        assertEquals("", input().text.toString())
        assertEquals(2, saved.getJSONArray("conversations").length())
    }

    fun testMenuHidesTheRealKeyboardWithoutLosingDraft() = fixture { store, id ->
        val editor = input()
        val keyboard = activity.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as InputMethodManager
        val full = Rect()
        main { activity.window.decorView.getWindowVisibleDisplayFrame(full) }
        val visible = Rect()
        try {
            main {
                editor.setText("从键盘打开更多菜单")
                editor.requestFocus()
                keyboard.showSoftInput(editor, InputMethodManager.SHOW_IMPLICIT)
            }
            waitUntil("The real keyboard opens") {
                main { activity.window.decorView.getWindowVisibleDisplayFrame(visible) }
                visible.bottom < full.bottom - UiKit(activity).dp(80)
            }
            openMenu()
            waitUntil("Opening more closes the keyboard") {
                main { activity.window.decorView.getWindowVisibleDisplayFrame(visible) }
                visible.bottom >= full.bottom - 2
            }
            labels.forEach { label ->
                val bounds = Rect().also { menuAction(label)!!.getBoundsInScreen(it) }
                assertTrue("The $label action stays inside the visible screen",
                    bounds.top >= full.top && bounds.bottom <= full.bottom && bounds.left >= full.left && bounds.right <= full.right)
            }
            dismissMenu()
            assertEquals("从键盘打开更多菜单", editor.text.toString())
            assertEquals("从键盘打开更多菜单", AiEngine.findConversation(store.read(id), conversation).optString("draft"))
        } finally {
            main { keyboard.hideSoftInputFromWindow(editor.windowToken, 0); editor.clearFocus() }
        }
    }

    fun testDeleteCancelsTheActiveTaskAndRetainsChapterScope() = fixture { store, id ->
        val scopeId = "chapter:c0"
        store.update(id) { book ->
            book.getJSONObject("scopes").put(scopeId,
                obj("id" to scopeId, "type" to "chapter", "title" to chapterTitle, "start" to 0, "end" to 1))
            AiEngine.findConversation(book, conversation).put("scope", scopeId)
        }
        openChat(id, scopeId)
        val key = "$id:$conversation"
        val token = CancelToken()
        AiTasks.active[key] = token
        try {
            openMenu()
            clickMenu("删除")
            clickText("确认")
            assertTrue("Deleting an active conversation cancels its task", token.cancelled)
            waitUntil("The chapter conversation is replaced") {
                val saved = store.read(id)
                saved.optString("lastConversation").isNotBlank() && saved.optString("lastConversation") != conversation
            }
            val saved = store.read(id)
            val replacement = AiEngine.findConversation(saved, saved.getString("lastConversation"))
            assertEquals(scopeId, replacement.getString("scope"))
            assertEquals(0, replacement.getJSONArray("messages").length())
            assertEquals(1, saved.getJSONArray("notes").length())
        } finally {
            AiTasks.active.remove(key, token)
        }
    }
}
