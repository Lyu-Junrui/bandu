package cn.aibandu.data

import android.test.ActivityInstrumentationTestCase2
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import cn.aibandu.MainActivity
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/** Real-filesystem round trip through Store's lock, SQLite transaction and directory swap. */
@Suppress("DEPRECATION")
class DataBackupDeviceTest : ActivityInstrumentationTestCase2<MainActivity>(MainActivity::class.java) {
    private val bookId = "book:backup-device-test"
    private val keepId = "book:backup-keep-device-test"
    private lateinit var s: Store
    private var savedConfig = ""
    private fun main(block: () -> Unit) { activity.runOnUiThread(block); instrumentation.waitForIdleSync() }
    private fun texts(v: View): List<TextView> = if (v is TextView) listOf(v) else if (v is ViewGroup) (0 until v.childCount).flatMap { texts(v.getChildAt(it)) } else emptyList()
    private fun views(v: View): List<View> = listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { views(v.getChildAt(it)) } else emptyList()
    private fun button(name: String): Button = texts(activity.window.decorView).filterIsInstance<Button>().first { it.text.toString() == name }
    private fun makeBook(id: String, title: String) {
        val f = s.folder(id); f.mkdirs()
        File(f, "state.json").writeText(obj("id" to id, "title" to title, "position" to obj("segment" to "s0", "offset" to 5),
            "notes" to JSONArray().put(obj("text" to "我的笔记")), "conversations" to JSONArray()).toString())
        File(f, "parsed.json").writeText(obj("segments" to JSONArray().put(obj("id" to "s0", "text" to "正文"))).toString())
        File(f, "original.epub").writeBytes("PK-fixture".toByteArray())
        File(f, "content").mkdirs(); File(f, "content/ch1.html").writeText("<p>第一章</p>")
        File(f, "ready").createNewFile()
    }
    private fun exportBytes(): ByteArray {
        val out = ByteArrayOutputStream()
        s.exportBackup(out, "0.16.0", System.currentTimeMillis())
        return out.toByteArray()
    }
    private fun sha(file: File): String = MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it.toInt() and 0xff) }
    private fun unchangedBooks(): Map<String, String> = File(s.context.filesDir, "books").listFiles().orEmpty()
        .filter { it.isDirectory && File(it, "state.json").exists() }.associate { it.name to sha(File(it, "state.json")) }

    override fun setUp() {
        super.setUp(); s = Store.get(instrumentation.targetContext)
        savedConfig = s.config().toString()
        s.delete(bookId); s.delete(keepId); makeBook(bookId, "备份测试书")
        s.update("config") { it.put("baseUrl", "https://fixture.invalid").put("model", "fixture")
            .put("encryptedKey", "device-key").put("tts", obj("engine" to "aliyun", "encryptedKey" to "device-tts-key")) }
    }
    override fun tearDown() {
        try {
            s.delete(bookId); s.delete(keepId)
            s.update("config") { c -> c.keys().asSequence().toList().forEach { c.remove(it) }; val old = JSONObject(savedConfig); old.keys().forEach { c.put(it, old.get(it)) } }
            File(s.context.filesDir, "books-before-restore").deleteRecursively()
        } finally { super.tearDown() }
    }

    fun testRoundTripKeepsBookFilesAndExistingBooks() {
        val zip = exportBytes()
        val before = unchangedBooks()
        s.delete(bookId)
        s.update("config") { it.put("baseUrl", "https://changed.invalid").put("model", "changed") }
        s.restoreBackup(ByteArrayInputStream(zip))
        assertTrue(File(s.folder(bookId), "state.json").exists())
        assertEquals("备份测试书", JSONObject(File(s.folder(bookId), "state.json").readText()).getString("title"))
        assertEquals("我的笔记", JSONObject(File(s.folder(bookId), "state.json").readText()).getJSONArray("notes").getJSONObject(0).getString("text"))
        assertTrue("PK-fixture".toByteArray().contentEquals(File(s.folder(bookId), "original.epub").readBytes()))
        assertEquals("<p>第一章</p>", File(s.folder(bookId), "content/ch1.html").readText())
        assertEquals("https://fixture.invalid", s.config().getString("baseUrl"))
        assertEquals("device-key", s.config().getString("encryptedKey"))
        assertEquals("device-tts-key", s.config().getJSONObject("tts").getString("encryptedKey"))
        before.filterKeys { it != "backup-device-test" }.forEach { (name, digest) ->
            assertEquals("恢复不应改动其它书 $name", digest, sha(File(File(s.context.filesDir, "books"), "$name/state.json")))
        }
    }

    fun testRestoreKeepsLocalOnlyBooks() {
        val zip = exportBytes()
        makeBook(keepId, "本机独有书")
        s.restoreBackup(ByteArrayInputStream(zip))
        assertTrue(File(s.folder(keepId), "state.json").exists())
        assertEquals("本机独有书", JSONObject(File(s.folder(keepId), "state.json").readText()).getString("title"))
        assertTrue(File(s.folder(bookId), "state.json").exists())
    }

    fun testArchiveCarriesNoKeyMaterial() {
        val zip = exportBytes()
        var records = ByteArray(0)
        ZipInputStream(ByteArrayInputStream(zip).buffered()).use { z ->
            while (true) { val e = z.nextEntry ?: break; if (e.name == "records.json") records = z.readBytes(); z.closeEntry() }
        }
        val body = JSONObject(String(records, Charsets.UTF_8)).getJSONArray("records")
        val config = (0 until body.length()).map { body.getJSONObject(it) }.first { it.getString("id") == "config" }.getJSONObject("data")
        assertFalse(config.has("encryptedKey"))
        assertFalse(config.getJSONObject("tts").has("encryptedKey"))
        assertEquals("https://fixture.invalid", config.getString("baseUrl"))
    }

    fun testCorruptArchiveIsRejectedWithoutTouchingBooks() {
        val zip = exportBytes()
        val before = unchangedBooks()
        val broken = zip.copyOfRange(0, (zip.size * 0.6).toInt())
        try { s.restoreBackup(ByteArrayInputStream(broken)); fail("损坏的备份应当被拒绝") } catch (e: Exception) { /* expected */ }
        assertEquals("备份测试书", JSONObject(File(s.folder(bookId), "state.json").readText()).getString("title"))
        before.forEach { (name, digest) ->
            assertEquals("拒绝后不应改动 $name", digest, sha(File(File(s.context.filesDir, "books"), "$name/state.json")))
        }
        assertFalse(File(s.context.filesDir, "books-before-restore").exists())
    }

    fun testSettingsPageOffersExportAndRestore() {
        val menu = MainActivity::class.java.getDeclaredMethod("settings").apply { isAccessible = true }
        main { menu.invoke(activity) }
        val entry = views(activity.window.decorView).first { it.isClickable && it.contentDescription?.toString()?.startsWith("数据备份") == true }
        main { entry.performClick() }
        assertNotNull(button("导出数据"))
        assertNotNull(button("从备份恢复"))
        assertTrue(texts(activity.window.decorView).any { it.text.toString() == "导出与恢复" })
        assertTrue("Backup page must not carry descriptive copy", texts(activity.window.decorView).none {
            val t = it.text.toString()
            t.contains("不含 API Key 与 TTS Key") || t.contains("恢复是合并") || t.contains("含全部书籍原文") || t.contains("把整间书架")
        })
    }
}
