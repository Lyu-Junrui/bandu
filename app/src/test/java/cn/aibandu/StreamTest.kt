package cn.aibandu
import org.junit.Assert.*
import org.junit.Test
class StreamTest {
    @Test fun completeRequiresStopNotOnlyEof() {
        assertThrows(IllegalArgumentException::class.java) { StreamDecoder.decode(sequenceOf("data: {\"choices\":[{\"delta\":{\"content\":\"半句\"}}]}","")) {} }
    }
    @Test fun decodesDeltaAndStops() {
        val data=sequenceOf("data: {\"choices\":[{\"delta\":{\"content\":\"你好\"}}]}","", "data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"stop\"}]}","", "data: [DONE]","")
        assertEquals("你好",StreamDecoder.decode(data) {})
    }
    @Test fun refusesLengthTruncationAndTellsUserToShorten() {
        val e=assertThrows(IllegalArgumentException::class.java) { StreamDecoder.decode(sequenceOf("data: {\"choices\":[{\"delta\":{\"content\":\"片段\"},\"finish_reason\":\"length\"}]}","")) {} }
        assertTrue("Truncation must explain how to recover",e.message!!.contains("输出上限") && e.message!!.contains("写短"))
    }
    @Test fun ignoresNullContentDuringReasoning() {
        val deltas=mutableListOf<String>()
        val lines=sequenceOf("data: {\"choices\":[{\"delta\":{\"content\":null,\"reasoning_content\":\"思考\"}}]}","",
            "data: {\"choices\":[{\"delta\":{\"content\":\"正文\"}}]}","",
            "data: {\"choices\":[{\"delta\":{\"content\":null},\"finish_reason\":\"stop\"}]}","")
        assertEquals("正文",StreamDecoder.decode(lines,onDelta={deltas.add(it)}))
        assertEquals(listOf("正文"),deltas)
    }
    @Test fun rejectsReasoningOnlyStream() {
        assertThrows(IllegalArgumentException::class.java) { StreamDecoder.decode(sequenceOf("data: {\"choices\":[{\"delta\":{\"content\":null},\"finish_reason\":\"stop\"}]}","")) }
    }
}
