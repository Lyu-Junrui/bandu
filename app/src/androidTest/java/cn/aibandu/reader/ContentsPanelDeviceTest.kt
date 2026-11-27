package cn.aibandu.reader

import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.SystemClock
import android.test.ActivityInstrumentationTestCase2
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.webkit.WebView
import android.widget.Button
import android.widget.EditText
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import cn.aibandu.MainActivity
import cn.aibandu.ai.AiTasks
import cn.aibandu.ai.BookOverview
import cn.aibandu.content.Epub
import cn.aibandu.data.Store
import cn.aibandu.data.obj
import cn.aibandu.data.objects
import cn.aibandu.library.BookCoverView
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@Suppress("DEPRECATION")
class ContentsPanelDeviceTest : ActivityInstrumentationTestCase2<MainActivity>(MainActivity::class.java) {
    private lateinit var host: MainActivity

    override fun setUp() {
        super.setUp()
        host = activity
        instrumentation.waitForIdleSync()
        waitFor("The startup screen did not reach the shelf") {
            var shelfVisible = false
            main {
                shelfVisible = nodes(host.window.decorView).filterIsInstance<EditText>()
                    .any { it.isShown && it.contentDescription?.toString() == "搜索书架" }
            }
            shelfVisible
        }
    }

    private data class PanelEvent(val name: String, val dialogShowing: Boolean)

    private val chapterTitles = listOf(
        "推荐序1", "推荐序2", "推荐序3", "测一测", "中文版序", "前言",
        "01福格行为模型，影响行为的要素只有3个",
        "3要素齐备，行为才能发生", "理解行为，就能影响行为", "解决行为问题的3个步骤",
        "用福格行为模型观察世界", "02要素1，动机，找到实现愿望的黄金",
        "把愿望拆成具体的行为", "让行动变得更容易", "03要素2，能力，从微小改变开始",
        "04要素3，提示，让行为自然发生", "让微习惯持续生长", "一起改变，走得更远",
        "设计自己的微习惯", "辨认生活中的提示", "找到适合自己的起点", "用庆祝建立积极感受",
        "观察行动带来的变化", "从一次尝试走向持续行动", "在关系中支持彼此", "把改变带回日常生活"
    )
    private val displayedPages = listOf(7, 15, 23, 31, 33, 48, 88, 94, 118, 124, 129, 140, 156, 168, 180, 201, 226, 244, 250, 258, 264, 273, 282, 295, 307, 318)
    private val outlineEnding = "让微小的成功自然延续，把改变带回日常生活。"

    fun testContentsOutlineAndSearch() {
        val events = mutableListOf<PanelEvent>()
        val dialog = openPanel(templateBook(), events)
        try {
            assertSelectedTab(dialog, outlineSelected = false)
            main {
                val bottom=textButton(dialog.window!!.decorView,"去底部")
                assertEquals("The floating action must stay on one line",1,bottom.layout.lineCount)
                val icon=bottom.compoundDrawablesRelative[0]!!.bounds.width()
                val needed=bottom.paint.measureText(bottom.text.toString())+icon+bottom.compoundDrawablePadding+bottom.paddingLeft+bottom.paddingRight
                assertTrue("The floating action label is clipped",needed<=bottom.width+1)
            }
            capture("contents-panel.png")
            showCurrentChapter(dialog)
            assertVisibleText(dialog, "当前读到")
            clickText(dialog, "添加书签")
            assertTrue("Adding a bookmark keeps the contents open", dialog.isShowing)
            clickText(dialog, "已添加书签")
            assertTrue("Removing a bookmark keeps the contents open", dialog.isShowing)
            assertEquals(
                listOf(PanelEvent("bookmark:true", true), PanelEvent("bookmark:false", true)),
                events
            )
            clickText(dialog, "AI 大纲")
            assertSelectedTab(dialog, outlineSelected = true)
            assertVisibleText(dialog, "本书从动机、能力与提示展开")
            capture("contents-outline.png")
            clickText(dialog, "去底部")
            waitFor("The outline did not scroll to its final paragraph") {
                var atBottom = false
                main {
                    val scroller = nodes(dialog.window!!.decorView).filterIsInstance<ScrollView>().single()
                    val content = scroller.getChildAt(0)
                    atBottom = scroller.scrollY > 0 && content.bottom <= scroller.scrollY + scroller.height + 2
                }
                atBottom
            }
            assertTrue("Scrolling the outline keeps the panel open", dialog.isShowing)
            clickText(dialog, "目录")
            assertSelectedTab(dialog, outlineSelected = false)
            clickText(dialog, "去底部")
            assertVisibleText(dialog, chapterTitles.last())
            assertTrue("Scrolling the directory keeps the panel open", dialog.isShowing)
            clickText(dialog, "搜本书")
            assertFalse("Searching dismisses the contents", dialog.isShowing)
            assertEquals(PanelEvent("search", false), events.last())
            assertFalse("Tab switches and scrolling must not open a chapter", events.any { it.name.startsWith("read:") })
        } finally {
            main { dialog.dismiss() }
        }
    }

    fun testCurrentChapterAndChapterRowsDismissBeforeDispatch() {
        val events = mutableListOf<PanelEvent>()
        var dialog: AlertDialog? = null
        try {
            dialog = openPanel(templateBook(), events)
            showCurrentChapter(dialog)
            clickText(dialog, "当前读到")
            assertEquals(listOf(PanelEvent("current", false)), events)
            assertFalse(dialog.isShowing)
            dialog = openPanel(templateBook(), events)
            clickText(dialog, chapterTitles[2])
            assertEquals(PanelEvent("read:c2", false), events.last())
            assertFalse(dialog.isShowing)
        } finally {
            main { dialog?.dismiss() }
        }
    }

    fun testBottomToolbarClosesAndDispatchesEachTool() {
        val tools = listOf(
            "关闭目录" to null, "阅读进度" to "progress", "切换夜间模式" to "theme",
            "屏幕亮度" to "brightness", "阅读设置" to "settings"
        )
        tools.forEach { (description, expectedEvent) ->
            val events = mutableListOf<PanelEvent>()
            val dialog = openPanel(templateBook(), events)
            try {
                main {
                    val buttons = nodes(dialog.window!!.decorView).filterIsInstance<Button>()
                    tools.forEach { (label, _) ->
                        val button = buttons.single { it.isShown && it.contentDescription?.toString() == label }
                        assertTrue("Bottom tool is outside the window: $label", button.getGlobalVisibleRect(Rect()))
                        assertTrue("Bottom tool has no touch target: $label", button.height >= host.resources.displayMetrics.density * 48)
                        val windowInsets=dialog.window!!.decorView.rootWindowInsets
                        val navigation=if(android.os.Build.VERSION.SDK_INT>=30)windowInsets.getInsets(android.view.WindowInsets.Type.navigationBars()).bottom
                            else maxOf(windowInsets.stableInsetBottom,windowInsets.systemWindowInsetBottom)
                        val bounds=Rect();button.getGlobalVisibleRect(bounds)
                        assertTrue("Bottom tool overlaps system navigation: $label",bounds.bottom<=dialog.window!!.decorView.height-navigation)
                    }
                    assertTrue(buttons.single { it.contentDescription?.toString() == "关闭目录" }.isSelected)
                }
                clickDescription(dialog, description)
                assertFalse("A reading tool closes the contents first", dialog.isShowing)
                val expected = expectedEvent?.let { listOf(PanelEvent(it, false)) } ?: emptyList()
                assertEquals("Unexpected callback for $description", expected, events)
            } finally {
                main { dialog.dismiss() }
            }
        }
        val events = mutableListOf<PanelEvent>()
        val dialog = openPanel(templateBook(), events, ReadingPreferences(theme = "night").colors)
        try {
            capture("contents-night.png")
            clickDescription(dialog, "切换日间模式")
            assertEquals(listOf(PanelEvent("theme", false)), events)
            assertFalse(dialog.isShowing)
        } finally {
            main { dialog.dismiss() }
        }
    }

    fun testEmptyOutlineRetryDismissesBeforeDispatch() {
        val book = templateBook().apply { remove("bookOverview") }
        val events = mutableListOf<PanelEvent>()
        val dialog = openPanel(book, events)
        try {
            clickText(dialog, "AI 大纲")
            assertSelectedTab(dialog, outlineSelected = true)
            clickText(dialog, "生成 AI 大纲")
            assertEquals(listOf(PanelEvent("retry", false)), events)
            assertFalse(dialog.isShowing)
        } finally {
            main { dialog.dismiss() }
        }
    }

    fun testEmptyDirectoryDoesNotCoverSelectedOutline() {
        val book = templateBook().put("chapters", JSONArray())
        val events = mutableListOf<PanelEvent>()
        val dialog = openPanel(book, events)
        try {
            assertSelectedTab(dialog, outlineSelected = false)
            assertVisibleText(dialog, "本书暂无目录")
            clickText(dialog, "AI 大纲")
            assertSelectedTab(dialog, outlineSelected = true)
            assertVisibleText(dialog, "本书从动机、能力与提示展开")
            main {
                assertFalse("The empty-directory view covers the selected outline", nodes(dialog.window!!.decorView)
                    .filterIsInstance<TextView>().any { it.isShown && it.text.toString() == "本书暂无目录" })
            }
            clickText(dialog, "目录")
            assertSelectedTab(dialog, outlineSelected = false)
            assertVisibleText(dialog, "本书暂无目录")
            assertTrue("Switching empty-directory tabs invokes no business action", events.isEmpty())
        } finally {
            main { dialog.dismiss() }
        }
    }

    fun testShelfReaderContentsFlowPersistsOnlyTemporaryBookmarks() {
        val store = Store.get(instrumentation.targetContext)
        val id = "book:contents-flow-${UUID.randomUUID()}"
        val title = "目录流程验证-${id.takeLast(8)}"
        try {
            val book = createReadingFixture(store, id, title)
            main {
                host.shelf()
                nodes(host.window.decorView).filterIsInstance<EditText>()
                    .single { it.contentDescription?.toString() == "搜索书架" }.setText(title)
            }
            main {
                val cover = nodes(host.window.decorView).filterIsInstance<BookCoverView>().single {
                    it.isShown && it.contentDescription?.toString()?.startsWith("$title，") == true
                }
                assertTrue("The shelf cover must open the real reading screen", cover.performClick())
            }
            lateinit var reader: ReaderView
            main { reader = nodes(host.window.decorView).filterIsInstance<ReaderView>().single() }
            waitFor("The temporary EPUB did not finish pagination") { reader.ready }
            readerCapture(reader)
            val visualReady = CountDownLatch(1)
            main {
                reader.postVisualStateCallback(0L, object : WebView.VisualStateCallback() {
                    override fun onComplete(requestId: Long) { visualReady.countDown() }
                })
            }
            assertTrue("The reading compositor did not become ready", visualReady.await(10, TimeUnit.SECONDS))
            val initialPage = readerCapture(reader)
            openReaderContents(reader)
            waitFor("The real contents panel did not show the current position") {
                activeNodes("当前读到").any { it.isVisibleToUser }
            }
            capture("contents-reader-flow.png")
            val bookmarkPosition = store.read(id).getJSONObject("position").toString()
            clickActive("添加书签")
            assertEquals(bookmarkPosition, store.read(id).getJSONArray("bookmarks").getJSONObject(0).toString())
            clickActive("已添加书签")
            assertEquals(0, store.read(id).getJSONArray("bookmarks").length())
            clickActive("当前读到")
            assertEquals(initialPage.getJSONObject("from").toString(), readerCapture(reader).getJSONObject("from").toString())

            openReaderContents(reader)
            val lastChapter = book.getJSONArray("chapters").getJSONObject(2)
            clickActive(lastChapter.getString("title"))
            val target = "s${lastChapter.getInt("start")}"
            waitFor("The chapter callback did not jump the real reader") {
                readerCapture(reader).getJSONArray("current").objects().any { it.optString("id") == target }
            }
            openReaderContents(reader)
            clickActive("搜本书")
            waitFor("Contents search did not open the real full-text search") {
                activeNodes("搜索本书正文").any { it.isVisibleToUser }
            }
            clickActive("关闭")
            assertTrue("This fixture must stay outside AI processing", AiTasks.active.keys.none { it.startsWith(id) })
        } finally {
            try {
                // Close the current real dialog before Activity teardown so its dismiss listeners run.
                val close = (activeNodes("关闭目录") + activeNodes("关闭"))
                    .firstOrNull { it.isVisibleToUser && it.isClickable }
                close?.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                main { host.finish() }
                waitFor("The fixture activity did not finish") { host.isDestroyed }
            } finally {
                AiTasks.stopBook(id)
                store.delete(id)
            }
        }
        assertFalse("The temporary fixture must be removed", store.read(id).has("id"))
        assertFalse("The temporary EPUB folder must be removed", store.folder(id).exists())
    }

    private fun templateBook(): JSONObject {
        val starts = listOf(0, 4, 8, 10, 20, 30, 40, 90, 110, 120, 125, 140, 160, 180, 200, 220, 240, 260, 280, 300, 320, 340, 360, 380, 400, 420)
        val chapters = JSONArray()
        chapterTitles.forEachIndexed { index, title ->
            val end = when (index) {
                6 -> 140
                chapterTitles.lastIndex -> starts[index]+20
                else -> starts[index + 1]
            }
            chapters.put(obj(
                "id" to "c$index", "title" to title,
                "depth" to if (index in 7..10) 1 else 0,
                "start" to starts[index], "end" to end
            ))
        }
        val outline = buildString {
            append("福格行为模型\n\n本书从动机、能力与提示展开，说明如何从微小的行动开始，形成持续的改变。\n\n")
            listOf("理解行为", "让行动更容易", "找到合适的提示", "庆祝微小的成功").forEach { title ->
                append(title).append('\n')
                repeat(3) {
                    append("把希望改变的行为放回具体的生活场景，观察当时的动机、行动的难度，以及促使行为发生的提示。")
                    append("从今天可以轻松做到的一小步开始，用真实的体验调整下一次行动。\n\n")
                }
            }
            append(outlineEnding)
        }
        return obj(
            "id" to "contents-fixture", "title" to "福格行为模型", "chapters" to chapters,
            "position" to obj("segment" to "s95", "offset" to 0), "bookmarks" to JSONArray(),
            "analysisPaused" to true, "bookOverview" to obj("text" to outline)
        )
    }

    private fun openPanel(book: JSONObject, events: MutableList<PanelEvent>, colors: ReadingColors? = null): AlertDialog {
        lateinit var dialog: AlertDialog
        fun record(name: String) { events.add(PanelEvent(name, dialog.isShowing)) }
        main {
            val panel = ChapterSheet(
                host, book, book.optJSONObject("position"), colors,
                onRead = { record("read:${it.getString("id")}") }, onSearch = { record("search") },
                onRetry = { record("retry") }, loadBook = { book },
                outlineView = { latest ->
                    TextView(host).apply {
                        text = BookOverview.text(latest)
                        textSize = 18f
                        setLineSpacing(6 * resources.displayMetrics.density, 1.25f)
                    }
                },
                onCurrent = { record("current") }, onBookmark = { record("bookmark:$it") },
                onProgress = { record("progress") }, onTheme = { record("theme") },
                onBrightness = { record("brightness") }, onSettings = { record("settings") }
            )
            dialog = panel.show()
            // ChapterSheet accepts zero-based pages. The reference labels start at one.
            panel.setPages(JSONArray(displayedPages.map { it - 1 }), currentPage = 94)
        }
        return dialog
    }

    private fun showCurrentChapter(dialog: AlertDialog) = main {
        nodes(dialog.window!!.decorView).filterIsInstance<ListView>().single().setSelectionFromTop(7, 0)
    }

    private fun assertSelectedTab(dialog: AlertDialog, outlineSelected: Boolean) = main {
        val root = dialog.window!!.decorView
        assertEquals(!outlineSelected, textButton(root, "目录").isSelected)
        assertEquals(outlineSelected, textButton(root, "AI 大纲").isSelected)
        val list = nodes(root).filterIsInstance<ListView>().single()
        assertEquals(if (outlineSelected || list.adapter.count == 0) View.GONE else View.VISIBLE, list.visibility)
        assertEquals(if (outlineSelected) View.VISIBLE else View.GONE, nodes(root).filterIsInstance<ScrollView>().single().visibility)
    }

    private fun assertVisibleText(dialog: AlertDialog, text: String) = main {
        assertTrue("Missing visible text: $text", nodes(dialog.window!!.decorView).filterIsInstance<TextView>().any {
            it.isShown && it.text.toString().contains(text) && it.getGlobalVisibleRect(Rect())
        })
    }

    private fun textButton(root: View, text: String): Button = nodes(root).filterIsInstance<Button>().single {
        it.isShown && it.text.toString() == text
    }

    private fun clickText(dialog: AlertDialog, text: String) = main {
        assertTrue("Button did not handle click: $text", textButton(dialog.window!!.decorView, text).performClick())
    }

    private fun clickDescription(dialog: AlertDialog, description: String) = main {
        val button = nodes(dialog.window!!.decorView).filterIsInstance<Button>().single {
            it.isShown && it.contentDescription?.toString() == description
        }
        assertTrue("Tool did not handle click: $description", button.performClick())
    }

    private fun nodes(view: View): List<View> = listOf(view) +
        if (view is ViewGroup) (0 until view.childCount).flatMap { nodes(view.getChildAt(it)) } else emptyList()

    private fun createReadingFixture(store: Store, id: String, title: String): JSONObject {
        assertFalse("Temporary fixture ID is occupied", store.folder(id).exists())
        val folder = store.folder(id).apply { assertTrue(mkdirs()) }
        val epub = File(folder, "original.epub")
        val titles = listOf("理解行为", "让行动更容易", "把改变带回生活")
        val entries = linkedMapOf(
            "META-INF/container.xml" to "<container><rootfiles><rootfile full-path='book.opf'/></rootfiles></container>",
            "book.opf" to "<package><metadata><title>$title</title></metadata><manifest>" +
                titles.indices.joinToString("") { "<item id='c$it' href='chapter$it.xhtml'/>" } +
                "</manifest><spine>" + titles.indices.joinToString("") { "<itemref idref='c$it'/>" } + "</spine></package>"
        )
        titles.forEachIndexed { index, heading ->
            entries["chapter$index.xhtml"] = "<html><head><title>$heading</title></head><body>" +
                (0 until 12).joinToString("") { paragraph ->
                    "<p id='p$paragraph'>第${index + 1}章第${paragraph + 1}段。" +
                        "从可以轻松做到的微小行动开始，观察行为发生时的动机、能力和提示。".repeat(6) + "</p>"
                } + "</body></html>"
        }
        ZipOutputStream(epub.outputStream()).use { zip ->
            entries.forEach { (path, text) ->
                zip.putNextEntry(ZipEntry(path))
                zip.write(text.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
        val book = Epub.parse(epub, File(folder, "content"))
            .put("id", id).put("contentsPanelFixture", true)
            .put("analysisPaused", true).put("analysisComplete", true)
            .put("bookOverview", obj("text" to "这份本地样书用来验证目录、阅读位置和书签操作。"))
            .put("position", obj("segment" to "s14", "offset" to 0))
        store.update(id) { record -> book.keys().forEach { record.put(it, book.get(it)) } }
        return book
    }

    private fun openReaderContents(reader: ReaderView) {
        var controlsVisible = false
        main { controlsVisible = nodes(host.window.decorView).filterIsInstance<ReaderChrome>().single().menuVisible }
        if (!controlsVisible) {
            val location = IntArray(2)
            var x = 0f
            var y = 0f
            main {
                reader.getLocationOnScreen(location)
                x = location[0] + reader.width / 2f
                y = location[1] + reader.height / 2f
            }
            val now = SystemClock.uptimeMillis()
            val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0)
            val up = MotionEvent.obtain(now, now + 60, MotionEvent.ACTION_UP, x, y, 0)
            try {
                instrumentation.sendPointerSync(down)
                instrumentation.sendPointerSync(up)
            } finally {
                down.recycle()
                up.recycle()
            }
            instrumentation.waitForIdleSync()
        }
        waitFor("The real reader tap did not reveal its controls") {
            var shown = false
            main { shown = nodes(host.window.decorView).filterIsInstance<ReaderChrome>().single().menuVisible }
            shown
        }
        main {
            val directory = nodes(host.window.decorView).filterIsInstance<Button>().last {
                it.isShown && it.contentDescription?.toString() == "目录"
            }
            assertTrue("Reader directory tool did not handle click", directory.performClick())
        }
        waitFor("Reader directory tool did not open the contents") { activeNodes("AI 大纲").any { it.isVisibleToUser } }
    }

    private fun readerCapture(reader: ReaderView): JSONObject {
        val deadline = SystemClock.uptimeMillis() + 10_000
        while (SystemClock.uptimeMillis() < deadline) {
            var result: JSONObject? = null
            val done = CountDownLatch(1)
            main { reader.capture { result = it; done.countDown() } }
            assertTrue("Reader capture timed out", done.await(10, TimeUnit.SECONDS))
            result?.let { return it }
            SystemClock.sleep(50)
        }
        throw AssertionError("Reader did not provide a settled page")
    }

    private fun activeNodes(label: String): List<AccessibilityNodeInfo> =
        instrumentation.uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText(label).orEmpty().filter {
            it.text?.toString() == label || it.contentDescription?.toString() == label
        }

    private fun clickActive(label: String) {
        waitFor("Missing active-window action: $label") { activeNodes(label).any { it.isVisibleToUser && it.isClickable } }
        val target = activeNodes(label).first { it.isVisibleToUser && it.isClickable }
        assertTrue("Active-window action did not handle click: $label", target.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        instrumentation.waitForIdleSync()
    }

    private fun main(action: () -> Unit) {
        var failure: Throwable? = null
        instrumentation.runOnMainSync {
            try { action() } catch (error: Throwable) { failure = error }
        }
        instrumentation.waitForIdleSync()
        failure?.let { throw it }
    }

    private fun waitFor(message: String, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 10_000
        while (SystemClock.uptimeMillis() < deadline) {
            instrumentation.waitForIdleSync()
            if (condition()) return
            SystemClock.sleep(50)
        }
        fail(message)
    }

    private fun capture(name: String) {
        instrumentation.waitForIdleSync()
        SystemClock.sleep(500)
        instrumentation.waitForIdleSync()
        val bitmap = instrumentation.uiAutomation.takeScreenshot()
        assertNotNull("Cannot capture the native contents window", bitmap)
        try {
            File(host.getExternalFilesDir(null), name).outputStream().use {
                assertTrue("Cannot encode the contents screenshot", bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally {
            bitmap.recycle()
        }
    }
}
