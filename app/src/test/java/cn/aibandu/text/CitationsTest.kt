package cn.aibandu.text

import cn.aibandu.content.BookIndex
import cn.aibandu.data.obj
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/**
 * The citation pipeline: markers and stored references become links only when the quote is
 * verbatim in the segment it names. These are the invariants the reader relies on — a source
 * is a source only when the book actually contains it.
 */
class CitationsTest {
    private val book=obj("segments" to JSONArray().put(obj("id" to "s0","text" to "序言。知识需要反复实践。末尾。")))

    /** The same pipeline the UI runs: markdown to text, then sources placed inside that text. */
    private fun layout(book:JSONObject,text:String):Pair<String,List<Citations.Link>> {
        val index=BookIndex(book)
        val doc=Markdown.parse(text)
        val refs=Citations.collect(index,text,null,doc.citations)
        return doc.text to Citations.links(index,doc.text,doc.citations,refs)
    }

    @Test fun inlineAndLegacyQuotesBecomeVerifiedLinks() {
        val (text,links)=layout(book,"作者说[[s0|知识需要反复实践]]，因此要练习。")
        assertEquals("作者说知识需要反复实践，因此要练习。",text)
        assertEquals(1,links.size);assertEquals(3,links[0].offset)
        assertEquals("知识需要反复实践",text.substring(links[0].start,links[0].end))
        assertTrue(layout(book,"他说：“知识需要反复实践”。").second.isNotEmpty())
    }
    @Test fun invalidReferencesNeverBecomeClickable() {
        assertTrue(layout(book,"[[s999|不存在的原文]]").second.isEmpty())
        assertTrue(layout(book,"[[s0|伪造引文]]").second.isEmpty())
    }
    @Test fun identicalQuotesKeepTheirExplicitSourceIds() {
        val b=obj("segments" to JSONArray().put(obj("id" to "s0","text" to "共同引文在第一处")).put(obj("id" to "s1","text" to "共同引文在第二处")))
        assertEquals(listOf("s0","s1"),layout(b,"第一处[[s0|共同引文]]，第二处[[s1|共同引文]]。").second.map{it.id})
    }
    @Test fun invalidMarkerCannotBorrowAnotherMarkersValidLink() {
        val b=obj("segments" to JSONArray().put(obj("id" to "s1","text" to "共同引文")))
        val (text,links)=layout(b,"[[s999|共同引文]]，[[s1|共同引文]]")
        assertEquals("共同引文，共同引文",text)
        assertEquals(1,links.size);assertEquals(5,links[0].start);assertEquals("s1",links[0].id)
    }
    @Test fun storedCitationsSurviveWithoutAMarkerInTheText() {
        val index=BookIndex(book)
        val doc=Markdown.parse("作者在这段里写道「知识需要反复实践」，并进一步展开自己的看法。")
        val stored=JSONArray().put(obj("id" to "s0","quote" to "知识需要反复实践","offset" to 3))
        val refs=Citations.collect(index,doc.text,stored,doc.citations)
        val links=Citations.links(index,doc.text,doc.citations,refs)
        assertEquals(1,links.size)
        assertEquals("知识需要反复实践",doc.text.substring(links[0].start,links[0].end))
    }
    @Test fun aClosedMarkerIsALinkWhileTheAnswerIsStillIncomplete() {
        // Only the markers are resolved during streaming, so a closed marker links at once.
        val index=BookIndex(book)
        val doc=Markdown.parse("先说结论，原文是[[s0|知识需要反复实践]]，后面还在写")
        val links=Citations.links(index,doc.text,doc.citations,emptyList())
        assertEquals(1,links.size)
        assertEquals("知识需要反复实践",doc.text.substring(links[0].start,links[0].end))
    }
    @Test fun markersAreFoundAcrossTheWholeAnswer() {
        val text="开头\n见[[s0|知识需要反复实践]]，另见[[s0|末尾]]。"
        assertEquals(2,Citations.markers(text).size)
        assertEquals("s0",Citations.markers(text)[0].id)
    }
}
