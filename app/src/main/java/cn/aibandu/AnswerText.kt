package cn.aibandu

import android.graphics.Typeface
import android.graphics.Canvas
import android.graphics.Paint
import android.text.SpannableString
import android.text.Spanned
import android.text.TextPaint
import android.text.style.BackgroundColorSpan
import android.text.style.ClickableSpan
import android.text.style.ForegroundColorSpan
import android.text.style.LeadingMarginSpan
import android.text.style.LineBackgroundSpan
import android.text.style.LineHeightSpan
import android.text.style.ReplacementSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.view.View
import org.json.JSONArray
import kotlin.math.roundToInt

/**
 * Renders one answer as styled text.
 *
 * Markdown becomes typography instead of punctuation noise, and every source the answer carries
 * becomes a clickable link — including markers that close while the answer is still being
 * written. While the answer is streaming, only the markers it has finished are linked; the
 * stored citations and the quoted-phrase fallback are resolved once, when it is complete.
 */
object AnswerText {
    enum class Typography { DEFAULT, CHAT }
    class Rendered(val text:SpannableString,val links:List<Citations.Link>)

    /**
     * @param raw the answer text, possibly still incomplete while streaming
     * @param rawCitations verified citations stored with a finished message
     * @param streaming when true, the answer is still arriving
     */
    fun render(index:BookIndex,raw:String,rawCitations:JSONArray?,streaming:Boolean,density:Float,
        typography:Typography=Typography.DEFAULT,onQuote:(Citations.Link)->Unit={}):Rendered {
        fun dp(value:Int)=(value*density).toInt()
        val doc=Markdown.parse(raw,streaming)
        val out=SpannableString(doc.text)
        doc.styles.forEach { style ->
            val start=style.start.coerceIn(0,out.length);val end=style.end.coerceIn(start,out.length)
            if(end<=start)return@forEach
            val flag=Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            when(style.kind) {
                Markdown.Kind.BOLD -> out.setSpan(StyleSpan(Typeface.BOLD),start,end,flag)
                Markdown.Kind.ITALIC -> out.setSpan(StyleSpan(Typeface.ITALIC),start,end,flag)
                Markdown.Kind.STRIKE -> out.setSpan(StrikethroughSpan(),start,end,flag)
                Markdown.Kind.CODE -> {
                    out.setSpan(TypefaceSpan("monospace"),start,end,flag)
                    out.setSpan(BackgroundColorSpan(0xFFF0F2ED.toInt()),start,end,flag)
                }
                Markdown.Kind.CODE_BLOCK -> {
                    out.setSpan(TypefaceSpan("monospace"),start,end,flag)
                    out.setSpan(BackgroundColorSpan(0xFFF3F5F1.toInt()),start,end,flag)
                    out.setSpan(RelativeSizeSpan(0.92f),start,end,flag)
                }
                Markdown.Kind.HEADING -> {
                    val size = if(typography==Typography.CHAT) {
                        when(style.level){1->1.4f;2->1.3f;else->1.12f}
                    } else {
                        out.setSpan(StyleSpan(Typeface.BOLD),start,end,flag)
                        when(style.level){1->1.22f;2->1.14f;else->1.06f}
                    }
                    out.setSpan(RelativeSizeSpan(size),start,end,flag)
                    if(typography==Typography.CHAT)
                        out.setSpan(HeadingHeight(maxOf(UiKit.CHAT_LINE_HEIGHT,size*1.28f)),start,end,flag)
                }
                Markdown.Kind.QUOTE -> {
                    out.setSpan(ForegroundColorSpan(UiKit.MUTED),start,end,flag)
                    out.setSpan(BackgroundColorSpan(0xFFF4F6F2.toInt()),start,end,flag)
                }
                Markdown.Kind.BULLET -> {
                    out.setSpan(LeadingMarginSpan.Standard(dp(16),if(typography==Typography.CHAT)dp(38) else 0),start,end,flag)
                    if(typography==Typography.CHAT)out.setSpan(BulletMarker(dp(22),3.5f*density),start,minOf(start+2,end),flag)
                }
                Markdown.Kind.ORDERED -> out.setSpan(LeadingMarginSpan.Standard(dp(16),0),start,end,flag)
                Markdown.Kind.RULE -> if(typography==Typography.CHAT) {
                    out.setSpan(LineBackgroundSpan { canvas,paint,left,right,top,_,bottom,_,_,_,_ ->
                        val oldColor=paint.color
                        val oldWidth=paint.strokeWidth
                        paint.color=UiKit.CHAT_DIVIDER
                        paint.strokeWidth=density.coerceAtLeast(1f)
                        val y=(top+bottom)/2f
                        canvas.drawLine(left.toFloat(),y,right.toFloat(),y,paint)
                        paint.color=oldColor;paint.strokeWidth=oldWidth
                    },start,end,flag)
                }
            }
        }
        if(typography==Typography.CHAT) {
            val listStarts=doc.styles.filter{it.kind==Markdown.Kind.BULLET}.map{it.start}.toSet()
            doc.text.forEachIndexed { offset,char ->
                if(char=='\n' && offset>0 && doc.text[offset-1]=='\n')
                    out.setSpan(ParagraphGap(if(offset+1 in listStarts).6f else .9f),offset,offset+1,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        val refs=if(streaming)emptyList() else Citations.collect(index,raw,rawCitations,emptyList())
        val links=Citations.links(index,doc.text,doc.citations,refs)
        links.forEach { link ->
            out.setSpan(object:ClickableSpan() {
                override fun onClick(widget:View){onQuote(link)}
                override fun updateDrawState(ds:android.text.TextPaint){ds.isUnderlineText=false}
            },link.start,link.end,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return Rendered(out,links)
    }

    private fun metricsHeight(paint:TextPaint,multiplier:Float):Int {
        val metrics=paint.fontMetricsInt
        val extra=(paint.textSize*UiKit.CHAT_LINE_HEIGHT).roundToInt()-metrics.descent+metrics.ascent
        return ((paint.textSize*multiplier).roundToInt()-extra).coerceAtLeast(1)
    }

    private class ParagraphGap(private val multiplier:Float) : LineHeightSpan.WithDensity {
        override fun chooseHeight(text:CharSequence,start:Int,end:Int,spanstartv:Int,v:Int,fm:Paint.FontMetricsInt) {
            fm.ascent=-( (fm.descent-fm.ascent)*.45f ).roundToInt().coerceAtLeast(1)
            fm.descent=0;fm.top=fm.ascent;fm.bottom=0
        }
        override fun chooseHeight(text:CharSequence,start:Int,end:Int,spanstartv:Int,v:Int,fm:Paint.FontMetricsInt,paint:TextPaint) {
            val height=metricsHeight(paint,multiplier)
            fm.ascent=-height;fm.descent=0;fm.top=fm.ascent;fm.bottom=0
        }
    }

    private class HeadingHeight(private val multiplier:Float) : LineHeightSpan.WithDensity {
        override fun chooseHeight(text:CharSequence,start:Int,end:Int,spanstartv:Int,v:Int,fm:Paint.FontMetricsInt) = Unit
        override fun chooseHeight(text:CharSequence,start:Int,end:Int,spanstartv:Int,v:Int,fm:Paint.FontMetricsInt,paint:TextPaint) {
            // Keep a trailing streamed heading's descenders inside its TextView.
            if(end>=text.length)return
            fm.descent=fm.ascent+metricsHeight(paint,multiplier)
            fm.top=fm.ascent;fm.bottom=fm.descent
        }
    }

    private class BulletMarker(private val width:Int,private val radius:Float) : ReplacementSpan() {
        override fun getSize(paint:Paint,text:CharSequence,start:Int,end:Int,fm:Paint.FontMetricsInt?)=width
        override fun draw(canvas:Canvas,text:CharSequence,start:Int,end:Int,x:Float,top:Int,y:Int,bottom:Int,paint:Paint) {
            canvas.drawCircle(x+radius,y-paint.textSize*.42f,radius,paint)
        }
    }
}
