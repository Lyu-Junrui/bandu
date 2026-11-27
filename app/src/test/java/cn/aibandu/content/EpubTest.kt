package cn.aibandu.content

import cn.aibandu.data.objects
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class EpubTest {
    private fun epub(extra: Map<String,String> = emptyMap()): File {
        val f = File.createTempFile("book", ".epub")
        val entries = mapOf("mimetype" to "application/epub+zip", "META-INF/container.xml" to "<container><rootfiles><rootfile full-path='OPS/book.opf'/></rootfiles></container>",
            "OPS/book.opf" to "<package><metadata><title>测试书</title><creator>作者</creator></metadata><manifest><item id='c' href='c.xhtml' media-type='application/xhtml+xml'/><item id='n' href='nav.xhtml' properties='nav' media-type='application/xhtml+xml'/></manifest><spine><itemref idref='c'/></spine></package>",
            "OPS/c.xhtml" to "<html><body><h1 id='a'>章一</h1><p>第一章内容</p><h1 id='b'>章二</h1><p>第二章内容</p><script>alert(1)</script></body></html>",
            "OPS/nav.xhtml" to "<html><body><nav epub:type='toc'><ol><li><a href='c.xhtml#a'>章一</a></li><li><a href='c.xhtml#b'>章二</a></li></ol></nav></body></html>") + extra
        ZipOutputStream(f.outputStream()).use { z -> entries.forEach { (n,v) -> z.putNextEntry(ZipEntry(n)); z.write(v.toByteArray()); z.closeEntry() } }
        return f
    }
    @Test fun parsesAnchorsAndSanitizes() {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        val b = Epub.parse(epub(), dir)
        assertEquals("测试书", b.getString("title"))
        val chapters = b.getJSONArray("chapters")
        assertEquals(2, chapters.length())
        assertTrue(chapters.getJSONObject(0).getInt("end") <= chapters.getJSONObject(1).getInt("start"))
        assertFalse(b.getJSONArray("segments").toString().contains("alert(1)"))
    }
    @Test fun refusesManifestResourceEscape() {
        assertThrows(IllegalArgumentException::class.java) { Epub.resolve("OPS/book.opf","../../../../databases/reader.db") }
        assertThrows(IllegalArgumentException::class.java) { Epub.resolve("OPS/book.opf","%2e%2e/%2e%2e/databases/reader.db") }
    }
    @Test fun preservesMixedContainersAndStandaloneImages() {
        val html="<html><body><div>前文<p>正文</p>后文</div><div>纯容器</div><ul><li>父项<ul><li>子项</li></ul></li></ul><img src='cover.png'/></body></html>"
        val b=Epub.parse(epub(mapOf("OPS/c.xhtml" to html,"OPS/cover.png" to "fixture")),kotlin.io.path.createTempDirectory().toFile())
        val text=b.getJSONArray("segments").objects().joinToString("|") {it.getString("text")}
        listOf("前文","正文","后文","纯容器","父项","子项").forEach {assertTrue("Missing $it in $text",text.contains(it))}
        assertTrue(b.getJSONArray("segments").objects().any {it.getString("html").contains("<img")})
    }
    @Test fun refusesTraversal() {
        assertThrows(IllegalArgumentException::class.java) { Epub.parse(epub(mapOf("../escape.txt" to "bad")), kotlin.io.path.createTempDirectory().toFile()) }
    }
    @Test fun refusesEncryption() {
        assertThrows(IllegalArgumentException::class.java) { Epub.parse(epub(mapOf("META-INF/encryption.xml" to "<encryption><EncryptedData/></encryption>")), kotlin.io.path.createTempDirectory().toFile()) }
    }
}
