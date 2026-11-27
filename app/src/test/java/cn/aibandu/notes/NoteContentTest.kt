package cn.aibandu.notes

import cn.aibandu.content.BookIndex
import cn.aibandu.data.obj
import cn.aibandu.text.Citations
import cn.aibandu.text.Markdown
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/**
 * What survives 存为笔记: the answer's text, its source markers and the verified citations.
 *
 * The note page draws a note with inline source links only while the note body is still that
 * answer; an edited note keeps its plain text and its separate list of paragraphs instead.
 */
class NoteContentTest {
    private val answer="[[s0|理解与责任并不冲突]]，但它们需要同时被看见。"

    private fun message(text:String=answer)=obj("id" to "a1","role" to "assistant","text" to text,"complete" to true,
        "citations" to JSONArray().put(obj("id" to "s0","quote" to "理解与责任并不冲突","offset" to 0)))

    private fun book(text:String=answer,withConversation:Boolean=true):JSONObject {
        val conversations=if(withConversation)JSONArray().put(obj("id" to "c1","scope" to "book","messages" to JSONArray().put(message(text)))) else JSONArray()
        return obj("id" to "book:note-test","segments" to JSONArray().put(obj("id" to "s0","text" to "理解与责任并不冲突。")),"conversations" to conversations)
    }

    private fun record(b:JSONObject,msg:JSONObject=message())=NoteContent.record(msg,"book","c1","n1",7L)

    /** The recording the button writes keeps the markers, the citable text and the sources. */
    @Test fun savedRecordKeepsMarkersAndCitations() {
        val note=record(book())
        assertEquals(answer,note.getString("raw"))
        assertEquals("理解与责任并不冲突，但它们需要同时被看见。",note.getString("text"))
        assertEquals("s0",note.getJSONArray("sources").getString(0))
        assertEquals("理解与责任并不冲突",note.getJSONArray("citations").getJSONObject(0).getString("quote"))
        assertEquals("c1",note.getString("conversation"));assertEquals("a1",note.getString("message"))
    }

    /** A saved note is drawn from its own record, so its links do not depend on the discussion. */
    @Test fun savedNoteRendersItsInlineSourceLinks() {
        val b=book();val source=NoteContent.of(b,record(b))
        assertNotNull(source)
        val index=BookIndex(b);val doc=Markdown.parse(source!!.raw)
        val links=Citations.links(index,doc.text,doc.citations,Citations.collect(index,source.raw,source.citations,doc.citations))
        assertEquals(1,links.size)
        assertEquals("理解与责任并不冲突",doc.text.substring(links[0].start,links[0].end))
        assertEquals("s0",links[0].id)
    }

    /** A note outlives the discussion it came from and still keeps its source links. */
    @Test fun noteSurvivesDeletingItsConversation() {
        val b=book();val note=record(b)
        b.put("conversations",JSONArray())
        val source=NoteContent.of(b,note)
        assertNotNull(source);assertEquals(answer,source!!.raw)
    }

    /** Notes saved before `raw` existed find the answer they were copied from. */
    @Test fun legacyNoteFindsItsAnswer() {
        val b=book()
        val legacy=obj("id" to "n0","text" to Markdown.parse(answer).text,"sources" to JSONArray().put("s0"),
            "scopeTitle" to "讨论摘记","conversation" to "c1","message" to "a1")
        val source=NoteContent.of(b,legacy)
        assertNotNull(source);assertEquals(answer,source!!.raw)
        assertEquals("理解与责任并不冲突",source.citations?.getJSONObject(0)?.getString("quote"))
    }

    /** An edited note no longer matches its answer, so its markers are not trusted. */
    @Test fun editedNoteStaysPlainText() {
        assertNull(NoteContent.of(book(),record(book()).put("text","我自己的续写。")))
    }

    /** A note written by hand has no answer behind it. */
    @Test fun noteWrittenByHandHasNoSource() {
        assertNull(NoteContent.of(book(),obj("id" to "n2","text" to "我的想法","sources" to JSONArray(),"scopeTitle" to "我的想法")))
    }

    /** An answer without markers still opens, it simply has nothing to link. */
    @Test fun answerWithoutMarkersKeepsNoLinks() {
        val b=book("没有引用的一轮回答。")
        val source=NoteContent.of(b,record(b,message("没有引用的一轮回答。")))
        assertNotNull(source);assertEquals(0,Markdown.parse(source!!.raw).citations.size)
    }
}
