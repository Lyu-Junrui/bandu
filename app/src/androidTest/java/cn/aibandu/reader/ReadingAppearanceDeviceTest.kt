package cn.aibandu.reader

import android.os.Bundle
import android.os.SystemClock
import android.test.ActivityInstrumentationTestCase2
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.SeekBar
import cn.aibandu.MainActivity
import cn.aibandu.content.Epub
import cn.aibandu.data.Store
import org.json.JSONObject
import org.json.JSONTokener
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@Suppress("DEPRECATION")
class ReadingAppearanceDeviceTest : ActivityInstrumentationTestCase2<MainActivity>(MainActivity::class.java) {
    private val id = "book:appearance-reference-test"
    private fun views(view: View): List<View> = listOf(view) + if (view is ViewGroup) (0 until view.childCount).flatMap { views(view.getChildAt(it)) } else emptyList()
    private fun control(name: String) = views(activity.window.decorView).first { it.contentDescription?.toString() == name }
    private fun click(name: String) { activity.runOnUiThread { control(name).performClick() }; instrumentation.waitForIdleSync() }
    private fun js(reader: ReaderView, expression: String): String {
        val latch = CountDownLatch(1)
        var result = ""
        activity.runOnUiThread { reader.evaluateJavascript(expression) { result = it; latch.countDown() } }
        assertTrue(latch.await(10, TimeUnit.SECONDS))
        return result
    }
    private fun waitLayout(reader: ReaderView) {
        SystemClock.sleep(500)
        for (attempt in 0..150) { if (reader.ready) return; SystemClock.sleep(100) }
        assertTrue("Reader layout must finish", reader.ready)
    }
    private fun fixture(action: (Store, ReaderView) -> Unit) {
        val store = Store.get(instrumentation.targetContext)
        val old = store.config()
        val folder = store.folder(id).apply { mkdirs() }
        val epub = File(folder, "appearance.epub")
        val text = "那样投入了大量时间来锻炼待人接物的技能。在这段婚姻中，她扮演了前夫的情绪社交缓冲区的角色。所以离婚之后，他就得靠自己去解决这些问题。埃米知道那对他来说很困难，所以对他产生了同情心。"
        val text2 = "人类天生就能察觉别人对我们的感觉，即便他们没有明确表示出来。埃米认为前夫感受到了她的态度转变和随之而来的同情，所以也开始转变自己的态度。"
        val entries = mapOf(
            "META-INF/container.xml" to "<container><rootfiles><rootfile full-path='b.opf'/></rootfiles></container>",
            "b.opf" to "<package><metadata><title>“珍珠习惯”，管理压力与焦虑</title></metadata><manifest><item id='c' href='c.xhtml'/></manifest><spine><itemref idref='c'/></spine></package>",
            "c.xhtml" to "<html><body>" + (0..20).joinToString("") { "<p>$text</p><p>$text2</p>" } + "</body></html>"
        )
        ZipOutputStream(epub.outputStream()).use { zip -> entries.forEach { (name, content) -> zip.putNextEntry(ZipEntry(name)); zip.write(content.toByteArray()); zip.closeEntry() } }
        val book = Epub.parse(epub, File(folder, "content")).put("id", id).put("analysisPaused", true)
        store.update(id) { target -> book.keys().forEach { target.put(it, book.get(it)) } }
        store.update("config") { ReadingPreferences(fontSize = 19).writeTo(it) }
        try {
            activity.runOnUiThread { activity.read(id) }
            instrumentation.waitForIdleSync()
            val reader = views(activity.window.decorView).filterIsInstance<ReaderView>().first()
            waitLayout(reader)
            js(reader, "Reader.controls()")
            instrumentation.waitForIdleSync()
            action(store, reader)
        } finally {
            activity.runOnUiThread { activity.shelf() }
            instrumentation.waitForIdleSync()
            store.delete(id)
            store.update("config") { target -> target.keys().asSequence().toList().forEach { target.remove(it) }; old.keys().forEach { target.put(it, old.get(it)) } }
        }
    }
    private fun screenshot(name: String) {
        SystemClock.sleep(500)
        val bitmap = instrumentation.uiAutomation.takeScreenshot()
        File(instrumentation.targetContext.filesDir, "$name.png").outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }
    private fun seek(name: String, progress: Int) {
        val arguments = Bundle().apply { putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, progress.toFloat()) }
        activity.runOnUiThread { assertTrue((control(name) as SeekBar).performAccessibilityAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id, arguments)) }
        instrumentation.waitForIdleSync()
    }
    fun testPanelsOverlaySwitchAndPersistWithoutMovingText() = fixture { store, reader ->
        val before = js(reader, "JSON.stringify(capture())")
        click("阅读设置")
        assertTrue(control("字体面板").isShown)
        assertTrue(control("字体样式").isShown)
        assertFalse(control("设置").isShown)
        assertTrue(control("当前章节").isShown)
        screenshot("appearance-font")
        click("屏幕亮度")
        assertFalse(control("字体样式").isShown)
        assertTrue(control("亮度面板").isShown)
        assertEquals(before, js(reader, "JSON.stringify(capture())"))
        screenshot("appearance-brightness")
        seek("阅读亮度", 65)
        assertEquals(.7f, ReadingPreferences.from(store.config()).brightness)
        assertEquals(.7f, activity.window.attributes.screenBrightness)
        click("颜色主题浅绿")
        assertEquals("green", ReadingPreferences.from(store.config()).theme)
        click("阅读背景海滩")
        assertEquals("beach", ReadingPreferences.from(store.config()).background)
        assertTrue(js(reader, "document.body.style.backgroundImage").contains("linear-gradient"))
        click("颜色主题夜间")
        assertEquals("rgb(34, 40, 49)", JSONTokener(js(reader, "getComputedStyle(document.body).backgroundColor")).nextValue())
        screenshot("appearance-night")
        click("颜色主题白色")
        click("阅读背景无")
        click("阅读设置")
        seek("阅读字号，14到34", 10)
        waitLayout(reader)
        assertEquals(24, ReadingPreferences.from(store.config()).fontSize)
        assertEquals(24.0 * activity.resources.configuration.fontScale, js(reader, "parseFloat(getComputedStyle(book).fontSize)").toDouble(), .05)
        seek("页边距，12到36", 18)
        waitLayout(reader)
        assertEquals(30, ReadingPreferences.from(store.config()).margin)
        seek("阅读行距", 6)
        waitLayout(reader)
        assertEquals(2.0, ReadingPreferences.from(store.config()).lineHeight)
        activity.runOnUiThread { activity.onBackPressed() }
        instrumentation.waitForIdleSync()
        assertFalse(control("字体面板").isShown)
        assertSame(reader, views(activity.window.decorView).filterIsInstance<ReaderView>().first())
    }

    fun testNewPreferencesAreAppliedOnReaderRecreation() = fixture { store, reader ->
        val preferences = ReadingPreferences.from(store.config()).copy(
            background = "blue", firstLineIndent = true, pageTurn = "instant", brightness = .3f
        )
        store.update("config") { preferences.writeTo(it) }
        activity.runOnUiThread { reader.applyPreferences(preferences) }
        waitLayout(reader)
        assertEquals("2em", JSONTokener(js(reader, "book.querySelector('p').style.textIndent")).nextValue())
        assertEquals("true", js(reader, "move(1);offset()===width()"))
        activity.runOnUiThread { activity.shelf(); activity.read(id) }
        instrumentation.waitForIdleSync()
        val recreated = views(activity.window.decorView).filterIsInstance<ReaderView>().first()
        waitLayout(recreated)
        assertEquals(.3f, activity.window.attributes.screenBrightness)
        assertTrue(js(recreated, "document.body.style.backgroundImage").contains("radial-gradient"))
        assertEquals("2em", JSONTokener(js(recreated, "book.querySelector('p').style.textIndent")).nextValue())
    }

    fun testFontOptionsApplyFromTheirVisibleSheets() = fixture { store, reader ->
        click("阅读设置")
        fun select(title: String, option: String) {
            click(title)
            var row: AccessibilityNodeInfo? = null
            for (attempt in 0..50) {
                row = instrumentation.uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText(option)?.firstOrNull { it.isClickable }
                if (row != null) break
                SystemClock.sleep(100)
            }
            assertNotNull("Option sheet must show $option", row)
            assertTrue(row!!.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            instrumentation.waitForIdleSync()
            waitLayout(reader)
            assertTrue(control("字体面板").isShown)
        }
        select("字体样式", "书页宋体")
        assertEquals("serif", ReadingPreferences.from(store.config()).fontFamily)
        select("首行缩进", "缩进两字")
        assertTrue(ReadingPreferences.from(store.config()).firstLineIndent)
        select("翻页方式", "无动画翻页")
        assertEquals("instant", ReadingPreferences.from(store.config()).pageTurn)
        assertEquals("true", js(reader, "move(1);offset()===width()"))
    }
}
