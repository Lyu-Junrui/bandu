package cn.aibandu

import android.app.AlertDialog
import android.app.Dialog
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.SystemClock
import android.test.ActivityInstrumentationTestCase2
import android.test.InstrumentationTestRunner
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.CheckBox
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import cn.aibandu.content.Epub
import cn.aibandu.data.Store
import cn.aibandu.data.obj
import cn.aibandu.reader.ReaderChrome
import cn.aibandu.reader.ReaderView
import cn.aibandu.reader.ReadingPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Reproducible native screenshots with local EPUB fixtures and no AI or TTS requests. */
@Suppress("DEPRECATION")
class VisualLayoutDeviceTest : ActivityInstrumentationTestCase2<MainActivity>(MainActivity::class.java) {
    private val fixtures = listOf(
        "visual-asking" to "学会提问",
        "visual-first-principles" to "第一性原理",
        "visual-tiny-habits" to "福格行为模型",
        "visual-structured" to "结构化表达",
        "visual-pyramid" to "金字塔原理大全集"
    )
    private val focusBook = "book:visual-first-principles"
    private lateinit var host: MainActivity
    private lateinit var output: File
    private lateinit var phase: String
    private val layouts = JSONObject()

    fun testCaptureScreens() {
        instrumentation.setInTouchMode(true)
        assertFalse("Run visual capture with playback stopped", SpeechService.state.active)
        val store = Store.get(instrumentation.targetContext)
        val originalConfig = store.config()
        val originalSpeech = SpeechService.state
        val dialogs = mutableListOf<Dialog>()
        val suppliedPhase = (instrumentation as InstrumentationTestRunner).arguments.getString("screenshotPhase")
        phase = suppliedPhase ?: "before"
        assertTrue("Invalid screenshot phase", phase.matches(Regex("[A-Za-z0-9_-]{1,40}")))
        output = File(instrumentation.targetContext.getExternalFilesDir(null), "visual-layout")
        assertTrue("Cannot create screenshot directory", output.isDirectory || output.mkdirs())

        createFixtures(store)
        store.update("config") { ReadingPreferences().writeTo(it) }
        host = activity
        try {
            main { host.shelf() }
            assertVisible(description("我"))
            assertVisible(description("听书"))
            assertVisible(button("导入"))
            capture("shelf")

            click(description("我"))
            assertVisible(description("设置"))
            capture("profile")

            click(description("设置"))
            capture("settings")
            var settingsScrolled = false
            listOf("AI 配置", "语音朗读 · TTS", "阅读外观", "数据备份").forEach {
                val entry = description(it)
                settingsScrolled = reveal(entry) || settingsScrolled
                assertVisible(entry)
            }
            if (settingsScrolled) capture("settings-bottom")

            main { host.shelf() }
            val cover = nodes(host.window.decorView).first {
                it.isClickable && it.contentDescription?.toString()?.startsWith("第一性原理，") == true
            }
            reveal(cover)
            main { assertTrue("Book cover must handle a long press", cover.performLongClick()) }
            waitFor("Book options did not open") {
                instrumentation.uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText("书籍管理")?.isNotEmpty() == true
            }
            capture("book-options", null)
            closeActiveSheet()
            click(cover)
            waitFor("Reader did not finish EPUB layout") {
                nodes(host.window.decorView).filterIsInstance<ReaderView>().singleOrNull()?.ready == true
            }
            capture("reader")

            main { nodes(host.window.decorView).filterIsInstance<ReaderChrome>().single().showControls(true) }
            listOf("目录", "笔记", "阅读进度", "屏幕亮度", "阅读设置", "问伴读", "朗读正文").forEach {
                assertVisible(description(it))
            }
            capture("reader-controls")
            val reader = nodes(host.window.decorView).filterIsInstance<ReaderView>().single()
            val beforeTheme = readerSnapshot(reader)
            val controlDescriptions = listOf("目录", "笔记", "阅读进度", "屏幕亮度", "阅读设置", "问伴读", "朗读正文")
            val controlBounds = controlDescriptions.associateWith { bounds(description(it)) }
            val dayPreferences = ReadingPreferences.from(store.config())
            val applyPreferences = MainActivity::class.java.getDeclaredMethod("applyReadingPreferences", ReadingPreferences::class.java)
                .apply { isAccessible = true }
            main { applyPreferences.invoke(host, dayPreferences.copy(theme = "night")) }
            capture("reader-night-controls")
            assertSameReaderPage(beforeTheme, readerSnapshot(reader))
            controlDescriptions.forEach { assertEquals("Theme moved $it", controlBounds[it], bounds(description(it))) }
            main { applyPreferences.invoke(host, dayPreferences) }
            assertSameReaderPage(beforeTheme, readerSnapshot(reader))
            controlDescriptions.forEach { assertEquals("Restoring day theme moved $it", controlBounds[it], bounds(description(it))) }
            click(description("阅读进度"))
            assertVisible(description("上一页"))
            assertVisible(description("下一页"))
            assertVisible(description("问伴读"))
            assertVisible(description("朗读正文"))
            assertTrue("The progress panel needs reading duration", nodes(host.window.decorView).filterIsInstance<TextView>()
                .any { it.isShown && it.text.toString() == "阅读时长" })
            val returnToEntry = nodes(host.window.decorView).filterIsInstance<TextView>()
                .single { it.text.toString() == "上次读到这里" }
            assertVisible(returnToEntry)
            assertTrue("The entry position must be an action", returnToEntry.isClickable)
            assertFalse("The progress panel must omit reading details and automatic paging", nodes(host.window.decorView)
                .filterIsInstance<TextView>().any { it.text.toString().contains("阅读明细") || it.text.toString().contains("自动翻页") })
            assertSameReaderPage(beforeTheme, readerSnapshot(reader))
            capture("reader-progress")
            click(description("阅读进度"))

            var readingDialog: AlertDialog? = null
            main {
                val open = MainActivity::class.java.getDeclaredMethod("readingSettings").apply { isAccessible = true }
                readingDialog = open.invoke(host) as AlertDialog
                dialogs.add(readingDialog!!)
            }
            val readingRoot = readingDialog!!.window!!.decorView
            assertVisible(description("关闭阅读设置", readingRoot))
            assertVisible(readingDialog!!.getButton(AlertDialog.BUTTON_POSITIVE))
            capture("reading-settings", readingRoot)
            var readingSettingsScrolled = false
            nodes(readingRoot).filter {
                it is SeekBar || it is CheckBox || it is Switch ||
                    (it is Button && it.text.toString() in listOf("书页宋体", "系统黑体", "紧凑", "适中", "宽松", "窄", "宽", "原色", "暖纸", "浅绿", "夜间"))
            }.forEach { control ->
                readingSettingsScrolled = reveal(control) || readingSettingsScrolled
                assertVisible(control)
            }
            assertVisible(readingDialog!!.getButton(AlertDialog.BUTTON_POSITIVE))
            if (readingSettingsScrolled) capture("reading-settings-bottom", readingRoot)
            main { readingDialog!!.dismiss(); host.shelf() }

            // A paused presentation state exercises the populated layout without starting an engine.
            val text = store.read(focusBook).getJSONArray("segments").getJSONObject(2).getString("text")
            main {
                setSpeechState(SpeechState(
                    source = "visual-layout-fixture",
                    title = "第一性原理",
                    bookId = focusBook,
                    text = text,
                    segment = "s2",
                    index = 2,
                    total = 24,
                    status = "paused"
                ))
                host.shelf()
            }
            assertVisible(description("断点续听"))
            capture("shelf-listening")
        } finally {
            main {
                dialogs.forEach { if (it.isShowing) it.dismiss() }
                setSpeechState(originalSpeech)
                host.shelf()
            }
            store.update("config") { config ->
                (ReadingPreferences().toJson().keys().asSequence().toList() + "readerDayTheme").forEach { key ->
                    if (originalConfig.has(key)) config.put(key, originalConfig.get(key)) else config.remove(key)
                }
            }
        }
    }

    /** Optional explicit cleanup after inspection, restricted to this test's own marked fixtures. */
    fun testRemoveVisualFixtures() {
        val store = Store.get(instrumentation.targetContext)
        fixtures.forEach { (name, _) ->
            val id = "book:$name"
            if (store.read(id).optBoolean("visualLayoutFixture")) store.delete(id)
        }
    }

    private fun createFixtures(store: Store) {
        val paragraphs = listOf(
            "阅读一本书，是把注意力交还给自己的过程。放慢一点，顺着文字进入作者的问题，也给自己的思考留出空间。",
            "面对一个熟悉的问题，我们常常会沿用已经知道的答案。试着追问它的前提，分清事实与推测，再从可靠的条件出发寻找办法。",
            "有时，一个新的问法会让原先没有被注意到的限制显露出来。认真观察，记录细节，再通过行动验证自己的判断。",
            "理解不只发生在读完之后。停下来写一句自己的话，回看一段让你犹豫的文字，或者把一个观点放进日常生活，都是阅读的一部分。"
        )
        val now = System.currentTimeMillis()
        fixtures.forEachIndexed { index, (name, title) ->
            val id = "book:$name"
            val existing = store.read(id)
            assertTrue("Fixture ID is already occupied", !existing.has("id") || existing.optBoolean("visualLayoutFixture"))
            val folder = store.folder(id).apply { mkdirs() }
            val epub = File(folder, "original.epub")
            val chapters = listOf("引言 为什么需要重新提问", "从可靠的事实出发", "把理解带回生活")
            val entries = linkedMapOf(
                "META-INF/container.xml" to "<container><rootfiles><rootfile full-path='book.opf'/></rootfiles></container>",
                "book.opf" to """
                    <package><metadata><title>$title</title><creator>伴读排版样书</creator></metadata>
                    <manifest>${chapters.indices.joinToString("") { "<item id='c$it' href='chapter$it.xhtml'/>" }}</manifest>
                    <spine>${chapters.indices.joinToString("") { "<itemref idref='c$it'/>" }}</spine></package>
                """.trimIndent()
            )
            chapters.forEachIndexed { chapter, heading ->
                entries["chapter$chapter.xhtml"] = "<html><head><title>$heading</title></head><body>" +
                    (0 until 8).joinToString("") { paragraph -> "<p id='p$paragraph'>${paragraphs[(paragraph + chapter) % paragraphs.size]}</p>" } +
                    "</body></html>"
            }
            ZipOutputStream(epub.outputStream()).use { zip ->
                entries.forEach { (path, text) ->
                    zip.putNextEntry(ZipEntry(path))
                    zip.write(text.toByteArray(Charsets.UTF_8))
                    zip.closeEntry()
                }
            }
            epub.setLastModified(now - index * 1000L)
            val book = Epub.parse(epub, File(folder, "content"))
                .put("id", id)
                .put("visualLayoutFixture", true)
                .put("analysisPaused", true)
                .put("analysisComplete", true)
                .put("status", "本书总览已完成")
                .put("bookOverview", obj("text" to "这份本地排版样书用于检查阅读界面的布局与间距。\n\n全书围绕提问、观察和验证展开，先分清事实与推测，再将理解放回日常生活。", "at" to 1))
            if (index == 1) book.put("position", obj("segment" to "s2", "offset" to 0))
            store.update(id) { record -> book.keys().forEach { record.put(it, book.get(it)) } }
        }
    }

    private fun nodes(view: View): List<View> = listOf(view) +
        if (view is ViewGroup) (0 until view.childCount).flatMap { nodes(view.getChildAt(it)) } else emptyList()

    private fun description(value: String, root: View = host.window.decorView): View =
        nodes(root).first { it.contentDescription?.toString() == value && it.isShown }

    private fun button(value: String, root: View = host.window.decorView): Button =
        nodes(root).filterIsInstance<Button>().first { it.text.toString() == value && it.isShown }

    private fun click(view: View) = main { assertTrue("Control did not handle click", view.performClick()) }

    private fun bounds(view: View): Rect {
        val result = Rect()
        main { result.set(visibleBounds(view)) }
        return result
    }

    private fun visibleBounds(view: View): Rect {
        val result = Rect()
        val window = Rect()
        val origin = IntArray(2)
        view.getGlobalVisibleRect(result)
        view.rootView.getLocationOnScreen(origin)
        result.offset(origin[0], origin[1])
        view.getWindowVisibleDisplayFrame(window)
        if (!result.intersect(window)) result.setEmpty()
        return result
    }

    private fun reveal(view: View): Boolean {
        val before = bounds(view)
        val clipped = before.width() < view.width - 2 || before.height() < view.height - 2
        var moved = false
        main { moved = view.requestRectangleOnScreen(Rect(0, 0, view.width, view.height), true) }
        SystemClock.sleep(200)
        instrumentation.waitForIdleSync()
        return clipped || moved
    }

    private fun closeActiveSheet() {
        val root = instrumentation.uiAutomation.rootInActiveWindow
        val close = root.findAccessibilityNodeInfosByText("关闭").firstOrNull {
            it.contentDescription?.toString() == "关闭" && it.isClickable
        }
        assertNotNull("Sheet must expose its close control", close)
        assertTrue("Sheet did not close", close!!.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        instrumentation.waitForIdleSync()
    }

    private fun readerSnapshot(reader: ReaderView): JSONObject {
        val done = CountDownLatch(1)
        var result: JSONObject? = null
        main { reader.capture { snapshot -> result = snapshot; done.countDown() } }
        assertTrue("Reader capture timed out", done.await(10, TimeUnit.SECONDS))
        assertNotNull("Reader did not provide its page", result)
        return result!!
    }

    private fun assertSameReaderPage(before: JSONObject, after: JSONObject) {
        assertEquals("Theme changed pagination", before.getInt("pages"), after.getInt("pages"))
        assertEquals("Theme changed reading position", before.getJSONObject("from").toString(), after.getJSONObject("from").toString())
    }

    private fun assertVisible(view: View) {
        main {
            val visible = visibleBounds(view)
            assertFalse("Control is off screen ${view.contentDescription}", visible.isEmpty)
            assertTrue("Control is clipped ${view.contentDescription}", visible.width() >= view.width - 2 && visible.height() >= view.height - 2)
        }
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
        for (attempt in 0 until 150) {
            instrumentation.waitForIdleSync()
            if (condition()) return
            SystemClock.sleep(100)
        }
        fail(message)
    }

    @Suppress("UNCHECKED_CAST")
    private fun setSpeechState(value: SpeechState) {
        SpeechService::class.java.getDeclaredField("state").apply { isAccessible = true }.set(null, value)
        val observers = SpeechService::class.java.getDeclaredField("observers").apply { isAccessible = true }.get(null) as Set<(SpeechState) -> Unit>
        observers.toList().forEach { it(value) }
    }

    private fun capture(name: String, root: View? = host.window.decorView) {
        instrumentation.waitForIdleSync()
        SystemClock.sleep(500)
        instrumentation.waitForIdleSync()
        val bitmap = instrumentation.uiAutomation.takeScreenshot()
        assertNotNull("Cannot capture native window", bitmap)
        File(output, "$phase-$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()

        val views = JSONArray()
        if (root == null) {
            fun visit(node: AccessibilityNodeInfo) {
                val rectangle = Rect()
                node.getBoundsInScreen(rectangle)
                if (node.isVisibleToUser) views.put(obj(
                    "type" to node.className?.toString().orEmpty(),
                    "label" to (node.contentDescription?.toString() ?: node.text?.toString().orEmpty()).take(120),
                    "bounds" to JSONArray(listOf(rectangle.left, rectangle.top, rectangle.right, rectangle.bottom))
                ))
                for (index in 0 until node.childCount) node.getChild(index)?.let { visit(it) }
            }
            instrumentation.uiAutomation.rootInActiveWindow?.let { visit(it) }
        } else main {
            nodes(root).filter { it.isShown && (it.isClickable || it is TextView) }.forEach { view ->
                val bounds = visibleBounds(view)
                if (!bounds.isEmpty) {
                    views.put(obj(
                        "type" to view.javaClass.simpleName,
                        "label" to (view.contentDescription?.toString() ?: (view as? TextView)?.text?.toString().orEmpty()).take(120),
                        "bounds" to JSONArray(listOf(bounds.left, bounds.top, bounds.right, bounds.bottom)),
                        "size" to JSONArray(listOf(view.width, view.height)),
                        "padding" to JSONArray(listOf(view.paddingLeft, view.paddingTop, view.paddingRight, view.paddingBottom))
                    ))
                }
            }
        }
        layouts.put(name, obj("density" to host.resources.displayMetrics.density, "fontScale" to host.resources.configuration.fontScale, "views" to views))
        File(output, "$phase-layout.json").writeText(layouts.toString(2))
    }
}
