package cn.aibandu.discussion

import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.SystemClock
import android.test.ActivityInstrumentationTestCase2
import android.util.TypedValue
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
import cn.aibandu.data.Store
import cn.aibandu.data.obj
import cn.aibandu.ui.AppSheet
import cn.aibandu.ui.SheetAction
import cn.aibandu.ui.SheetPresentation
import cn.aibandu.ui.UiKit
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

@Suppress("DEPRECATION")
class ChatAttachmentMenuDeviceTest : ActivityInstrumentationTestCase2<MainActivity>(MainActivity::class.java) {
    private val conversation = "attachment-menu-conversation"
    private val labels = listOf("拍照", "照片", "文件")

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
        for (attempt in 0..120) {
            instrumentation.waitForIdleSync()
            if (condition()) return
            SystemClock.sleep(50)
        }
        fail(message)
    }

    private fun input() = views(activity.window.decorView).filterIsInstance<EditText>().single()
    private fun plus() = views(activity.window.decorView).single { it.contentDescription == "讨论选项" }
    private fun menuAction(label: String): AccessibilityNodeInfo? = instrumentation.uiAutomation.rootInActiveWindow
        ?.findAccessibilityNodeInfosByText(label)?.firstOrNull {
            it.isClickable && it.contentDescription?.toString() == label
        }

    private fun openMenu() {
        main { plus().performClick() }
        waitUntil("The attachment menu opens") { labels.all { menuAction(it) != null } }
    }

    private fun dismissMenu() {
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        waitUntil("The attachment menu closes") { labels.all { menuAction(it) == null } }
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
        val id = "book:attachment-menu-${System.nanoTime()}"
        val original = store.config().toString()
        val source = "阅读让我们认真理解自己的经验。".repeat(30)
        val scope = obj("id" to "book", "type" to "book", "title" to "全书", "start" to 0, "end" to 1)
        val book = obj("id" to id, "title" to "附件菜单验证", "author" to "测试", "cover" to "",
            "analysisPaused" to true, "analysisComplete" to true, "status" to "全书理解完成",
            "bookOverview" to obj("text" to "阅读与日常经验。", "at" to 1),
            "segments" to JSONArray().put(obj("id" to "s0", "text" to source, "html" to "<p>$source</p>")),
            "chapters" to JSONArray().put(obj("id" to "c0", "title" to "第一章", "start" to 0, "end" to 1)),
            "position" to obj("segment" to "s0", "offset" to 0), "locations" to JSONObject(),
            "scopes" to JSONObject().put("book", scope), "notes" to JSONArray(),
            "conversations" to JSONArray().put(obj("id" to conversation, "scope" to "book",
                "created" to System.currentTimeMillis(), "draft" to "", "messages" to JSONArray())))
        store.update("config") { it.remove("encryptedKey") }
        store.update(id) { saved -> book.keys().forEach { saved.put(it, book.get(it)) } }
        val open = MainActivity::class.java.getDeclaredMethod("chat", String::class.java, String::class.java,
            String::class.java, Boolean::class.javaPrimitiveType).apply { isAccessible = true }
        try {
            main { open.invoke(current, id, "book", conversation, false) }
            action(store, id)
        } finally {
            if (labels.all { menuAction(it) != null }) dismissMenu()
            main {
                val keyboard = current.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as InputMethodManager
                keyboard.hideSoftInputFromWindow(current.window.decorView.windowToken, 0)
                current.shelf()
            }
            store.delete(id)
            store.update("config") { saved ->
                saved.keys().asSequence().toList().forEach { saved.remove(it) }
                val old = JSONObject(original)
                old.keys().forEach { saved.put(it, old.get(it)) }
            }
        }
    }

    fun testReferenceThreeRowGeometryAndAccessibleTargets() = fixture { _, _ ->
        val ui = UiKit(activity)
        lateinit var dialog: AlertDialog
        main {
            dialog = AppSheet(activity, "附件", presentation = SheetPresentation.CHAT_ATTACHMENTS, anchor = plus())
                .options(labels.map { SheetAction(it, icon = "camera") {} }).show()
        }
        try {
            val decor = dialog.window!!.decorView
            val panel = views(decor).single { it.tag == "chat-attachments" }
            val rows = views(panel).filter { it.contentDescription?.toString() in labels }
            main {
                assertEquals(labels, rows.map { it.contentDescription.toString() })
                assertEquals("Panel width follows the reference", ui.chatDp(299).toFloat(), panel.width.toFloat(), 1f)
                assertEquals("Three rows and vertical padding determine height",
                    (3 * maxOf(ui.dp(48), ui.chatDp(70)) + 2 * ui.chatDp(9)).toFloat(), panel.height.toFloat(), 4f)
                val titles = views(panel).filterIsInstance<TextView>().filter { it.visibility == View.VISIBLE }
                assertEquals("Only three labels are rendered", labels, titles.map { it.text.toString() })
                rows.forEach { row ->
                    assertTrue("Action is shown and focusable", row.isShown && row.isFocusable && row.isClickable)
                    assertTrue("Action keeps a 48dp target", row.height >= ui.dp(48) && row.width >= ui.dp(48))
                    assertEquals("Row follows the reference height", maxOf(ui.dp(48), ui.chatDp(70)).toFloat(),
                        row.height.toFloat(), 1f)
                    val icon = views(row).filterIsInstance<ImageView>().single()
                    assertEquals("Icon circle follows the reference", ui.chatDp(52), icon.width)
                    assertEquals("Icon circle stays square", icon.width, icon.height)
                    val text = views(row).filterIsInstance<TextView>().single()
                    val expectedSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP,
                        18f * ui.chatScale, activity.resources.displayMetrics)
                    assertEquals("Label follows the reference scale", expectedSize, text.textSize, .1f)
                    assertFalse("Label uses regular weight", text.typeface.isBold)
                }
                val panelBounds = Rect()
                assertTrue(panel.getGlobalVisibleRect(panelBounds))
                assertEquals("Panel is fully visible", panel.height, panelBounds.height())
            }
        } finally { main { dialog.dismiss() } }
    }

    fun testEachActionRunsOnceAfterTheMenuDismisses() = fixture { _, _ ->
        labels.forEach { selected ->
            lateinit var dialog: AlertDialog
            val calls = mutableListOf<String>()
            main {
                dialog = AppSheet(activity, "附件", presentation = SheetPresentation.CHAT_ATTACHMENTS, anchor = plus())
                    .options(labels.map { label -> SheetAction(label, icon = "camera") {
                        assertFalse("Dismiss the menu before invoking the action", dialog.isShowing)
                        calls.add(label)
                    } }).show()
            }
            try {
                val row = views(dialog.window!!.decorView).single { it.contentDescription == selected }
                main { row.performClick() }
                assertEquals(listOf(selected), calls)
                assertFalse(dialog.isShowing)
            } finally { main { dialog.dismiss() } }
        }
    }

    fun testChatPlusHasOnlyTheThreeReferenceActions() = fixture { _, _ ->
        openMenu()
        val root = instrumentation.uiAutomation.rootInActiveWindow!!
        listOf("插件", "深入思考", "深度思考", "切换范围", "新开对话", "本书总览", "AI 配置").forEach {
            assertTrue("Excluded menu row is absent: $it", root.findAccessibilityNodeInfosByText(it).isEmpty())
        }
        val bounds = labels.map { label -> Rect().also { menuAction(label)!!.getBoundsInScreen(it) } }
        assertTrue(bounds.zipWithNext().all { (first, second) -> first.bottom <= second.top })
        screenshot("chat-attachments-open.png")
        dismissMenu()
    }

    fun testBackAndOutsideDismissPreserveImmediateDraft() = fixture { store, id ->
        val draft = "刚输入的阅读问题"
        main { input().setText(draft); plus().requestFocus() }
        openMenu()
        dismissMenu()
        assertEquals(draft, input().text.toString())
        assertTrue("Native dismissal restores the plus focus", plus().isFocused)
        openMenu()
        SystemClock.sleep(350)
        val windowBounds = Rect().also { instrumentation.uiAutomation.rootInActiveWindow!!.getBoundsInScreen(it) }
        val frame = Rect()
        main { activity.window.decorView.getWindowVisibleDisplayFrame(frame) }
        val x = frame.centerX().toFloat()
        val y = (frame.top + UiKit(activity).dp(96)).toFloat()
        assertFalse("Outside tap is beyond the complete dialog bounds $windowBounds",
            windowBounds.contains(x.toInt(), y.toInt()))
        val start = SystemClock.uptimeMillis()
        listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).forEach { action ->
            val touch = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, x, y, 0)
            touch.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
            assertTrue("The system accepts the outside touch event $action",
                instrumentation.uiAutomation.injectInputEvent(touch, true))
            touch.recycle()
            if (action == MotionEvent.ACTION_DOWN) SystemClock.sleep(60)
        }
        waitUntil("An outside tap dismisses the menu") { labels.all { menuAction(it) == null } }
        assertEquals(draft, input().text.toString())
        SystemClock.sleep(500)
        assertEquals(draft, AiEngine.findConversation(store.read(id), conversation).optString("draft"))
        assertEquals(0, AiEngine.findConversation(store.read(id), conversation).getJSONArray("messages").length())
    }

    fun testMenuRemainsVisibleAndReachableWithTheRealKeyboard() = fixture { _, _ ->
        val editor = input()
        val keyboard = activity.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as InputMethodManager
        val full = Rect()
        main { activity.window.decorView.getWindowVisibleDisplayFrame(full) }
        val visible = Rect()
        try {
            main {
                editor.setText("保留键盘中的草稿")
                editor.requestFocus()
                keyboard.showSoftInput(editor, InputMethodManager.SHOW_IMPLICIT)
            }
            waitUntil("The real keyboard opens") {
                main { activity.window.decorView.getWindowVisibleDisplayFrame(visible) }
                visible.bottom < full.bottom - UiKit(activity).dp(80)
            }
            openMenu()
            waitUntil("Opening the menu closes the keyboard") {
                main { activity.window.decorView.getWindowVisibleDisplayFrame(visible) }
                visible.bottom >= full.bottom - 2
            }
            waitUntil("Menu follows the composer after the keyboard closes") {
                val row = menuAction(labels.last()) ?: return@waitUntil false
                val bounds = Rect().also { row.getBoundsInScreen(it) }
                val location = IntArray(2)
                val anchor = plus()
                main { anchor.getLocationOnScreen(location) }
                val expectedBottom = location[1] + anchor.height + UiKit(activity).chatDp(11) - UiKit(activity).chatDp(9)
                kotlin.math.abs(bounds.bottom - expectedBottom) <= 4
            }
            labels.forEach { label ->
                val bounds = Rect().also { menuAction(label)!!.getBoundsInScreen(it) }
                assertTrue("Menu action is on screen: $label", bounds.top >= full.top && bounds.bottom <= full.bottom)
                assertTrue("Menu action has width: $label", bounds.width() >= UiKit(activity).dp(48))
            }
            screenshot("chat-attachments-keyboard.png")
            dismissMenu()
            assertEquals("保留键盘中的草稿", editor.text.toString())
        } finally {
            main { keyboard.hideSoftInputFromWindow(editor.windowToken, 0); editor.clearFocus() }
        }
    }
}
