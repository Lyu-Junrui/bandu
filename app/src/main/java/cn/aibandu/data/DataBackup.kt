package cn.aibandu.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * One portable ZIP holding every book and every Store record. No Android types: the format,
 * its validation and the config merge are exercised by JVM tests. Store owns the lock, the
 * SQLite transaction and the on-device directory swap; this object only touches plain files.
 */
object DataBackup {
    const val FORMAT = 1
    private const val APP = "cn.aibandu"
    private const val MANIFEST = "manifest.json"
    private const val RECORDS = "records.json"
    private const val README = "README.txt"
    private const val MAX_FILE = 200L * 1024 * 1024
    private const val MAX_TOTAL = 1536L * 1024 * 1024
    private const val MAX_ENTRIES = 20_000
    private const val MAX_MANIFEST = 4 * 1024 * 1024
    private val BOOK_ID = Regex("[A-Za-z0-9-]+")
    private val HEX = Regex("[0-9a-f]{64}")
    private val SECRET_KEYS = setOf("encryptedkey", "apikey", "api_key", "secret", "token", "password", "accesskey", "privatekey", "authorization")

    data class BackupRecord(val id: String, val data: JSONObject)
    data class Entry(val path: String, val size: Long, val sha256: String)
    data class BookInfo(val id: String, val title: String)
    data class Manifest(
        val format: Int, val app: String, val appVersion: String, val createdAt: Long,
        val books: List<BookInfo>, val recordIds: List<String>, val entries: List<Entry>, val totalBytes: Long
    )
    data class Restored(val manifest: Manifest, val records: List<BackupRecord>, val booksDir: File)

    /** Deep copy with device-bound credentials removed at every level, never mutating the caller. */
    fun stripSecrets(value: JSONObject): JSONObject = strip(value) as JSONObject
    private fun strip(value: Any?): Any? = when (value) {
        is JSONObject -> JSONObject().also { copy ->
            value.keys().forEach { key -> if (key.lowercase() !in SECRET_KEYS) copy.put(key, strip(value.get(key))) }
        }
        is JSONArray -> JSONArray().also { copy -> for (i in 0 until value.length()) copy.put(strip(value.get(i))) }
        else -> value
    }

    /** Backup settings win, except only this device's Keystore ciphertexts may survive. */
    fun mergeConfig(backup: JSONObject, local: JSONObject): JSONObject {
        val merged = stripSecrets(backup)
        val localKey = local.optString("encryptedKey", "")
        if (localKey.isNotEmpty()) merged.put("encryptedKey", localKey) else merged.remove("encryptedKey")
        val localTts = local.optJSONObject("tts")
        if (localTts != null) {
            val target = merged.optJSONObject("tts")
            if (target == null) merged.put("tts", JSONObject(localTts.toString()))
            else {
                val ttsKey = localTts.optString("encryptedKey", "")
                if (ttsKey.isNotEmpty()) target.put("encryptedKey", ttsKey) else target.remove("encryptedKey")
            }
        }
        return merged
    }

    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it.toInt() and 0xff) }
    private fun sha(bytes: ByteArray) = hex(MessageDigest.getInstance("SHA-256").digest(bytes))

    /** Only fixed top-level files and books/<safe id>/<safe relative path> may enter the ZIP. */
    private fun validatePath(name: String) {
        require(name.isNotBlank() && !name.startsWith("/") && !name.startsWith("\\") && '\\' !in name && ':' !in name) { "备份内含非法路径：$name" }
        val parts = name.split('/')
        require(parts.none { it.isEmpty() || it == "." || it == ".." }) { "备份内含越界路径：$name" }
        val top = parts[0]
        if (name == MANIFEST || name == RECORDS || name == README) return
        require(top == "books" && parts.size >= 3 && BOOK_ID.matches(parts[1])) { "备份内含未知条目：$name" }
    }

    private fun readme() = """伴读数据备份 · 格式版本 $FORMAT

包含：全部书籍的 EPUB 原文、正文与封面文件、阅读进度、本书总览、讨论、笔记、记忆，以及接口与阅读偏好设置。
不包含：API Key 与 TTS Key。它们由设备 Android Keystore 加密，无法随备份迁移；恢复后请在「设置 → AI 配置」和「设置 → 语音朗读 · TTS」中重新填写。
恢复方式：打开伴读 → 右上角「设置」→ 数据备份 → 从备份恢复 → 选择本文件。
请自行保管：文件含你的藏书和私人笔记，其中书籍原文可能受版权保护，请勿分享给他人。
""".trimIndent()

    private fun Manifest.toJson(): JSONObject = JSONObject().apply {
        put("format", format); put("app", app); put("appVersion", appVersion); put("createdAt", createdAt)
        put("books", JSONArray().also { a -> books.forEach { a.put(JSONObject().put("id", it.id).put("title", it.title)) } })
        put("recordIds", JSONArray().also { a -> recordIds.forEach { a.put(it) } })
        put("entries", JSONArray().also { a -> entries.forEach { a.put(JSONObject().put("path", it.path).put("size", it.size).put("sha256", it.sha256)) } })
        put("totalBytes", totalBytes)
    }

    private fun parseManifest(bytes: ByteArray): Manifest {
        val o = JSONObject(String(bytes, Charsets.UTF_8))
        val format = o.optInt("format", -1)
        require(format == FORMAT) { "备份格式版本不支持（$format）" }
        require(o.optString("app") == APP) { "这不是伴读的备份文件" }
        val books = (0 until o.optJSONArray("books").let { it?.length() ?: 0 }).map { i ->
            val b = o.getJSONArray("books").getJSONObject(i)
            val id = b.optString("id")
            require(id.startsWith("book:") && BOOK_ID.matches(id.removePrefix("book:"))) { "备份含非法书籍 ID" }
            BookInfo(id, b.optString("title"))
        }
        val list = o.optJSONArray("entries") ?: throw IllegalArgumentException("备份缺少文件清单")
        require(list.length() <= MAX_ENTRIES) { "备份文件数超过上限" }
        val entries = (0 until list.length()).map { i ->
            val e = list.getJSONObject(i)
            val path = e.optString("path")
            validatePath(path)
            val size = e.optLong("size", -1)
            val digest = e.optString("sha256")
            require(size in 0..MAX_FILE) { "单个文件超过 200MB：$path" }
            require(HEX.matches(digest)) { "文件摘要格式错误：$path" }
            Entry(path, size, digest)
        }
        require(entries.map { it.path }.toSet().size == entries.size) { "备份清单含重复文件" }
        val sum = entries.sumOf { it.size }
        require(sum <= MAX_TOTAL) { "备份超过 1.5GB 上限" }
        require(o.optLong("totalBytes", -1) == sum) { "备份清单的字节数不一致" }
        val ids = o.optJSONArray("recordIds")
        val recordIds = (0 until (ids?.length() ?: 0)).map { ids!!.getString(it) }
        return Manifest(format, o.optString("app"), o.optString("appVersion"), o.optLong("createdAt"),
            books, recordIds, entries, sum)
    }

    private fun ZipOutputStream.writeBytes(name: String, bytes: ByteArray, now: Long, entries: MutableList<Entry>?) {
        putNextEntry(ZipEntry(name).apply { time = now })
        write(bytes); closeEntry()
        entries?.add(Entry(name, bytes.size.toLong(), sha(bytes)))
    }

    private fun ZipOutputStream.writeFile(name: String, file: File, now: Long, entries: MutableList<Entry>) {
        putNextEntry(ZipEntry(name).apply { time = now })
        val digest = MessageDigest.getInstance("SHA-256")
        var size = 0L
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer); if (n < 0) break
                size += n
                require(size <= MAX_FILE) { "单个文件超过 200MB：$name" }
                digest.update(buffer, 0, n); write(buffer, 0, n)
            }
        }
        closeEntry()
        entries.add(Entry(name, size, hex(digest.digest())))
    }

    /**
     * Called while Store holds its instance lock: no concurrent write can produce a half file.
     * Files are streamed, so a large library never sits in memory.
     */
    fun export(booksDir: File, records: List<BackupRecord>, out: OutputStream, appVersion: String, now: Long): Manifest {
        val recordsBytes = JSONObject().apply {
            put("format", FORMAT)
            put("records", JSONArray().also { a -> records.forEach { a.put(JSONObject().put("id", it.id).put("data", stripSecrets(it.data))) } })
        }.toString().toByteArray(Charsets.UTF_8)
        val readmeBytes = readme().toByteArray(Charsets.UTF_8)
        val dirs = booksDir.listFiles().orEmpty().filter { it.isDirectory && BOOK_ID.matches(it.name) }.sortedBy { it.name }
        val files = mutableListOf<Pair<String, File>>()
        val books = mutableListOf<BookInfo>()
        var total = recordsBytes.size.toLong() + readmeBytes.size
        dirs.forEach { dir ->
            val base = dir.canonicalPath + File.separator
            val state = File(dir, "state.json")
            val readable = if (state.exists()) state else File(dir, "state.json.bak")
            if (readable.exists()) {
                val title = runCatching { JSONObject(readable.readText(Charsets.UTF_8)).optString("title") }.getOrDefault("")
                books.add(BookInfo("book:" + dir.name, title))
            }
            dir.walkTopDown().filter { it.isFile && it.canonicalPath.startsWith(base) }.sortedBy { it.path }.forEach { f ->
                require(f.length() <= MAX_FILE) { "单个文件超过 200MB：${f.name}" }
                total += f.length()
                files.add("books/${dir.name}/" + f.toRelativeString(dir).replace(File.separatorChar, '/') to f)
            }
        }
        require(files.size + 3 <= MAX_ENTRIES) { "备份文件数超过上限" }
        require(total <= MAX_TOTAL) { "备份超过 1.5GB 上限，请先删除部分书籍再导出" }
        val entries = mutableListOf<Entry>()
        var manifest: Manifest? = null
        ZipOutputStream(out.buffered()).use { zip ->
            files.forEach { (path, file) -> zip.writeFile(path, file, now, entries) }
            zip.writeBytes(RECORDS, recordsBytes, now, entries)
            zip.writeBytes(README, readmeBytes, now, entries)
            val summary = Manifest(FORMAT, APP, appVersion, now, books, records.map { it.id }, entries.toList(), entries.sumOf { it.size })
            manifest = summary
            zip.writeBytes(MANIFEST, summary.toJson().toString().toByteArray(Charsets.UTF_8), now, null)
        }
        return manifest ?: error("导出未完成")
    }

    private fun readBounded(input: InputStream, limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream(); val buffer = ByteArray(8192); var size = 0
        while (true) {
            val n = input.read(buffer); if (n < 0) break
            size += n; require(size <= limit) { "备份清单过大" }; out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }

    private fun drain(input: InputStream, name: String): Long {
        val buffer = ByteArray(64 * 1024); var size = 0L
        while (true) {
            val n = input.read(buffer); if (n < 0) break
            size += n; require(size <= MAX_FILE) { "条目超过 200MB：$name" }
        }
        return size
    }

    /** Preview-only pass: validates names, the manifest and every entry's CRC without writing a file. */
    fun inspect(input: InputStream): Manifest {
        val sizes = mutableMapOf<String, Long>()
        var manifestBytes: ByteArray? = null
        ZipInputStream(input.buffered()).use { zip ->
            var count = 0
            while (true) {
                val e = zip.nextEntry ?: break
                count++; require(count <= MAX_ENTRIES + 1) { "备份文件数超过上限" }
                validatePath(e.name)
                // DEFLATED entries write their real length in a trailing data descriptor, so
                // ZipEntry.size is not reliable here; reading to EOF also verifies the CRC.
                if (e.name == MANIFEST) {
                    require(manifestBytes == null) { "备份含多个清单" }
                    manifestBytes = readBounded(zip, MAX_MANIFEST)
                } else {
                    val size = drain(zip, e.name)
                    require(sizes.put(e.name, size) == null) { "备份含重复条目：${e.name}" }
                }
                zip.closeEntry()
            }
        }
        val manifest = parseManifest(manifestBytes ?: throw IllegalArgumentException("备份缺少清单，可能已损坏"))
        require(sizes.keys == manifest.entries.map { it.path }.toSet()) { "备份文件不完整或含清单外的文件" }
        manifest.entries.forEach { entry ->
            require(sizes[entry.path] == entry.size) { "文件大小与清单不符：${entry.path}" }
        }
        return manifest
    }

    /**
     * Directory half of Store's merge restore, kept free of Android types so the swap and its
     * rollback are testable on the JVM. Backup books win by id; local-only books are copied into
     * the staging folder before the current one is moved aside.
     */
    fun prepareBookSwap(current: File, staging: File, previous: File): Boolean {
        if (!staging.exists()) require(staging.mkdirs()) { "备份不含书籍目录" }
        current.listFiles().orEmpty().filter { it.isDirectory && !File(staging, it.name).exists() }.forEach { dir ->
            require(dir.copyRecursively(File(staging, dir.name), overwrite = false)) { "无法保留本机书籍 ${dir.name}" }
        }
        if (previous.exists()) require(previous.deleteRecursively()) { "无法清理上次恢复的暂存目录" }
        val hadBooks = current.exists()
        if (hadBooks) require(current.renameTo(previous)) { "无法暂存当前书架" }
        return hadBooks
    }
    fun swapIn(staging: File, current: File) {
        require(staging.renameTo(current)) { "无法写入恢复后的书架" }
    }
    fun finishBookSwap(previous: File) {
        if (previous.exists()) require(previous.deleteRecursively()) { "无法清理暂存书架" }
    }
    /** Returns a rollback failure instead of hiding the original exception. */
    fun rollbackBookSwap(current: File, previous: File, hadBooks: Boolean, switched: Boolean): Throwable? = try {
        if (switched) current.deleteRecursively()
        if (hadBooks && previous.exists()) require(previous.renameTo(current)) { "恢复失败且原书架未能还原；原数据仍在 books-before-restore 目录" }
        null
    } catch (t: Throwable) { t }

    /** Validates and unpacks into [targetDir]; on any failure the directory is left empty. */
    fun restore(input: InputStream, targetDir: File): Restored {
        require(!targetDir.exists() || targetDir.listFiles().isNullOrEmpty()) { "恢复临时目录必须为空" }
        require(targetDir.mkdirs() || targetDir.isDirectory) { "无法创建恢复临时目录" }
        try {
            val actual = mutableMapOf<String, Pair<Long, String>>()
            ZipInputStream(input.buffered()).use { zip ->
                var count = 0; var grand = 0L
                while (true) {
                    val e = zip.nextEntry ?: break
                    count++; require(count <= MAX_ENTRIES + 1) { "备份文件数超过上限" }
                    validatePath(e.name)
                    val file = File(targetDir, e.name)
                    require(file.canonicalPath.startsWith(targetDir.canonicalPath + File.separator)) { "备份内含越界路径" }
                    file.parentFile?.mkdirs()
                    val digest = MessageDigest.getInstance("SHA-256")
                    var size = 0L
                    file.outputStream().buffered().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val n = zip.read(buffer); if (n < 0) break
                            size += n; grand += n
                            require(size <= MAX_FILE) { "条目超过 200MB：${e.name}" }
                            require(grand <= MAX_TOTAL) { "备份超过 1.5GB 上限" }
                            digest.update(buffer, 0, n); output.write(buffer, 0, n)
                        }
                    }
                    actual[e.name] = size to hex(digest.digest())
                    zip.closeEntry()
                }
            }
            val manifestFile = File(targetDir, MANIFEST)
            require(manifestFile.exists()) { "备份缺少清单，可能已损坏" }
            val manifest = parseManifest(manifestFile.readBytes())
            require(actual.keys == manifest.entries.map { it.path }.toSet() + MANIFEST) { "备份文件不完整或含清单外的文件" }
            manifest.entries.forEach { entry ->
                val (size, digest) = actual[entry.path] ?: throw IllegalArgumentException("备份缺文件：${entry.path}")
                require(size == entry.size && digest == entry.sha256) { "文件校验失败：${entry.path}" }
            }
            val recordsFile = File(targetDir, RECORDS)
            require(recordsFile.exists()) { "备份缺少设置记录" }
            val body = JSONObject(recordsFile.readText(Charsets.UTF_8))
            require(body.optInt("format", -1) == FORMAT) { "设置记录格式不支持" }
            val array = body.getJSONArray("records")
            val records = (0 until array.length()).map { i ->
                val r = array.getJSONObject(i)
                BackupRecord(r.getString("id"), stripSecrets(r.getJSONObject("data")))
            }
            require(records.map { it.id }.toSet().size == records.size) { "备份含重复设置记录" }
            return Restored(manifest, records, File(targetDir, "books"))
        } catch (t: Throwable) {
            targetDir.deleteRecursively()
            throw t
        }
    }
}
