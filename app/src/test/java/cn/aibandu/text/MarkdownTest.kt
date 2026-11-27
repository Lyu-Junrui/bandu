package cn.aibandu.text

import org.junit.Assert.*
import org.junit.Test

/**
 * The markdown reader for model output. The text arrives one chunk at a time, so the parser
 * has to survive a half-written line: an unclosed emphasis mark stays readable, and a
 * half-written source marker shows only the quote text that has arrived so far.
 */
class MarkdownTest {
    @Test fun inlineMarksBecomeTypographyAndPlainTextSurvives() {
        val doc=Markdown.parse("这是**重点**和`代码`以及*斜体*和~~划掉~~。")
        assertEquals("这是重点和代码以及斜体和划掉。",doc.text)
        assertTrue(doc.styles.any{it.kind==Markdown.Kind.BOLD})
        assertTrue(doc.styles.any{it.kind==Markdown.Kind.CODE})
        assertTrue(doc.styles.any{it.kind==Markdown.Kind.ITALIC})
        assertTrue(doc.styles.any{it.kind==Markdown.Kind.STRIKE})
        assertEquals("2 * 3 与 snake_case 保持原样",Markdown.parse("2 * 3 与 snake_case 保持原样").text)
    }
    @Test fun lineBlocksBecomeHeadingsListsAndQuotes() {
        val doc=Markdown.parse("## 标题\n- 第一项\n1. 第二项\n> 引用\n---")
        assertEquals("标题\n· 第一项\n1. 第二项\n引用",doc.text)
        assertEquals(Markdown.Kind.HEADING,doc.styles.first{it.kind==Markdown.Kind.HEADING}.kind)
        assertTrue(doc.styles.any{it.kind==Markdown.Kind.BULLET})
        assertTrue(doc.styles.any{it.kind==Markdown.Kind.ORDERED})
        assertTrue(doc.styles.any{it.kind==Markdown.Kind.QUOTE})
        val divided=Markdown.parse("前文\n---\n后文")
        val rule=divided.styles.single{it.kind==Markdown.Kind.RULE}
        assertEquals("\n",divided.text.substring(rule.start,rule.end))
    }
    @Test fun closedMarkerBecomesItsQuoteTextAndACitation() {
        val doc=Markdown.parse("见[[s0|知识需要反复实践]]，再谈。")
        assertEquals("见知识需要反复实践，再谈。",doc.text)
        assertEquals(1,doc.citations.size)
        assertEquals("s0",doc.citations[0].id)
        assertEquals("知识需要反复实践",doc.text.substring(doc.citations[0].start,doc.citations[0].end))
    }
    @Test fun malformedMarkerIsLeftAsWritten() {
        assertEquals("[[坏 id|引文]]",Markdown.parse("[[坏 id|引文]]").text)
        assertTrue(Markdown.parse("[[坏 id|引文]]").citations.isEmpty())
    }
    @Test fun halfWrittenMarkerShowsOnlyTheQuoteThatHasArrived() {
        val doc=Markdown.parse("作者说[[s12|知识需",true)
        assertEquals("作者说知识需",doc.text)
        assertTrue(doc.citations.isEmpty())
        // Once the reader has the whole answer, the raw punctuation is preserved instead.
        assertEquals("作者说[[s12|知识需",Markdown.parse("作者说[[s12|知识需").text)
    }
    @Test fun fencedCodeKeepsItsCharacters() {
        val doc=Markdown.parse("说明：\n```\n**不是粗体** [[s1|也不是引用]]\n```\n结束")
        assertEquals("说明：\n**不是粗体** [[s1|也不是引用]]\n结束",doc.text)
        assertTrue(doc.styles.any{it.kind==Markdown.Kind.CODE_BLOCK})
        assertTrue(doc.citations.isEmpty())
    }
}
