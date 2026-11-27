package cn.aibandu.ai
import cn.aibandu.data.obj
import cn.aibandu.data.objects
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test
class WholeBookTest {
    @Test fun everySourceAndTailArePreservedWithoutAgentFields() {
        val a="开头"+"完整正文".repeat(12000);val b="结尾😀与真实总结"
        val book=obj("segments" to JSONArray().put(obj("id" to "s0","text" to a)).put(obj("id" to "s1","text" to b)),"wholeBookAgentCache" to obj("old" to obj("answer" to "旧摘要不得代替原文")))
        val result=FullBookContext.create(book)
        assertEquals("direct",result.getString("contentMode"));assertFalse(result.getBoolean("sourcesMayBePartial"))
        assertEquals(a+b,result.getJSONArray("sources").objects().joinToString(""){it.getString("text")})
        assertFalse(result.has("agentReports"));assertFalse(result.toString().contains("旧摘要不得代替原文"))
    }
    @Test fun fullTextLargerThanOldThirtyPercentStillFitsOneRequest() {
        val cfg=obj("budget" to "16000")
        val result=FullBookContext.create(obj("segments" to JSONArray().put(obj("id" to "s0","text" to "文".repeat(8000)))))
        assertTrue(TokenBudget.estimate(result.toString())>4800)
        TokenBudget.requireFits(cfg,"只输出JSON",result.toString())
        assertEquals(8000,result.getJSONArray("sources").getJSONObject(0).getString("text").length)
    }
    @Test fun oversizeBookFailsInsteadOfTruncating() {
        val cfg=obj("budget" to "8192")
        val result=FullBookContext.create(obj("segments" to JSONArray().put(obj("id" to "s0","text" to "文".repeat(16000)))))
        assertThrows(IllegalArgumentException::class.java){TokenBudget.requireFits(cfg,"系统",result.toString())}
        assertEquals(16000,result.getJSONArray("sources").getJSONObject(0).getString("text").length)
    }
    @Test fun unlimitedBudgetStillAcceptsLargeNumbers() {
        assertEquals("999999999999999999999999",TokenBudget.value(obj("budget" to "999999999999999999999999")).toString())
    }
}
