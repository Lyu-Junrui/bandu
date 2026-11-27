package cn.aibandu.speech

import cn.aibandu.data.obj
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SpeechTest {
    private fun book(vararg texts:String)=obj("segments" to JSONArray().apply{texts.forEachIndexed{i,t->put(obj("id" to "s$i","text" to t))}})
    @Test fun bookStartsAtExactUtf16PositionAndContinuesAcrossParagraphs() {
        val d=SpeechContent.book(book("前文😀后文。","", "下一章。"),obj("segment" to "s0","offset" to 4))
        assertEquals("后文。",d.chunk(0).text);assertEquals(4,d.chunk(0).offset)
        assertEquals("下一章。",d.chunk(1).text);assertEquals("s2",d.chunk(1).segment)
    }
    @Test fun longParagraphSplitsWithoutLosingTextOrBreakingSurrogates() {
        val t="正文😀，".repeat(400)
        val d=SpeechContent.book(book(t),null)
        assertEquals(t,(0 until d.size).joinToString(""){d.chunk(it).text})
        for(i in 0 until d.size){val c=d.chunk(i);assertTrue(c.text.length<=300);assertFalse(c.text.last().isHighSurrogate());assertEquals(c.text,t.substring(c.offset,c.offset+c.text.length))}
    }
    @Test fun plainBookRetainsLiteralMarkdown() {
        assertEquals("# 标题 *正文*",SpeechContent.book(book("# 标题 *正文*"),null).chunk(0).text)
    }
    @Test fun answersSpeakReadableQuotesAndLabelsWithoutUrls() {
        val d=SpeechContent.answer("# 标题\n**重点**和[[s1|原句]]。见[资料](https://example.com)。")
        val text=(0 until d.size).joinToString(""){d.chunk(it).text}
        assertTrue(text.contains("标题"));assertTrue(text.contains("重点和原句"));assertTrue(text.contains("资料"))
        assertFalse(text.contains("https"));assertFalse(text.contains("[["));assertFalse(text.contains("**"))
    }
    @Test fun emptyInputHasNoChunksAndInvalidOffsetClamps() {
        assertEquals(0,SpeechContent.answer("  ").size)
        assertEquals("😀内容",SpeechContent.book(book("😀内容"),obj("segment" to "s0","offset" to 1)).chunk(0).text)
        assertEquals("后段",SpeechContent.book(book("前段","后段"),obj("segment" to "s0","offset" to 999)).chunk(0).text)
    }
    @Test fun sentenceStartUsesSelectedParagraphAndPrecedingPunctuation() {
        val b=book("第一句。第二句继续。第三句。","本段第一句。后一句。")
        val position=SpeechContent.sentencePosition(b,obj("segment" to "s0","offset" to 6))
        assertEquals(4,position.getInt("offset"))
        assertEquals("第二句继续。第三句。",SpeechContent.book(b,position).chunk(0).text)
        assertEquals(0,SpeechContent.sentencePosition(b,obj("segment" to "s1","offset" to 2)).getInt("offset"))
    }
    @Test fun sentenceStartHandlesQuotesAndUtf16Selection() {
        val b=book("前句。”  😀后句。")
        val p=SpeechContent.sentencePosition(b,obj("segment" to "s0","offset" to 9))
        assertEquals(6,p.getInt("offset"))
        assertTrue(SpeechContent.book(b,p).chunk(0).text.startsWith("😀"))
    }
    @Test fun defaultsAndOfficialRequestAreIndependentFromChatSettings() {
        val c=SpeechSettings.from(obj("baseUrl" to "https://chat.invalid","encryptedKey" to "chat"))
        assertEquals("aliyun",c.engine);assertEquals("cosyvoice-v3-plus",c.model);assertEquals("longanyang",c.voice);assertEquals("",c.encryptedKey)
        val configured=c.copy(workspace="test-space",rate=1.25f)
        assertEquals("https://test-space.cn-beijing.maas.aliyuncs.com/api/v1/services/audio/tts/SpeechSynthesizer",configured.endpoint())
        val request=AliyunSpeech.request(configured,"原文")
        assertEquals("cosyvoice-v3-plus",request.getString("model"))
        val input=request.getJSONObject("input");assertEquals("原文",input.getString("text"));assertEquals("mp3",input.getString("format"));assertEquals(1.25,input.getDouble("rate"),0.001)
    }
    @Test fun resultUrlUpgradesOfficialHttpAndRejectsCredentials() {
        fun response(url:String)=obj("output" to obj("audio" to obj("url" to url)))
        assertEquals("https://dashscope-result-bj.oss-cn-beijing.aliyuncs.com/a.mp3",AliyunSpeech.audioUrl(response("http://dashscope-result-bj.oss-cn-beijing.aliyuncs.com/a.mp3")).toString())
        for(url in listOf("http://evil.invalid/a","https://secret@evil.invalid/a","file:///tmp/a")) {
            try{AliyunSpeech.audioUrl(response(url));fail(url)}catch(_:IllegalArgumentException){}
        }
    }
    @Test fun rejectsInvalidSettingsAndErrorResponses() {
        for(c in listOf(SpeechSettings.from(JSONObject()).copy(rate=Float.NaN),SpeechSettings.from(JSONObject()).copy(workspace="evil/path"))) {
            try{c.validate();fail("Invalid settings accepted")}catch(_:IllegalArgumentException){}
        }
        try{AliyunSpeech.audioUrl(obj("code" to "InvalidApiKey","message" to "sensitive"));fail()}catch(e:IllegalArgumentException){assertFalse(e.message.orEmpty().contains("sensitive"))}
    }
}
