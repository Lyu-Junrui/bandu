package cn.aibandu.content

import cn.aibandu.data.objects
import org.json.JSONObject
import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class EpubContentTest {
    private fun fixture(body: String, css: String=""): Pair<JSONObject,File> {
        val dir=kotlin.io.path.createTempDirectory().toFile()
        val epub=File(dir,"book.epub")
        val entries=mapOf(
            "META-INF/container.xml" to "<container><rootfiles><rootfile full-path='OPS/book.opf'/></rootfiles></container>",
            "OPS/book.opf" to "<package><metadata><title>Styles</title></metadata><manifest><item id='c' href='chapter.xhtml'/></manifest><spine><itemref idref='c'/></spine></package>",
            "OPS/chapter.xhtml" to "<html><head><link rel='stylesheet' href='style.css'/></head><body class='calibre'>$body</body></html>",
            "OPS/style.css" to css)
        ZipOutputStream(epub.outputStream()).use{z->entries.forEach{(name,value)->z.putNextEntry(ZipEntry(name));z.write(value.toByteArray());z.closeEntry()}}
        val root=File(dir,"content")
        return Epub.parse(epub,root) to root
    }

    @Test fun restoresCalibreTitlesAndInlineFormattingForAnAlreadyParsedBook() {
        val (book,root)=fixture("<p class='center'><span class='large'><span class='bold'>Chapter title</span></span></p><p>Body <em>emphasis</em>.</p>",".large{font-size:1.83333em}.bold{font-weight:bold}.center{text-align:center}")
        val before=book.toString()
        val doc=Jsoup.parse(EpubContent.render(book,root))
        assertEquals("Chapter title",doc.selectFirst("p.center .large .bold")!!.text())
        assertEquals("emphasis",doc.selectFirst("em")!!.text())
        assertEquals(listOf("Chapter title","Body emphasis."),book.getJSONArray("segments").objects().map{s->doc.select(".source[data-seg=${s.getString("id")}]").joinToString(""){it.wholeText()}})
        assertEquals("Rendering must not rewrite existing references or book state",before,book.toString())
    }

    @Test fun preservesListsTablesAndBreaksWithLegacyCharacterOffsets() {
        val (book,root)=fixture("<p>  Alpha <strong>bold</strong>\n <em>italic</em> end<br/>second </p><ol start='3'><li>One</li><li>Two</li></ol><table><tr><th>A</th><th>B</th></tr><tr><td>C</td><td>D</td></tr></table>")
        val doc=Jsoup.parse(EpubContent.render(book,root))
        val spans=doc.select(".source[data-seg=s0]")
        assertEquals("Alpha bold italic end second",spans.joinToString(""){it.wholeText()})
        assertEquals("bold",doc.selectFirst("strong")!!.text())
        assertEquals("6",doc.selectFirst("strong .source")!!.attr("data-start"))
        assertEquals(1,doc.select("br").size)
        assertEquals("3",doc.selectFirst("ol")!!.attr("start"))
        assertEquals(listOf("One","Two"),doc.select("li").map{it.text()})
        assertEquals(listOf("A","B"),doc.select("th").map{it.text()})
        assertEquals(listOf("C","D"),doc.select("td").map{it.text()})
        assertEquals(7,book.getJSONArray("segments").length())
    }

    @Test fun oldAnchorSplitsInsideFormattingKeepTheirOwnIds() {
        val (book,root)=fixture("<p>Before <span id='anchor'><strong>nested</strong> text</span> after</p>")
        val doc=Jsoup.parse(EpubContent.render(book,root))
        assertEquals("Before",doc.select(".source[data-seg=s0]").joinToString(""){it.wholeText()})
        assertEquals("nested text after",doc.select(".source[data-seg=s1]").joinToString(""){it.wholeText()})
        assertEquals("nested",doc.selectFirst("strong")!!.text())
        assertEquals(1,book.getJSONObject("locations").getInt("OPS/chapter.xhtml#anchor"))
    }

    @Test fun unsafeMarkupCannotCreateBridgeTargetsOrActiveContent() {
        val (book,root)=fixture("<p onclick='Reader.controls()' data-seg='s999'><span class='source' data-start='9'>Safe</span></p><script>Reader.controls()</script><iframe src='https://evil.example'></iframe><form><input value='secret'></form><img src='https://evil.example/track.png'><a href='javascript:Reader.controls()'>Link</a>")
        val doc=Jsoup.parse(EpubContent.render(book,root))
        assertTrue(doc.select("script,iframe,form,input,[onclick],[data-seg=s999],a[href^=javascript],img[src^=https://evil]").isEmpty())
        assertEquals("Safe",doc.select(".source[data-seg=s0]").joinToString(""){it.wholeText()})
        assertTrue(doc.select(".source").all{it.hasAttr("data-seg")})
    }

    @Test fun aChangedSourceFallsBackWithoutAttachingOldReferencesToDifferentText() {
        val (book,root)=fixture("<p><strong>Original</strong> paragraph.</p>")
        File(root,"OPS/chapter.xhtml").writeText("<p>Different replacement text</p>")
        val doc=Jsoup.parse(EpubContent.render(book,root))
        assertEquals("Original paragraph.",doc.select(".source[data-seg=s0]").joinToString(""){it.wholeText()})
        assertFalse(doc.text().contains("Different replacement"))
    }

    @Test fun aMissingOrEscapingSourceStillDisplaysTheStoredText() {
        val (book,root)=fixture("<p>Readable offline</p>")
        book.getJSONArray("segments").getJSONObject(0).put("path","../../outside.xhtml")
        val doc=Jsoup.parse(EpubContent.render(book,root))
        assertEquals("Readable offline",doc.select(".source[data-seg=s0]").joinToString(""){it.wholeText()})
    }

    @Test fun rootIdsAndClassesStillTargetTheOriginalDocument() {
        val (book,root)=fixture("<p class='title'>A chapter</p>","html#publication.rooted body#chapter .title{font-size:2em}")
        val path=File(root,"OPS/chapter.xhtml")
        path.writeText(path.readText().replace("<html>","<html id='publication' class='rooted'>").replace("<body class='calibre'>","<body id='chapter' class='calibre'>"))
        val doc=Jsoup.parse(EpubContent.render(book,root))
        val title=doc.selectFirst("#publication.rooted #chapter.calibre .title")
        assertNotNull("Publisher root identity must remain targetable",title)
        assertEquals("A chapter",title!!.text())
    }
}
