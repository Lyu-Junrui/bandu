package cn.aibandu.ai

import cn.aibandu.data.obj
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class BookKnowledgeTest {
    private fun book()=obj("id" to "book:test","lectureDoc" to "既有全书讲解","memory" to "不同的旧书籍记忆","scopes" to JSONObject(),"notes" to JSONArray().put(obj("text" to "我的笔记")),
        "segments" to JSONArray().put(obj("id" to "s0","text" to "理解与责任并不冲突。")),"conversations" to JSONArray().put(obj("id" to "c1","scope" to "book","messages" to JSONArray().put(obj("id" to "m1","role" to "assistant","complete" to true,"text" to "理解和责任可以并存。","citations" to JSONArray().put(obj("id" to "s0","quote" to "理解与责任")))))))
    private fun result(target:String="")=obj("changes" to JSONArray().put(obj("target" to target,"section" to "concepts","title" to "责任","text" to "理解可以解释原因，责任仍然保留。","kind" to "interpretation","sources" to JSONArray().put("s0"))))
    @Test fun migrationKeepsDistinctLegacyMaterialAndOnlyRunsOnce(){
        val b=book();BookKnowledge.ensure(b);assertEquals("既有全书讲解",BookKnowledge.entries(b).getJSONObject(0).getString("text"));assertEquals("不同的旧书籍记忆",b.getString("memory"))
        b.put("lectureDoc","后台后来产生的内容");BookKnowledge.ensure(b);assertEquals("既有全书讲解",BookKnowledge.entries(b).getJSONObject(0).getString("text"))
    }
    @Test fun previewDoesNotWriteAndCommitCanBeRestoredWithoutChangingNotes(){
        val b=book();BookKnowledge.ensure(b);val before=b.toString();val draft=BookKnowledge.preview(b,"c1",result());assertEquals(before,b.toString());assertEquals(1,BookKnowledge.entries(b).length())
        assertTrue(BookKnowledge.save(b,draft));assertEquals(2,BookKnowledge.entries(b).length());assertEquals("c1",BookKnowledge.entries(b).getJSONObject(1).getJSONArray("conversations").getString(0))
        val revision=b.getJSONArray("knowledgeRevisions").getJSONObject(0);BookKnowledge.restore(b,revision);assertEquals(1,BookKnowledge.entries(b).length());assertEquals("我的笔记",b.getJSONArray("notes").getJSONObject(0).getString("text"));assertTrue(b.getInt("knowledgeVersion")>1)
    }
    @Test fun stalePreviewCannotOverwriteNewKnowledge(){
        val b=book();BookKnowledge.ensure(b);val old=BookKnowledge.preview(b,"c1",result());val fresh=BookKnowledge.preview(b,"c1",result());BookKnowledge.save(b,fresh)
        assertThrows(IllegalArgumentException::class.java){BookKnowledge.save(b,old)};assertEquals(2,BookKnowledge.entries(b).length())
    }
    @Test fun rejectsInventedSourcesAndUnrelatedConversationSources(){
        val b=book();BookKnowledge.ensure(b);val wrong=result();wrong.getJSONArray("changes").getJSONObject(0).put("sources",JSONArray().put("s99"))
        assertThrows(IllegalArgumentException::class.java){BookKnowledge.preview(b,"c1",wrong)}
        b.getJSONArray("segments").put(obj("id" to "s2","text" to "不在讨论中的段落"));wrong.getJSONArray("changes").getJSONObject(0).put("sources",JSONArray().put("s2"))
        assertThrows(IllegalArgumentException::class.java){BookKnowledge.preview(b,"c1",wrong)}
    }
    @Test fun noChangesDoesNotMakeRevisionAndUpdateRetainsOldProvenance(){
        val b=book();BookKnowledge.ensure(b);val empty=BookKnowledge.preview(b,"c1",obj("changes" to JSONArray()));assertFalse(BookKnowledge.save(b,empty));assertEquals(0,b.optInt("knowledgeVersion"))
        BookKnowledge.save(b,BookKnowledge.preview(b,"c1",result()));val entry=BookKnowledge.entries(b).getJSONObject(1);entry.getJSONArray("conversations").put("older-conversation")
        val update=result(entry.getString("id"));update.getJSONArray("changes").getJSONObject(0).put("text","新增理解，保留原有讨论来源。")
        BookKnowledge.save(b,BookKnowledge.preview(b,"c1",update));assertEquals(2,BookKnowledge.entries(b).length());assertEquals(2,BookKnowledge.entries(b).getJSONObject(1).getJSONArray("conversations").length())
    }
    @Test fun duplicateTargetsAndEmptyEditsAreRejected(){
        val b=book();BookKnowledge.ensure(b);val target=BookKnowledge.entries(b).getJSONObject(0).getString("id");val r=result(target);r.getJSONArray("changes").put(JSONObject(r.getJSONArray("changes").getJSONObject(0).toString()))
        assertThrows(IllegalArgumentException::class.java){BookKnowledge.preview(b,"c1",r)}
        val d=BookKnowledge.preview(b,"c1",result());d.getJSONArray("changes").getJSONObject(0).put("text","")
        assertThrows(IllegalArgumentException::class.java){BookKnowledge.save(b,d)}
    }
    @Test fun previewHidesInternalCitationMarkersAndRejectsFabricatedQuotes(){
        val b=book();BookKnowledge.ensure(b);val r=result();r.getJSONArray("changes").getJSONObject(0).put("text","核心：[[s0|理解与责任并不冲突]]。")
        val d=BookKnowledge.preview(b,"c1",r);assertEquals("核心：理解与责任并不冲突。",d.getJSONArray("changes").getJSONObject(0).getString("text"))
        r.getJSONArray("changes").getJSONObject(0).put("text","[[s0|书中没有写过的句子]]")
        assertThrows(IllegalArgumentException::class.java){BookKnowledge.preview(b,"c1",r)}
    }
}
