package cn.aibandu.notes

import android.graphics.Rect
import android.os.SystemClock
import android.test.ActivityInstrumentationTestCase2
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.Button
import android.widget.EditText
import android.widget.ScrollView
import cn.aibandu.MainActivity
import cn.aibandu.ai.AiTasks
import cn.aibandu.data.Store
import cn.aibandu.data.obj
import cn.aibandu.data.objects
import cn.aibandu.reader.ReadingPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

@Suppress("DEPRECATION")
class NoteEditorDeviceTest : ActivityInstrumentationTestCase2<MainActivity>(MainActivity::class.java) {
    private val bookId = "book:note-editor-device-test"
    private val noteId = "editable-note"
    private val initialTitle = "在阅读中形成自己的判断"
    private val initialBody = "理解一个问题，需要回到原文与自己的经验中。\n保留问题，也保留重新思考的空间。"
    private lateinit var store: Store
    private lateinit var previousConfig: JSONObject

    private fun views(view: View): List<View> = listOf(view) +
        if (view is ViewGroup) (0 until view.childCount).flatMap { views(view.getChildAt(it)) } else emptyList()

    private fun idle() {
        instrumentation.waitForIdleSync()
        SystemClock.sleep(120)
    }

    private fun main(action: () -> Unit) {
        var failure: Throwable? = null
        instrumentation.runOnMainSync {
            try {
                action()
            } catch (error: Throwable) {
                failure = error
            }
        }
        idle()
        failure?.let { throw it }
    }

    private fun invoke(name: String, vararg args: String) {
        MainActivity::class.java.getDeclaredMethod(name, *args.map { String::class.java }.toTypedArray())
            .apply { isAccessible = true }.invoke(activity, *args)
    }

    private fun page() = views(activity.window.decorView).single { it.tag == "note-editor-page" }
    private fun body() = views(page()).filterIsInstance<EditText>().single { it.tag == "note-body" }
    private fun title() = views(page()).filterIsInstance<EditText>().single { it.contentDescription == "笔记标题" }
    private fun storedNote() = store.read(bookId).getJSONArray("notes").objects().single { it.optString("id") == noteId }

    private fun control(description: String) = views(page()).first {
        it.isShown && it.contentDescription?.toString() == description
    }

    private fun clickControl(description: String) = main { control(description).performClick() }

    private fun clickText(text: String) {
        val button = views(activity.window.decorView).filterIsInstance<Button>().firstOrNull {
            it.isShown && it.text.toString() == text
        }
        if (button != null) {
            main { button.performClick() }
            return
        }
        val action = instrumentation.uiAutomation.rootInActiveWindow.findAccessibilityNodeInfosByText(text).first {
            it.isClickable && (it.text?.toString() == text || it.contentDescription?.toString() == text)
        }
        assertTrue(action.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        idle()
    }

    private fun waitFor(message: String, condition: () -> Boolean) {
        repeat(80) {
            idle()
            if (condition()) return
        }
        fail(message)
    }

    private fun openFromList() {
        main { invoke("notes", bookId) }
        main {
            views(activity.window.decorView).single { it.tag == "note-row:$noteId" }.performClick()
        }
    }

    private fun reopen() = main { invoke("noteDetail", bookId, noteId) }

    private fun bounds(view: View): Rect {
        val location = IntArray(2)
        view.getLocationOnScreen(location)
        return Rect(location[0], location[1], location[0] + view.width, location[1] + view.height)
    }

    private fun screenshot(name: String) {
        val bitmap = instrumentation.uiAutomation.takeScreenshot()
        File(instrumentation.targetContext.filesDir, "note-editor-$name.png").outputStream().use {
            bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }
        bitmap.recycle()
    }

    override fun setUp() {
        super.setUp()
        store = Store.get(activity)
        previousConfig = store.config()
        store.delete(bookId)
        val source = "理解一个问题，需要回到原文与自己的经验中。"
        val book = obj(
            "id" to bookId, "title" to "阅读与思考", "author" to "伴读编辑部", "cover" to "",
            "analysisComplete" to true, "analysisPaused" to true, "status" to "全书理解完成",
            "segments" to JSONArray().put(obj("id" to "s0", "text" to source, "html" to "<p>$source</p>")),
            "chapters" to JSONArray().put(obj("id" to "c0", "title" to "关于阅读", "start" to 0, "end" to 1)),
            "locations" to JSONObject(), "scopes" to JSONObject(), "conversations" to JSONArray(),
            "notes" to JSONArray().put(obj(
                "id" to noteId, "title" to initialTitle, "text" to initialBody,
                "scopeTitle" to "我的想法", "sources" to JSONArray(),
                "created" to 1794801600000L, "updated" to 1794801600000L
            )),
            "position" to obj("segment" to "s0", "offset" to 0)
        )
        store.update(bookId) { target -> book.keys().forEach { target.put(it, book.get(it)) } }
        store.update("config") { ReadingPreferences().writeTo(it); it.remove("encryptedKey") }
        val automation = instrumentation.uiAutomation
        automation.serviceInfo = automation.serviceInfo.apply {
            flags = flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
        openFromList()
    }

    override fun tearDown() {
        try {
            main { activity.shelf() }
            AiTasks.stopBook(bookId)
            store.delete(bookId)
            store.update("config") { target ->
                target.keys().asSequence().toList().forEach { target.remove(it) }
                previousConfig.keys().forEach { target.put(it, previousConfig.get(it)) }
            }
        } finally {
            super.tearDown()
        }
    }

    fun testCreateOpensBlankDocumentAndCanReturnAndEdit() {
        main { invoke("notes", bookId) }
        main {
            views(activity.window.decorView).single {
                it.isShown && it.contentDescription?.toString() == "写笔记"
            }.performClick()
        }
        assertEquals("", body().text.toString())
        assertEquals("", title().text.toString())
        val created = store.read(bookId).getJSONArray("notes").objects().single {
            it.optString("id") != noteId
        }
        val createdId = created.getString("id")
        assertEquals("", created.getString("text"))
        assertFalse(created.has("titleStatus"))
        assertTrue((page() as NoteEditorPage).flush())
        screenshot("new-blank")
        main { activity.onBackPressed() }
        assertTrue(views(activity.window.decorView).any { it.tag == "notes-page" })
        main { invoke("noteDetail", bookId, createdId) }
        assertEquals("", title().text.toString())
        main { body().setText("从空白文档开始记录想法"); assertTrue((page() as NoteEditorPage).flush()) }
        assertEquals("从空白文档开始记录想法", store.read(bookId).getJSONArray("notes").objects()
            .single { it.optString("id") == createdId }.getString("text"))
    }
    fun testOpeningNoteProvidesEditableBodyWithoutExtraEditAction() {
        assertEquals(initialBody, body().text.toString())
        assertEquals(initialTitle, title().text.toString())
        assertNotNull(body().keyListener)
        assertTrue(body().isFocusableInTouchMode)
        assertFalse(views(page()).filterIsInstance<Button>().any { it.isShown && it.text.toString() == "编辑" })
        assertFalse(instrumentation.uiAutomation.windows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD })
        listOf("返回", "撤销", "重做", "分享笔记", "更多笔记操作").forEach { assertNotNull(control(it)) }
        screenshot("opened")
    }

    fun testDirectEditAutosavesAndSurvivesBackAndReopen() {
        val revised = "把理解写成自己的话。\n下一次带着问题继续读。"
        main { body().requestFocus(); body().setText(revised) }
        waitFor("Direct editing must autosave the body") { storedNote().optString("text") == revised }
        clickText("完成")
        assertEquals(revised, body().text.toString())
        clickControl("返回")
        assertTrue(views(activity.window.decorView).any { it.tag == "notes-page" })
        reopen()
        assertEquals(revised, body().text.toString())
    }

    fun testLeavingImmediatelyCommitsPendingBodyEdit() {
        val revised = "刚刚输入的内容在返回时也应保存。"
        main {
            body().setText(revised)
            control("返回").performClick()
        }
        assertEquals(revised, storedNote().getString("text"))
        reopen()
        assertEquals(revised, body().text.toString())
    }

    fun testUndoAndRedoRestoreBodyChanges() {
        val revised = "重新审视自己的判断。"
        main { body().requestFocus(); body().setText(revised) }
        assertTrue(control("撤销").isEnabled)
        clickControl("撤销")
        assertEquals(initialBody, body().text.toString())
        assertTrue(control("重做").isEnabled)
        clickControl("重做")
        assertEquals(revised, body().text.toString())
        clickText("完成")
        assertEquals(revised, storedNote().getString("text"))
    }

    fun testSelectedTextFormattingPersistsAfterReopen() {
        main {
            body().requestFocus()
            body().setSelection(0, "理解一个问题".length)
        }
        clickText("格式")
        clickText("加粗")
        clickText("完成")
        val formatting = storedNote().optJSONArray("formatting")
        assertNotNull("Formatting must be stored with the note", formatting)
        assertTrue("Selected text formatting cannot be discarded", formatting!!.length() > 0)
        val savedFormatting = formatting.toString()
        reopen()
        assertEquals(initialBody, body().text.toString())
        assertEquals(savedFormatting, storedNote().getJSONArray("formatting").toString())
        val spans = body().text.getSpans(0, "理解一个问题".length, android.text.style.StyleSpan::class.java)
        assertTrue("Reopening restores bold text", spans.any { it.style and android.graphics.Typeface.BOLD != 0 })
    }

    fun testManualTitlePersistsAlongsideBodyEdits() {
        val manualTitle = "批判性思维与自己的价值观"
        main { title().requestFocus(); title().setText(manualTitle) }
        clickText("完成")
        assertEquals(manualTitle, storedNote().optString("title"))
        main { body().requestFocus(); body().append("\n记录新的阅读想法。") }
        clickText("完成")
        waitFor("Manual title must remain saved") { storedNote().optString("title") == manualTitle }
        reopen()
        assertEquals(manualTitle, title().text.toString())
        assertTrue(body().text.toString().endsWith("记录新的阅读想法。"))
    }

    fun testUndoOfSavedManualTitleSurvivesReopening() {
        main { title().requestFocus(); title().setText("新的手写标题") }
        waitFor("Title autosaves") { storedNote().optString("title") == "新的手写标题" }
        clickControl("撤销")
        clickText("完成")
        reopen()
        assertEquals(initialTitle, title().text.toString())
        assertFalse(storedNote().optBoolean("titleManual"))
    }

    fun testSplitFormattingCanBeClearedAgainAndPreservesOtherText() {
        main { body().requestFocus(); body().setSelection(0, 12) }
        clickText("格式"); clickText("加粗")
        main { body().setSelection(4, 8) }
        clickText("格式"); clickText("正文")
        main { body().setSelection(0, 4) }
        clickText("格式"); clickText("正文")
        clickText("完成")
        reopen()
        val styles = body().text.getSpans(0, body().length(), android.text.style.StyleSpan::class.java)
        assertTrue(styles.none { body().text.getSpanStart(it) < 8 })
        assertTrue(styles.any { body().text.getSpanStart(it) == 8 && body().text.getSpanEnd(it) == 12 })
    }

    fun testMixedBoldSelectionBecomesFullyBold() {
        main { body().requestFocus(); body().setSelection(0, 4) }
        clickText("格式"); clickText("加粗")
        main { body().setSelection(0, 8) }
        clickText("格式"); clickText("加粗"); clickText("完成")
        reopen()
        val styles = body().text.getSpans(0, 8, android.text.style.StyleSpan::class.java)
        assertTrue(styles.any { body().text.getSpanStart(it) == 0 && body().text.getSpanEnd(it) == 8 })
    }

    fun testComposingDecorationIsNotPersistedAsDocumentFormatting() {
        main {
            body().requestFocus()
            body().append("继续思考")
            body().text.setSpan(android.text.style.UnderlineSpan(), 0, 4,
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE or android.text.Spanned.SPAN_COMPOSING)
        }
        clickText("完成")
        reopen()
        assertTrue(body().text.getSpans(0, body().length(), android.text.style.UnderlineSpan::class.java).isEmpty())
        assertTrue(body().text.toString().endsWith("继续思考"))
    }

    fun testEditingToolbarAndDoneRemainReachableAboveRealKeyboard() {
        val automation = instrumentation.uiAutomation
        val field = automation.rootInActiveWindow.findAccessibilityNodeInfosByText("笔记内容").first()
        assertTrue(field.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        waitFor("Editing requires a visible native keyboard") {
            automation.windows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
        }
        val keyboard = automation.windows.first { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
        val keyboardBounds = Rect()
        keyboard.getBoundsInScreen(keyboardBounds)
        val done = views(page()).filterIsInstance<Button>().single { it.isShown && it.text.toString() == "完成" }
        val format = views(page()).filterIsInstance<Button>().single { it.isShown && it.text.toString() == "格式" }
        val minTouch = (48 * activity.resources.displayMetrics.density).toInt()
        listOf(done, format).forEach { action ->
            val rect = bounds(action)
            assertTrue("Toolbar action remains above the keyboard: ${action.text}", rect.bottom <= keyboardBounds.top)
            assertTrue("Toolbar action has a complete touch target: ${action.text}", rect.height() >= minTouch)
            assertTrue("Toolbar action stays inside the editor", bounds(page()).contains(rect))
        }
        screenshot("keyboard")
        val revised = "在键盘打开时完成这则笔记。"
        main { body().setText(revised) }
        val target = bounds(done)
        val now = SystemClock.uptimeMillis()
        instrumentation.sendPointerSync(android.view.MotionEvent.obtain(now, now, android.view.MotionEvent.ACTION_DOWN, target.exactCenterX(), target.exactCenterY(), 0))
        instrumentation.sendPointerSync(android.view.MotionEvent.obtain(now, now + 60, android.view.MotionEvent.ACTION_UP, target.exactCenterX(), target.exactCenterY(), 0))
        idle()
        assertEquals(revised, storedNote().getString("text"))
        assertNotNull(page())
    }

    fun testLongNoteScrollsWithoutCoveringFloatingTools() {
        val longBody = (1..24).joinToString("\n\n") {
            "第${it}段　强势批判性思维并不一定要迫使我们放弃原来的信念。检验这些信念之后，我们可能更加坚定，也可能发现新的问题。"
        }
        store.update(bookId) { book ->
            book.getJSONArray("notes").objects().single { it.optString("id") == noteId }
                .put("title", "批判性思维基础与价值观").put("text", longBody)
        }
        reopen()
        screenshot("long")
        val scroller = views(page()).filterIsInstance<ScrollView>().single()
        main { scroller.scrollTo(0, scroller.getChildAt(0).height) }
        assertTrue("Long note content scrolls", scroller.scrollY > 0)
        assertEquals(longBody, body().text.toString())
        assertTrue(control("更多笔记操作").getGlobalVisibleRect(Rect()))
        screenshot("long-scrolled")
    }

    fun testTypingAtEndOfLongNoteKeepsCaretAboveFloatingTools() {
        val automation = instrumentation.uiAutomation
        val field = automation.rootInActiveWindow.findAccessibilityNodeInfosByText("笔记内容").first()
        assertTrue(field.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        waitFor("Native keyboard must open") { automation.windows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD } }
        val longBody = (1..35).joinToString("\n") { "阅读与思考需要回到原文，检验我们自己的判断。" }
        main { body().setText(longBody); body().setSelection(body().length()); body().append("\n继续写下新想法。") }
        SystemClock.sleep(500); idle()
        val location = IntArray(2)
        body().getLocationOnScreen(location)
        val caretBottom = location[1] + body().layout.getLineBottom(body().lineCount - 1) - body().scrollY
        val toolbarTop = bounds(control("语音输入笔记")).top
        assertTrue("Caret $caretBottom must stay above floating controls $toolbarTop", caretBottom <= toolbarTop)
        screenshot("long-keyboard")
    }
}
