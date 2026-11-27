package cn.aibandu.ai

import cn.aibandu.data.obj
import org.junit.Assert.*
import org.junit.Test

class BookOverviewTest {
    @Test fun oldCompletedStatusDoesNotClaimOverviewIsReady() {
        val b=obj("analysisComplete" to true,"status" to "全书理解完成")
        assertEquals("等待生成本书总览",Rules.analysisLabel(b,true))
        assertEquals("配置接口后，开启 AI 伴读",Rules.analysisLabel(b,false))
    }
    @Test fun completedLegacyAnalysisStillNeedsAnOverview() {
        val b=obj("analysisComplete" to true,"analysisCache" to "旧内部缓存","lectureDoc" to "旧讲解")
        assertTrue(BookOverview.needsGeneration(b))
        assertEquals("",BookOverview.text(b))
    }
    @Test fun firstValidResultLocksWithoutChangingOldData() {
        val b=obj("memory" to "旧记忆","knowledgeVersion" to 3)
        assertTrue(BookOverview.save(b,"  固定总览  "))
        val original=b.getJSONObject("bookOverview").toString()
        assertFalse(BookOverview.save(b,"另一个结果"))
        assertEquals(original,b.getJSONObject("bookOverview").toString())
        assertEquals("固定总览",BookOverview.text(b))
        assertFalse(BookOverview.needsGeneration(b))
        assertEquals("旧记忆",b.getString("memory"))
        assertEquals(3,b.getInt("knowledgeVersion"))
    }
    @Test fun emptyResultDoesNotPreventRetry() {
        val b=obj()
        assertThrows(IllegalArgumentException::class.java){BookOverview.save(b," \n ")}
        assertTrue(BookOverview.needsGeneration(b))
        assertFalse(b.has("bookOverview"))
        assertTrue(BookOverview.save(b,"成功总览"))
    }
}
