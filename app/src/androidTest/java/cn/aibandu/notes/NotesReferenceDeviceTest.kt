package cn.aibandu.notes

import android.graphics.Rect
import android.os.SystemClock
import android.test.ActivityInstrumentationTestCase2
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.ScrollView
import android.widget.TextView
import cn.aibandu.MainActivity
import cn.aibandu.SpeechHttpsFixture
import cn.aibandu.ai.AiTasks
import cn.aibandu.data.KeyVault
import cn.aibandu.data.Store
import cn.aibandu.data.json
import cn.aibandu.data.obj
import cn.aibandu.data.objects
import cn.aibandu.reader.ReadingPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

@Suppress("DEPRECATION")
class NotesReferenceDeviceTest : ActivityInstrumentationTestCase2<MainActivity>(MainActivity::class.java) {
    private val bookId = "book:notes-reference-test"
    private lateinit var store: Store
    private lateinit var previousConfig: JSONObject

    private fun views(root: View): List<View> = listOf(root) +
        if (root is ViewGroup) (0 until root.childCount).flatMap { views(root.getChildAt(it)) } else emptyList()

    private fun idle() {
        instrumentation.waitForIdleSync()
        SystemClock.sleep(150)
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

    private fun openNotes() {
        main {
            MainActivity::class.java.getDeclaredMethod("notes", String::class.java).apply {
                isAccessible = true
            }.invoke(activity, bookId)
        }
    }

    private fun page() = views(activity.window.decorView).single { it.tag == "notes-page" }
    private fun rows() = views(page()).filter { it.tag?.toString()?.startsWith("note-row:") == true }
    private fun rowIds() = rows().map { it.tag.toString().removePrefix("note-row:") }.toSet()
    private fun control(label: String) = views(activity.window.decorView).first {
        it.isShown && it.contentDescription?.toString() == label
    }

    private fun clickControl(label: String) = main { control(label).performClick() }
    private fun clickText(label: String) {
        val button = views(activity.window.decorView).filterIsInstance<Button>().firstOrNull {
            it.isShown && it.text.toString() == label
        }
        if (button != null) {
            main { button.performClick() }
            return
        }
        val node = instrumentation.uiAutomation.rootInActiveWindow.findAccessibilityNodeInfosByText(label).first {
            it.isClickable && (it.text?.toString() == label || it.contentDescription?.toString() == label)
        }
        assertTrue(node.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK))
        idle()
    }

    private fun openRow(id: String) = main { rows().single { it.tag == "note-row:$id" }.performClick() }
    private fun back() = main { activity.onBackPressed() }
    private fun input() = views(activity.window.decorView).filterIsInstance<EditText>().single { it.isShown }
    private fun setActiveInput(text: String) {
        fun find(node: android.view.accessibility.AccessibilityNodeInfo): android.view.accessibility.AccessibilityNodeInfo? {
            if (node.className == "android.widget.EditText") return node
            for (index in 0 until node.childCount) {
                val child = node.getChild(index) ?: continue
                find(child)?.let { return it }
            }
            return null
        }
        val field = find(instrumentation.uiAutomation.rootInActiveWindow)!!
        val args = android.os.Bundle().apply {
            putCharSequence(android.view.accessibility.AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        assertTrue(field.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_SET_TEXT, args))
        idle()
    }

    private fun waitFor(message: String, condition: () -> Boolean) {
        for (attempt in 0..100) {
            idle()
            if (condition()) return
        }
        fail(message)
    }

    private fun writeNote(text: String): JSONObject {
        clickControl("写笔记")
        setActiveInput(text)
        clickText("保存")
        return store.read(bookId).getJSONArray("notes").objects().single { it.optString("text") == text }
    }

    private fun storedNote(id: String) = store.read(bookId).getJSONArray("notes").objects().single { it.optString("id") == id }
    private fun bounds(view: View): Rect {
        val location = IntArray(2)
        view.getLocationOnScreen(location)
        return Rect(location[0], location[1], location[0] + view.width, location[1] + view.height)
    }

    private fun screenshot(name: String) {
        val bitmap = instrumentation.uiAutomation.takeScreenshot()
        File(instrumentation.targetContext.filesDir, "notes-reference-$name.png").outputStream().use {
            bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }
        bitmap.recycle()
    }

    override fun setUp() {
        super.setUp()
        store = Store.get(activity)
        previousConfig = store.config()
        store.delete(bookId)
        val notes = JSONArray()
        val titles = listOf(
            "批判性思维需要给判断留出时间",
            "把这一段写成自己的理解",
            "与伴读讨论理解和责任",
            "从问题回到原文寻找依据",
            "午后阅读时想到的一个问题"
        )
        titles.forEachIndexed { index, title ->
            notes.put(obj(
                "id" to "n$index",
                "text" to "$title\n保留问题，也保留重新阅读和继续思考的空间。",
                "scopeTitle" to if (index == 2 || index == 3) "讨论摘记" else "我的想法",
                "conversation" to if (index == 2 || index == 3) "c1" else "",
                "sources" to JSONArray(),
                "created" to (1791792000000L - index * 86400000L),
                "updated" to (1791792000000L - index * 86400000L)
            ))
        }
        val text = "理解一个问题，需要回到原文与自己的经验中。"
        val book = obj(
            "id" to bookId, "title" to "阅读与思考", "author" to "伴读编辑部", "cover" to "",
            "analysisComplete" to true, "analysisPaused" to true, "status" to "全书理解完成",
            "segments" to JSONArray().put(obj("id" to "s0", "text" to text, "html" to "<p>$text</p>")),
            "chapters" to JSONArray().put(obj("id" to "c0", "title" to "关于阅读", "start" to 0, "end" to 1)),
            "locations" to JSONObject(), "scopes" to JSONObject(),
            "conversations" to JSONArray().put(obj("id" to "c1", "scope" to "book", "messages" to JSONArray())),
            "notes" to notes, "position" to obj("segment" to "s0", "offset" to 0)
        )
        store.update(bookId) { target -> book.keys().forEach { target.put(it, book.get(it)) } }
        store.update("config") { ReadingPreferences().writeTo(it); it.remove("encryptedKey") }
        openNotes()
    }

    override fun tearDown() {
        try {
            AiTasks.stopBook(bookId)
            main { activity.shelf() }
            store.delete(bookId)
            store.update("config") { target ->
                target.keys().asSequence().toList().forEach { target.remove(it) }
                previousConfig.keys().forEach { target.put(it, previousConfig.get(it)) }
            }
        } finally {
            super.tearDown()
        }
    }

    fun testReferenceLayoutUsesOneGroupedListAndFloatingAdd() {
        store.update(bookId) { book ->
            book.getJSONArray("notes").objects().take(4).forEach { it.put("conversation", "c1") }
        }
        openNotes()
        val root = page()
        val allViews = views(root)
        val group = allViews.single { it.tag == "notes-list" }
        val entries = rows()
        assertEquals(5, entries.size)
        assertFalse(allViews.filterIsInstance<TextView>().any { it.text.toString() == "笔记" })
        assertTrue(control("返回").isClickable)
        assertFalse(allViews.filterIsInstance<Button>().any { it.text.toString() in listOf("总览", "讨论", "书架", "听书", "我") })
        assertTrue(allViews.none { it.contentDescription == "编辑" || it.contentDescription == "删除" })
        assertNotNull(group.background)
        val groupBounds = bounds(group)
        entries.forEach { entry ->
            assertSame("All note entries share the grouped list", group, entry.parent.parent)
            assertTrue(entry is Button)
            assertTrue(entry.isClickable)
            assertEquals(0f, entry.elevation)
            val rect = bounds(entry)
            assertTrue(rect.left >= groupBounds.left && rect.right <= groupBounds.right)
            assertTrue(entry.height >= (48 * activity.resources.displayMetrics.density).toInt())
        }
        entries.zipWithNext().forEach { (first, second) ->
            assertTrue("List rows are vertically ordered", bounds(first).bottom <= bounds(second).top)
        }
        val add = control("写笔记")
        val addBounds = bounds(add)
        val rootBounds = bounds(root)
        val minTouch = (48 * activity.resources.displayMetrics.density).toInt()
        assertTrue(addBounds.width() >= minTouch && addBounds.height() >= minTouch)
        assertTrue(addBounds.centerX() > rootBounds.centerX())
        assertTrue(addBounds.centerY() > rootBounds.centerY())
        assertTrue(rootBounds.contains(addBounds))
        listOf("返回", "搜索笔记", "更多笔记操作", "选择书籍，当前为阅读与思考").forEach { assertTrue(control(it).isClickable) }
        assertFalse(allViews.filterIsInstance<TextView>().any { it.text.toString() in listOf("全部", "默认", "我的收藏", "讨论摘记") })
        val selector = allViews.filterIsInstance<Button>().single { it.tag == "notes-book-selector" }
        assertEquals("阅读与思考", selector.text.toString())
        assertTrue(bounds(selector).right <= bounds(control("搜索笔记")).left)
        screenshot("list")
    }

    fun testRoundBackButtonLeavesNotesPage() {
        clickControl("返回")
        assertFalse(views(activity.window.decorView).any { it.isShown && it.tag == "notes-page" })
    }
    fun testCreatedDatesOrderImportedNotesRegardlessOfArrayOrder() {
        store.update(bookId) { book ->
            book.put("notes", book.getJSONArray("notes").objects().reversed().json())
        }
        openNotes()
        assertEquals(listOf("n0", "n1", "n2", "n3", "n4"), rows().map { it.tag.toString().removePrefix("note-row:") })
    }

    fun testSearchClearsImmediatelyAndShowsEmptyResults() {
        clickControl("搜索笔记")
        main { input().setText("责任") }
        assertEquals(setOf("n2"), rowIds())
        main { input().setText("没有这样的笔记内容") }
        assertTrue(rows().isEmpty())
        assertTrue(views(page()).filterIsInstance<TextView>().any { it.isShown && it.text.toString().contains("没有") })
        screenshot("search-empty")
        clickControl("清空搜索")
        assertEquals("", input().text.toString())
        assertEquals(5, rows().size)
        assertTrue(input().hasFocus())
    }

    fun testBookTitleSwitchesNotesAndRestoresSearch() {
        val otherId = "book:notes-switch-test"
        val other = JSONObject(store.read(bookId).toString()).apply {
            put("id", otherId)
            put("title", "另一本书的长书名用于验证标题切换与窄屏省略")
            put("notes", JSONArray())
        }
        store.update(otherId) { target -> other.keys().forEach { target.put(it, other.get(it)) } }
        try {
            clickControl("搜索笔记")
            main { input().setText("自己的理解") }
            clickControl("关闭搜索")
            clickControl("选择书籍，当前为阅读与思考")
            clickText(other.getString("title"))
            assertTrue(rows().isEmpty())
            assertEquals(other.getString("title"), views(page()).filterIsInstance<Button>().single { it.tag == "notes-book-selector" }.text.toString())
            screenshot("book-switch")
            clickControl("选择书籍，当前为${other.getString("title")}")
            clickText("阅读与思考")
            assertEquals(5, rows().size)
        } finally {
            store.delete(otherId)
        }
    }
    fun testFavoritePersistsAcrossDetailAndListNavigation() {
        openRow("n0")
        assertTrue(views(activity.window.decorView).any { it.tag == "note-editor-page" })
        clickControl("更多笔记操作")
        clickText("收藏笔记")
        assertTrue(store.read(bookId).getJSONArray("notes").objects().single { it.optString("id") == "n0" }.optBoolean("favorite"))
        clickControl("更多笔记操作")
        assertTrue(instrumentation.uiAutomation.rootInActiveWindow.findAccessibilityNodeInfosByText("取消收藏").any { it.isClickable })
        clickText("关闭")
        back()
        assertEquals(5, rows().size)
        openRow("n0")
        clickControl("更多笔记操作")
        clickText("取消收藏")
        back()
        assertEquals(5, rows().size)
        assertFalse(store.read(bookId).getJSONArray("notes").objects().single { it.optString("id") == "n0" }.optBoolean("favorite"))
    }

    fun testWritingNewNoteSavesThroughFloatingButton() {
        val text = "今天读书时想到的问题\n写下来，下一次继续思考。"
        val saved = writeNote(text)
        val notes = store.read(bookId).getJSONArray("notes").objects()
        assertEquals(6, notes.size)
        assertTrue(saved.optString("conversation").isBlank())
        assertTrue(rowIds().contains(saved.optString("id")))
        waitFor("Unconfigured AI retains a readable fallback title") { storedNote(saved.getString("id")).optString("titleStatus") == "unconfigured" }
        screenshot("created")
    }

    fun testLocalAiGeneratesSavedTitleAndRefreshesTheList() {
        SpeechHttpsFixture(instrumentation.context).use { endpoint ->
            val expectedTitle = "阅读中的理解与责任"
            endpoint.chatReply = expectedTitle
            store.update("config") {
                it.put("baseUrl", endpoint.endpoint).put("model", "fixture").put("encryptedKey", KeyVault.encrypt("fixture-key")).put("budget", 64000)
            }
            val text = "理解事情发生的原因，并不妨碍我们承担自己的责任。"
            val noteId = writeNote(text).getString("id")
            waitFor("Local AI title was not committed") { storedNote(noteId).optString("titleStatus") == "ready" }
            assertEquals(text, storedNote(noteId).getString("text"))
            assertEquals(expectedTitle, storedNote(noteId).getString("title"))
            waitFor("Generated title was not refreshed in list") {
                views(page()).filterIsInstance<TextView>().any { it.text.toString() == expectedTitle }
            }
            assertEquals(1, endpoint.calls.size)
            val call = endpoint.calls.single()
            assertTrue(call.path.endsWith("/chat/completions"))
            assertEquals("Bearer fixture-key", call.authorization)
            assertTrue(call.body.contains(text))
            screenshot("ai-title")
        }
    }

    fun testLocalAiFailureKeepsNoteAndRetryGeneratesTitle() {
        SpeechHttpsFixture(instrumentation.context).use { endpoint ->
            endpoint.chatReply = "重新阅读时继续提出问题"
            endpoint.reject = true
            store.update("config") {
                it.put("baseUrl", endpoint.endpoint).put("model", "fixture").put("encryptedKey", KeyVault.encrypt("fixture-key")).put("budget", 64000)
            }
            val text = "把尚未理解的问题记下来，重新阅读时继续寻找线索。"
            val noteId = writeNote(text).getString("id")
            waitFor("HTTP failure was not recorded") { storedNote(noteId).optString("titleStatus") == "failed" }
            assertEquals(text, storedNote(noteId).getString("text"))
            assertTrue(storedNote(noteId).optString("title").isNotBlank())
            assertEquals(6, rows().size)
            openRow(noteId)
            endpoint.reject = false
            clickControl("生成笔记标题")
            clickText("重试生成标题")
            waitFor("Retry did not generate title") { storedNote(noteId).optString("titleStatus") == "ready" }
            back()
            assertEquals("重新阅读时继续提出问题", storedNote(noteId).getString("title"))
            assertEquals(text, storedNote(noteId).getString("text"))
            assertEquals(2, endpoint.calls.size)
        }
    }

    fun testInterruptedPersistedTitleGenerationOffersRetry() {
        store.update(bookId) { book ->
            book.getJSONArray("notes").objects().single { it.optString("id") == "n0" }
                .put("title", "中断前的临时标题").put("titleStatus", "generating").put("titleRequest", "interrupted-request")
        }
        assertFalse(NoteTitles.isGenerating(bookId, "n0"))
        SpeechHttpsFixture(instrumentation.context).use { endpoint ->
            val expectedTitle = "给批判性思考留出判断的时间"
            endpoint.chatReply = expectedTitle
            store.update("config") {
                it.put("baseUrl", endpoint.endpoint).put("model", "fixture").put("encryptedKey", KeyVault.encrypt("fixture-key")).put("budget", 64000)
            }
            openRow("n0")
            assertFalse(views(activity.window.decorView).filterIsInstance<TextView>().any { it.isShown && it.text.toString() == "正在生成标题" })
            clickControl("生成笔记标题")
            clickText("重试生成标题")
            waitFor("Interrupted generation could not be retried") { storedNote("n0").optString("titleStatus") == "ready" }
            waitFor("Retried title did not refresh in the open detail") {
                views(activity.window.decorView).filterIsInstance<TextView>().any { it.text.toString() == expectedTitle }
            }
            assertFalse(storedNote("n0").has("titleRequest"))
        }
    }

    fun testLaterAiConfigurationEnablesGeneratingUnconfiguredNoteTitle() {
        val saved = writeNote("把阅读中的新问题记录下来，下次带着问题继续读。")
        val noteId = saved.getString("id")
        waitFor("Missing unconfigured title state") { storedNote(noteId).optString("titleStatus") == "unconfigured" }
        openRow(noteId)
        clickControl("生成笔记标题")
        assertTrue(instrumentation.uiAutomation.rootInActiveWindow.findAccessibilityNodeInfosByText("配置 AI 生成标题").any { it.isClickable })
        clickText("关闭")
        back()
        SpeechHttpsFixture(instrumentation.context).use { endpoint ->
            val expectedTitle = "带着新问题继续阅读"
            endpoint.chatReply = expectedTitle
            store.update("config") {
                it.put("baseUrl", endpoint.endpoint).put("model", "fixture").put("encryptedKey", KeyVault.encrypt("fixture-key")).put("budget", 64000)
            }
            openRow(noteId)
            clickControl("生成笔记标题")
            clickText("生成笔记标题")
            waitFor("New AI configuration did not generate a title") { storedNote(noteId).optString("titleStatus") == "ready" }
            waitFor("Generated title did not refresh in open detail") {
                views(activity.window.decorView).filterIsInstance<TextView>().any { it.text.toString() == expectedTitle }
            }
            assertEquals(saved.getString("text"), storedNote(noteId).getString("text"))
        }
    }

    fun testBackgroundTitleWithoutActivityCallbackRefreshesOpenList() {
        SpeechHttpsFixture(instrumentation.context).use { endpoint ->
            val expectedTitle = "自己的理解来自认真阅读与思考"
            endpoint.chatReply = expectedTitle
            endpoint.chatDelay = 1200L
            store.update("config") {
                it.put("baseUrl", endpoint.endpoint).put("model", "fixture").put("encryptedKey", KeyVault.encrypt("fixture-key")).put("budget", 64000)
            }
            NoteTitles.generate(store, bookId, "n1")
            waitFor("Background title request did not start") { endpoint.calls.isNotEmpty() }
            assertTrue(NoteTitles.isGenerating(bookId, "n1"))
            openNotes()
            waitFor("Background title request did not finish") { storedNote("n1").optString("titleStatus") == "ready" }
            waitFor("A title completed without an Activity callback must refresh the open list") {
                views(page()).filterIsInstance<TextView>().any { it.text.toString() == expectedTitle }
            }
            assertTrue(rows().single { it.tag == "note-row:n1" }.contentDescription.toString().startsWith(expectedTitle))
        }
    }

    fun testDeleteConfirmationCancelAndConfirmPreserveListNavigation() {
        openRow("n1")
        clickControl("更多笔记操作")
        clickText("删除")
        assertTrue(store.read(bookId).getJSONArray("notes").objects().any { it.optString("id") == "n1" })
        clickText("取消")
        assertNotNull(control("更多笔记操作"))
        clickControl("更多笔记操作")
        clickText("删除")
        clickText("确认")
        assertEquals(setOf("n0", "n2", "n3", "n4"), rowIds())
        assertFalse(store.read(bookId).getJSONArray("notes").objects().any { it.optString("id") == "n1" })
    }

    fun testNewNoteSaveStaysReachableAboveRealKeyboard() {
        val automation = instrumentation.uiAutomation
        automation.serviceInfo = automation.serviceInfo.apply {
            flags = flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
        clickControl("写笔记")
        val field = automation.rootInActiveWindow.findAccessibilityNodeInfosByText("笔记内容").first()
        assertTrue(field.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK))
        SystemClock.sleep(800)
        idle()
        val keyboard = automation.windows.firstOrNull { it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD }
        assertNotNull("The keyboard must actually be visible", keyboard)
        val imeBounds = Rect()
        keyboard!!.getBoundsInScreen(imeBounds)
        setActiveInput("在键盘打开时保存新建笔记。")
        val save = automation.rootInActiveWindow.findAccessibilityNodeInfosByText("保存").first { it.className == "android.widget.Button" && it.text == "保存" }
        val saveBounds = Rect()
        save.getBoundsInScreen(saveBounds)
        assertTrue(saveBounds.height() >= (48 * activity.resources.displayMetrics.density).toInt())
        assertTrue("Save action clears the IME", saveBounds.bottom <= imeBounds.top)
        screenshot("create-keyboard")
        val now = SystemClock.uptimeMillis()
        instrumentation.sendPointerSync(android.view.MotionEvent.obtain(now, now, android.view.MotionEvent.ACTION_DOWN, saveBounds.exactCenterX(), saveBounds.exactCenterY(), 0))
        instrumentation.sendPointerSync(android.view.MotionEvent.obtain(now, now + 60, android.view.MotionEvent.ACTION_UP, saveBounds.exactCenterX(), saveBounds.exactCenterY(), 0))
        idle()
        assertEquals(6, rows().size)
        assertTrue(store.read(bookId).getJSONArray("notes").objects().any { it.optString("text") == "在键盘打开时保存新建笔记。" })
    }

    fun testSearchSurvivesOpeningNoteDetails() {
        clickControl("搜索笔记")
        main { input().setText("自己的理解") }
        assertEquals(setOf("n1"), rowIds())
        openRow("n1")
        back()
        assertEquals(setOf("n1"), rowIds())
        assertEquals("自己的理解", input().text.toString())
        clickControl("清空搜索")
        assertEquals(5, rows().size)
    }

    fun testListScrollSurvivesOpeningNoteDetails() {
        store.update(bookId) { book ->
            val notes = book.getJSONArray("notes")
            for (index in 5..24) notes.put(obj(
                "id" to "n$index", "text" to "第${index + 1}则阅读笔记\n继续记录自己的理解。",
                "scopeTitle" to "我的想法", "sources" to JSONArray(), "created" to (1791792000000L - index * 86400000L)
            ))
        }
        openNotes()
        val scroll = views(page()).filterIsInstance<ScrollView>().single()
        main { scroll.scrollTo(0, 650) }
        val original = scroll.scrollY
        assertTrue(original > 0)
        openRow("n5")
        back()
        val restored = views(page()).filterIsInstance<ScrollView>().single()
        assertEquals(original, restored.scrollY)
        screenshot("scrolled")
    }
}
