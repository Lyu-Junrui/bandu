package cn.aibandu
import org.junit.Assert.*
import org.junit.Test
import org.json.JSONArray
class RulesTest {
    @Test fun zeroChunkPauseAndFailureRemainVisibleAfterProviderSetup() {
        val b=obj("analysisPaused" to true,"analysisTotal" to 0,"chunkResults" to JSONArray(),"status" to "已暂停")
        assertTrue(Rules.analysisLabel(b,true).contains("暂停"))
        b.put("analysisPaused",false).put("status","部分失败，可重试：网络断开")
        assertTrue(Rules.analysisLabel(b,true).contains("网络断开"))
    }
    @Test fun progressUsesStableTextPositionAndClampsInvalidLocator() {
        val b=obj("segments" to JSONArray().put(obj("id" to "s0","text" to "1234567890")).put(obj("id" to "s1","text" to "abcdefghij")),"position" to obj("segment" to "s1","offset" to 0))
        assertEquals(0.5,Rules.readingFraction(b),0.001)
        b.put("position",obj("segment" to "s0","offset" to -5))
        assertEquals(0.0,Rules.readingFraction(b),0.001)
    }
    private fun book() = obj("segments" to JSONArray().put(obj("id" to "s0","text" to "真实原文引用文字")),"memoryVersion" to 3)
    @Test fun citationsRejectForeignAndInventedQuotes() {
        val c = JSONArray().put(obj("id" to "s0","quote" to "真实原文")).put(obj("id" to "s1","quote" to "真实原文")).put(obj("id" to "s0","quote" to "虚构引文"))
        assertEquals(1,Rules.citations(book(),c).length())
    }
    @Test fun proposalsRequireCurrentVersion() {
        assertFalse(Rules.canAccept(book(),obj("baseVersion" to 2)))
        assertTrue(Rules.canAccept(book(),obj("baseVersion" to 3)))
        assertFalse(Rules.canAccept(book(),obj("baseVersion" to 3,"status" to "rejected")))
    }
    @Test fun emptyAndTruncatedRepliesCannotComplete() {
        assertThrows(Exception::class.java) { Rules.parse("{\"answer\":\"\"}") }
        assertThrows(Exception::class.java) { Rules.parse("{\"answer\":\"half") }
    }
    @Test fun chunksCoverEveryCharacterAndHaveStableIds() {
        val text = "正文abcdef".repeat(300)
        val chunks = Rules.chunks(JSONArray().put(obj("id" to "s0","text" to text)),400)
        assertTrue(chunks.size>1)
        assertEquals(text,chunks.flatMap { it.getJSONArray("parts").objects() }.joinToString("") { it.getString("text") })
        assertEquals(chunks.toString(),Rules.chunks(JSONArray().put(obj("id" to "s0","text" to text)),400).toString())
    }
    @Test fun pageAnchorSurvivesReflowAndStopsAtEnd() {
        val scope = obj("from" to obj("segment" to "s0","offset" to 10),"to" to obj("segment" to "s1","offset" to 20))
        assertTrue(Rules.pageContains(scope,obj("segment" to "s1","offset" to 0)))
        assertFalse(Rules.pageContains(scope,obj("segment" to "s1","offset" to 20)))
    }
    @Test fun pageOverlapFindsConversationWhenNewStartIsEarlier() {
        val old=obj("from" to obj("segment" to "s1","offset" to 30),"to" to obj("segment" to "s2","offset" to 20))
        val reflow=obj("from" to obj("segment" to "s1","offset" to 0),"to" to obj("segment" to "s1","offset" to 80))
        assertTrue(Rules.pageOverlaps(old,reflow))
        assertFalse(Rules.pageOverlaps(old,obj("from" to obj("segment" to "s0","offset" to 0),"to" to obj("segment" to "s1","offset" to 30))))
    }
    @Test fun historyKeepsRecentDiscussionWhenOlderMessagesDoNotFit() {
        val a=JSONArray().put(obj("role" to "user","text" to "旧话题".repeat(1000),"complete" to true)).put(obj("role" to "assistant","text" to "第一点是甲，第二点是乙。","complete" to true)).put(obj("role" to "user","text" to "记录刚才第二点","complete" to true))
        val result=Rules.recentHistory(a,400)
        assertEquals(2,result.length())
        assertTrue(result.toString().contains("第二点是乙"))
        assertTrue(result.toString().contains("记录刚才第二点"))
    }
    @Test fun nullAnswerIsNotACompletedReply() {
        for(value in listOf("null","123","{}","[]","\"null\""))
            assertThrows(IllegalArgumentException::class.java) { Rules.parse("{\"answer\":$value}") }
    }
    @Test fun optionalNullsDoNotBecomeActions() {
        val result=Rules.parse("{\"answer\":\"正文讲解\",\"explanationUpdate\":null,\"note\":{\"text\":null},\"preference\":{\"tone\":null}}")
        assertEquals("",result.optString("explanationUpdate"))
        assertEquals("",result.getJSONObject("note").optString("text"))
        assertEquals("",result.getJSONObject("preference").optString("tone"))
    }
    @Test fun retrieveCannotBypassAnswerTypeValidation() {
        for(value in listOf("123","{}","[]","\"null\""))
            assertThrows(IllegalArgumentException::class.java) { Rules.parse("{\"answer\":$value,\"retrieve\":[\"unknown\"]}") }
    }
    @Test fun malformedJsonDoesNotExposeRawBookContentInUiError() {
        val excerpt="测试书籍私密原文不应进入错误提示"
        val error=assertThrows(IllegalArgumentException::class.java){Rules.parse("{\"answer\":\""+excerpt)}
        assertFalse(error.message.orEmpty().contains(excerpt))
    }
    @Test fun fullTextProgressDoesNotUseOldCompletedChunks() {
        val b=obj("analysisMode" to "direct","analysisTotal" to 1,"analysisComplete" to false,"status" to "正在阅读全文，建立书籍记忆","chunkResults" to JSONArray().put(obj("index" to 0,"text" to "旧分块")))
        val label=Rules.analysisLabel(b,true)
        assertTrue(label.contains("阅读全文"));assertFalse(label.contains("1/1"));assertFalse(label.contains("块"))
    }
    @Test fun lectureMemoryAppendsAcrossConversationsAndKeepsRevisions() {
        val b=obj()
        assertEquals(1,Rules.applyLectureUpdate(b,obj("mode" to "append","content" to "第一章讲的是家庭关系如何塑造一个人的自我认知与安全感。","reason" to "初稿")))
        assertEquals(2,Rules.applyLectureUpdate(b,obj("mode" to "append","content" to "第二章把这种关系推进到亲密关系中的投射、期待与失望。","reason" to "追问后补充")))
        assertEquals(2,b.getInt("lectureDocVersion"))
        assertTrue(Rules.lectureText(b).contains("第一章"));assertTrue(Rules.lectureText(b).contains("第二章"))
        assertEquals(1,b.getJSONArray("lectureRevisions").length())
        assertEquals("第一章讲的是家庭关系如何塑造一个人的自我认知与安全感。",b.getJSONArray("lectureRevisions").getJSONObject(0).getString("text"))
        assertEquals("追问后补充",b.getString("lectureDocReason"))
    }
    @Test fun lectureMemoryIgnoresDuplicatesShortDraftsAndMissingUpdate() {
        val b=obj("lectureDoc" to "已经写下的讲解","lectureDocVersion" to 3)
        assertEquals(0,Rules.applyLectureUpdate(b,obj("content" to "已经写下的讲解")))
        assertEquals(0,Rules.applyLectureUpdate(b,obj("content" to "太短")))
        assertEquals(0,Rules.applyLectureUpdate(b,null))
        assertEquals(3,b.getInt("lectureDocVersion"));assertEquals("已经写下的讲解",Rules.lectureText(b))
    }
    @Test fun lectureMemoryReplaceRewritesAndStaysBounded() {
        val b=obj("lectureDoc" to "旧稿","lectureDocVersion" to 1)
        assertEquals(2,Rules.applyLectureUpdate(b,obj("mode" to "replace","content" to "新稿".repeat(4000))))
        assertEquals(Rules.LECTURE_LIMIT,Rules.lectureText(b).length)
        assertEquals("旧稿",b.getJSONArray("lectureRevisions").getJSONObject(0).getString("text"))
        assertEquals("replace",b.getJSONArray("lectureRevisions").getJSONObject(0).getString("mode"))
    }
}
