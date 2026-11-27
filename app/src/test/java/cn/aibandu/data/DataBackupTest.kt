package cn.aibandu.data

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * The backup is a single ZIP with a versioned manifest and a digest for every file.
 * These tests run on the JVM: the format layer must not depend on Android classes.
 */
class DataBackupTest {
    private fun temp(): File = Files.createTempDirectory("bandu-backup").toFile()
    private fun write(file: File, text: String) = write(file, text.toByteArray(Charsets.UTF_8))
    private fun write(file: File, bytes: ByteArray) { file.parentFile?.mkdirs(); file.writeBytes(bytes) }
    private fun obj(vararg fields: Pair<String, Any?>): JSONObject = JSONObject().also { o -> fields.forEach { (k, v) -> o.put(k, v) } }
    private fun sha(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    private fun read(input: InputStream, limit: Int = 4 * 1024 * 1024): ByteArray {
        val out = ByteArrayOutputStream(); val buffer = ByteArray(8192); var total = 0
        while (true) { val n = input.read(buffer); if (n < 0) break; total += n; require(total <= limit) { "条目过大" }; out.write(buffer, 0, n) }
        return out.toByteArray()
    }
    private fun zipOf(bytes: ByteArray): Map<String, ByteArray> {
        val result = linkedMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes).buffered()).use { z ->
            while (true) { val e = z.nextEntry ?: break; result[e.name] = read(z); z.closeEntry() }
        }
        return result
    }
    private fun repack(bytes: ByteArray, change: (String, ByteArray) -> Pair<String, ByteArray>?): ByteArray {
        val out = ByteArrayOutputStream()
        ZipInputStream(ByteArrayInputStream(bytes).buffered()).use { zin ->
            ZipOutputStream(out.buffered()).use { zout ->
                while (true) {
                    val e = zin.nextEntry ?: break
                    val body = read(zin)
                    change(e.name, body)?.let { (name, data) ->
                        zout.putNextEntry(ZipEntry(name)); zout.write(data); zout.closeEntry()
                    }
                    zin.closeEntry()
                }
            }
        }
        return out.toByteArray()
    }

    private fun state(title: String) = obj("id" to "book:b1", "title" to title, "position" to obj("segment" to "s0", "offset" to 7),
        "conversations" to JSONArray().put(obj("id" to "c1", "messages" to JSONArray().put(obj("role" to "assistant", "text" to "回答")))),
        "notes" to JSONArray().put(obj("text" to "我的笔记")))
    private fun config() = obj("baseUrl" to "https://api.example.com", "model" to "test", "encryptedKey" to "cipher-text",
        "budget" to "64000", "tts" to obj("engine" to "aliyun", "encryptedKey" to "tts-cipher"),
        "nested" to JSONArray().put(obj("apiKey" to "leak", "safe" to "kept")))
    private fun books(root: File): File {
        val books = File(root, "books")
        write(File(books, "b1/state.json"), state("第一本书").toString())
        write(File(books, "b1/parsed.json"), obj("segments" to JSONArray().put(obj("id" to "s0", "text" to "正文"))).toString())
        write(File(books, "b1/original.epub"), "PK\u0003\u0004\u0001\u0002\u0003".toByteArray(Charsets.ISO_8859_1))
        write(File(books, "b1/content/ch1.html"), "<p>第一章</p>")
        write(File(books, "b1/content/images/cover.jpg"), byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte(), 0x00.toByte()))
        write(File(books, "b1/ready"), "")
        write(File(books, "b1/state.json.bak"), state("第一本书").toString())
        write(File(books, "b2/state.json"), state("第二本书").toString())
        write(File(books, "b2/ready"), "")
        return books
    }
    private fun export(root: File): Pair<ByteArray, DataBackup.Manifest> {
        val out = ByteArrayOutputStream()
        val manifest = DataBackup.export(books(root), listOf(DataBackup.BackupRecord("config", config())), out, "0.16.0", 1_700_000_000_000L)
        return out.toByteArray() to manifest
    }

    @Test fun roundTripKeepsEveryBookFileAndRecord() {
        val root = temp(); val (zip, _) = export(root)
        val target = File(root, "restored"); assertTrue(target.mkdirs())
        val restored = DataBackup.restore(ByteArrayInputStream(zip), target)
        val original = File(root, "books/b1/content/ch1.html").readBytes()
        assertArrayEquals(original, File(restored.booksDir, "b1/content/ch1.html").readBytes())
        assertArrayEquals(File(root, "books/b1/original.epub").readBytes(), File(restored.booksDir, "b1/original.epub").readBytes())
        assertTrue(File(restored.booksDir, "b1/state.json.bak").exists())
        assertTrue(File(restored.booksDir, "b2/ready").exists())
        assertEquals("第一本书", JSONObject(File(restored.booksDir, "b1/state.json").readText()).getString("title"))
        assertEquals(1, restored.records.size)
        assertEquals("https://api.example.com", restored.records[0].data.getString("baseUrl"))
        assertEquals(2, restored.manifest.books.size)
    }

    @Test fun exportKeepsManifestEntriesBooksAndReadme() {
        val root = temp(); val (zip, manifest) = export(root)
        val files = zipOf(zip)
        assertEquals(1, manifest.format); assertEquals("cn.aibandu", manifest.app); assertEquals("0.16.0", manifest.appVersion)
        assertEquals(1_700_000_000_000L, manifest.createdAt)
        assertEquals(listOf("book:b1", "book:b2"), manifest.books.map { it.id })
        assertEquals("第一本书", manifest.books[0].title)
        assertEquals(listOf("config"), manifest.recordIds)
        assertTrue(files.containsKey("README.txt")); assertTrue(files.containsKey("manifest.json")); assertTrue(files.containsKey("records.json"))
        val paths = manifest.entries.map { it.path }.toSet()
        assertEquals(files.keys - "manifest.json", paths)
        val entry = manifest.entries.first { it.path == "books/b1/content/ch1.html" }
        assertEquals("<p>第一章</p>".toByteArray().size.toLong(), entry.size)
        assertEquals(sha("<p>第一章</p>".toByteArray()), entry.sha256)
        assertEquals(manifest.entries.sumOf { it.size }, manifest.totalBytes)
    }

    @Test fun exportStripsSecretsWithoutMutatingCaller() {
        val root = temp(); val cfg = config(); val (zip, _) = export(root)
        val records = JSONObject(zipOf(zip)["records.json"]!!.toString(Charsets.UTF_8)).getJSONArray("records")
        val saved = records.getJSONObject(0).getJSONObject("data")
        assertFalse(saved.has("encryptedKey"))
        assertFalse(saved.getJSONObject("tts").has("encryptedKey"))
        assertEquals("aliyun", saved.getJSONObject("tts").getString("engine"))
        assertFalse(saved.getJSONArray("nested").getJSONObject(0).has("apiKey"))
        assertEquals("kept", saved.getJSONArray("nested").getJSONObject(0).getString("safe"))
        assertEquals("cipher-text", cfg.getString("encryptedKey"))
        assertEquals("tts-cipher", cfg.getJSONObject("tts").getString("encryptedKey"))
    }

    @Test fun stripSecretsHandlesNullsArraysAndNestedLevels() {
        val input = obj("a" to JSONObject.NULL, "list" to JSONArray().put(obj("token" to "x", "v" to 1)), "password" to "p", "ok" to "yes")
        val clean = DataBackup.stripSecrets(input)
        assertEquals("yes", clean.getString("ok"))
        assertEquals(JSONObject.NULL, clean.get("a"))
        assertEquals(1, clean.getJSONArray("list").getJSONObject(0).getInt("v"))
        assertFalse(clean.getJSONArray("list").getJSONObject(0).has("token"))
        assertFalse(clean.has("password"))
        assertTrue(input.has("password"))
    }

    @Test fun mergeConfigPrefersBackupButKeepsOnlyLocalKeys() {
        val backup = obj("baseUrl" to "https://new.example.com", "prompt" to "新提示词", "encryptedKey" to "forged",
            "tts" to obj("engine" to "system", "encryptedKey" to "forged-tts"), "budget" to "1000")
        val local = obj("baseUrl" to "https://old.example.com", "encryptedKey" to "local-cipher",
            "tts" to obj("engine" to "aliyun", "encryptedKey" to "local-tts"), "localOnly" to "keep?")
        val merged = DataBackup.mergeConfig(backup, local)
        assertEquals("https://new.example.com", merged.getString("baseUrl"))
        assertEquals("新提示词", merged.getString("prompt"))
        assertEquals("local-cipher", merged.getString("encryptedKey"))
        assertEquals("system", merged.getJSONObject("tts").getString("engine"))
        assertEquals("local-tts", merged.getJSONObject("tts").getString("encryptedKey"))
        assertFalse(merged.has("localOnly"))
    }

    @Test fun mergeConfigRestoresLocalTtsWhenBackupHasNoneAndDropsForgedKey() {
        val backup = obj("model" to "from-backup", "encryptedKey" to "forged")
        val local = obj("model" to "old", "encryptedKey" to "local", "tts" to obj("voice" to "longanyang", "encryptedKey" to "local-tts"))
        val merged = DataBackup.mergeConfig(backup, local)
        assertEquals("from-backup", merged.getString("model"))
        assertEquals("local", merged.getString("encryptedKey"))
        assertEquals("longanyang", merged.getJSONObject("tts").getString("voice"))
        assertEquals("local-tts", merged.getJSONObject("tts").getString("encryptedKey"))
    }

    @Test fun inspectAcceptsOwnExportAndReportsSummary() {
        val root = temp(); val (zip, manifest) = export(root)
        val inspected = DataBackup.inspect(ByteArrayInputStream(zip))
        assertEquals(manifest.entries.size, inspected.entries.size)
        assertEquals(manifest.books.size, inspected.books.size)
        assertEquals(manifest.totalBytes, inspected.totalBytes)
        assertEquals(1, inspected.format)
    }

    @Test fun inspectRejectsMissingManifest() {
        val root = temp(); val (zip, _) = export(root)
        val broken = repack(zip) { name, bytes -> if (name == "manifest.json") null else name to bytes }
        assertFails { DataBackup.inspect(ByteArrayInputStream(broken)) }
        assertFails { DataBackup.restore(ByteArrayInputStream(broken), File(root, "out").apply { mkdirs() }) }
    }

    @Test fun inspectRejectsUnknownFormat() {
        val root = temp(); val (zip, _) = export(root)
        val broken = repack(zip) { name, bytes ->
            if (name != "manifest.json") name to bytes
            else name to JSONObject(bytes.toString(Charsets.UTF_8)).put("format", 99).toString().toByteArray()
        }
        assertFails { DataBackup.inspect(ByteArrayInputStream(broken)) }
    }

    @Test fun inspectRejectsExtraOrMissingEntries() {
        val root = temp(); val (zip, _) = export(root)
        val missing = repack(zip) { name, bytes -> if (name == "books/b1/state.json") null else name to bytes }
        assertFails { DataBackup.inspect(ByteArrayInputStream(missing)) }
        val withStray = appendEntry(zip, "books/b1/unlisted.txt")
        assertFails { DataBackup.inspect(ByteArrayInputStream(withStray)) }
    }

    @Test fun restoreRejectsDigestMismatch() {
        val root = temp(); val (zip, _) = export(root)
        // Same byte length, different content: inspect only sees names and sizes, the digest fails on restore.
        val sameLength = repack(zip) { name, bytes ->
            name to if (name == "books/b1/content/ch1.html") "<p>第二章</p>".toByteArray() else bytes
        }
        val out = File(root, "out").apply { mkdirs() }
        assertFails { DataBackup.restore(ByteArrayInputStream(sameLength), out) }
        assertFalse(File(out, "books/b1/state.json").exists())
    }

    @Test fun inspectRejectsPathTraversalAndIllegalBookIds() {
        val root = temp(); val (zip, _) = export(root)
        listOf("../evil.txt", "books/../../evil.txt", "/etc/passwd", "books/b1/../../evil.txt", "books/bad_id/state.json", "books/b1\\..\\evil.txt").forEach { bad ->
            val withBad = appendEntry(zip, bad)
            assertFails("应拒绝 $bad") { DataBackup.inspect(ByteArrayInputStream(withBad)) }
        }
    }

    private fun appendEntry(zip: ByteArray, name: String): ByteArray {
        val out = ByteArrayOutputStream()
        ZipInputStream(ByteArrayInputStream(zip).buffered()).use { zin ->
            ZipOutputStream(out.buffered()).use { zout ->
                while (true) { val e = zin.nextEntry ?: break; val body = read(zin); zout.putNextEntry(ZipEntry(e.name)); zout.write(body); zout.closeEntry(); zin.closeEntry() }
                zout.putNextEntry(ZipEntry(name)); zout.write("x".toByteArray()); zout.closeEntry()
            }
        }
        return out.toByteArray()
    }

    @Test fun inspectRejectsOversizedAndOvercountedManifest() {
        val root = temp(); val (zip, _) = export(root)
        val oversized = repack(zip) { name, bytes ->
            if (name != "manifest.json") name to bytes
            else name to JSONObject(bytes.toString(Charsets.UTF_8)).apply {
                getJSONArray("entries").getJSONObject(0).put("size", 300L * 1024 * 1024)
            }.toString().toByteArray()
        }
        assertFails { DataBackup.inspect(ByteArrayInputStream(oversized)) }
        val tooMany = repack(zip) { name, bytes ->
            if (name != "manifest.json") name to bytes
            else name to JSONObject(bytes.toString(Charsets.UTF_8)).put("totalBytes", 4L * 1024 * 1024 * 1024).toString().toByteArray()
        }
        assertFails { DataBackup.inspect(ByteArrayInputStream(tooMany)) }
    }

    @Test fun restoreRejectsTruncatedArchive() {
        val root = temp(); val (zip, _) = export(root)
        // ZipInputStream reads local headers only, so drop enough bytes to lose the trailing manifest.
        val truncated = zip.copyOfRange(0, (zip.size * 0.6).toInt())
        assertFails { DataBackup.restore(ByteArrayInputStream(truncated), File(root, "out").apply { mkdirs() }) }
    }

    @Test fun prepareBookSwapKeepsLocalOnlyBooksAndCommits() {
        val root = temp()
        val current = File(root, "books"); val staging = File(root, "staging/books"); val previous = File(root, "books-before-restore")
        write(File(current, "a/state.json"), "A"); write(File(current, "b/state.json"), "B")
        write(File(staging, "a/state.json"), "A-from-backup")
        assertTrue(DataBackup.prepareBookSwap(current, staging, previous))
        assertFalse(current.exists())
        assertEquals("A", File(previous, "a/state.json").readText())
        assertEquals("B", File(staging, "b/state.json").readText())
        assertEquals("A-from-backup", File(staging, "a/state.json").readText())
        DataBackup.swapIn(staging, current); DataBackup.finishBookSwap(previous)
        assertEquals("A-from-backup", File(current, "a/state.json").readText())
        assertEquals("B", File(current, "b/state.json").readText())
        assertFalse(previous.exists())
    }

    @Test fun rollbackRestoresOriginalBooksAfterFailedCommit() {
        val root = temp()
        val current = File(root, "books"); val staging = File(root, "staging/books"); val previous = File(root, "books-before-restore")
        write(File(current, "a/state.json"), "A")
        write(File(staging, "a/state.json"), "A-from-backup")
        assertTrue(DataBackup.prepareBookSwap(current, staging, previous))
        DataBackup.swapIn(staging, current)
        assertNull(DataBackup.rollbackBookSwap(current, previous, true, true))
        assertEquals("A", File(current, "a/state.json").readText())
        assertFalse(previous.exists())
    }

    @Test fun swapWorksOnFreshInstallWithoutBooksFolder() {
        val root = temp()
        val current = File(root, "books"); val staging = File(root, "staging/books"); val previous = File(root, "books-before-restore")
        write(File(staging, "x/state.json"), "X")
        assertFalse(DataBackup.prepareBookSwap(current, staging, previous))
        DataBackup.swapIn(staging, current); DataBackup.finishBookSwap(previous)
        assertEquals("X", File(current, "x/state.json").readText())
    }

    @Test fun fullMergeRoundTripRestoresDeletedBookAndKeepsLocalOnly() {
        val root = temp()
        val source = File(root, "source/books")
        write(File(source, "a/state.json"), obj("id" to "book:a", "title" to "A").toString())
        write(File(source, "a/ready"), "")
        write(File(source, "b/state.json"), obj("id" to "book:b", "title" to "B").toString())
        val out = ByteArrayOutputStream()
        DataBackup.export(source, listOf(DataBackup.BackupRecord("config", config())), out, "0.16.0", 1L)
        val current = File(root, "app/books"); assertTrue(source.copyRecursively(current))
        File(current, "a").deleteRecursively()
        write(File(current, "c/state.json"), "C")
        val restored = DataBackup.restore(ByteArrayInputStream(out.toByteArray()), File(root, "tmp"))
        val previous = File(root, "app/books-before-restore")
        assertTrue(DataBackup.prepareBookSwap(current, restored.booksDir, previous))
        DataBackup.swapIn(restored.booksDir, current); DataBackup.finishBookSwap(previous)
        assertEquals("A", JSONObject(File(current, "a/state.json").readText()).getString("title"))
        assertTrue(File(current, "b/state.json").exists())
        assertEquals("C", File(current, "c/state.json").readText())
        assertFalse(previous.exists())
    }

    private fun assertFails(message: String? = null, block: () -> Unit) {
        try { block(); fail(message ?: "应当拒绝，但通过了") } catch (e: AssertionError) { throw e } catch (e: Exception) { /* expected */ }
    }
}
