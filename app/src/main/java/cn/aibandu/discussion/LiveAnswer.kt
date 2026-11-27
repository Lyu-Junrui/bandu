package cn.aibandu.discussion

import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.CharacterStyle
import android.widget.TextView
import cn.aibandu.content.BookIndex
import cn.aibandu.text.AnswerText
import cn.aibandu.text.CitationMovementMethod
import cn.aibandu.text.CitationUnderline
import cn.aibandu.text.Citations
import cn.aibandu.ui.UiKit
import org.json.JSONArray
import java.util.concurrent.atomic.AtomicBoolean

/**
 * One answer bubble that fills in while the model writes.
 *
 * Three things matter here. Chunks arrive on the network thread, so updates are coalesced
 * onto a fixed cadence instead of re-laying out the paragraph for every token. The raw text
 * is markdown and carries `[[片段ID|逐字原文]]` markers, so it is rendered as typography with
 * working source links — while the answer is still being written, not only after it is
 * complete. And a caret marks that the answer is still coming; it blinks by changing a span's
 * colour and invalidating, never by setting the text again, so nothing reflows.
 */
class LiveAnswer(
    private val view: TextView,
    private val index: BookIndex,
    private val density: Float,
    private val onQuote: (Citations.Link) -> Unit,
    private val onFrame: () -> Unit = {},
    private val typography: AnswerText.Typography = AnswerText.Typography.DEFAULT
) {
    private val handler=Handler(Looper.getMainLooper())
    private val scheduled=AtomicBoolean(false)
    @Volatile private var raw=""
    @Volatile private var stopped=false
    private var caret: Caret?=null

    private val tick=Runnable { scheduled.set(false);if(!stopped)render() }
    private val blink=object:Runnable {
        override fun run(){
            if(stopped)return
            caret?.let { it.on=!it.on;view.invalidate() }
            handler.postDelayed(this,540)
        }
    }

    init {
        view.movementMethod=CitationMovementMethod()
        view.overlay.add(CitationUnderline(view))
    }

    fun start(){ handler.removeCallbacks(blink);handler.postDelayed(blink,540) }

    /** The model sends the whole answer so far, so it replaces rather than appends. Safe on any thread. */
    fun update(text:String){
        if(stopped || raw==text)return
        raw=text
        if(scheduled.compareAndSet(false,true))handler.postDelayed(tick,CADENCE)
    }

    /** The answer is complete: render it once, with verified citations and no caret. */
    fun finish(text:String,citations:JSONArray?){
        stop()
        view.setText(AnswerText.render(index,text,citations,false,density,typography,onQuote).text,TextView.BufferType.SPANNABLE)
    }

    fun stop(){
        stopped=true
        handler.removeCallbacks(blink)
        handler.removeCallbacks(tick)
        scheduled.set(false)
    }

    private fun render(){
        if(stopped)return
        val out=AnswerText.render(index,raw,null,true,density,typography,onQuote)
        val builder=SpannableStringBuilder(out.text)
        val at=builder.length
        builder.append('▍')
        val mark=Caret()
        builder.setSpan(mark,at,builder.length,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        caret=mark
        view.setText(builder,TextView.BufferType.SPANNABLE)
        onFrame()
    }

    private class Caret:CharacterStyle() {
        var on=true
        override fun updateDrawState(ds:android.text.TextPaint){ ds.color=if(on)UiKit.GREEN else Color.TRANSPARENT }
    }

    companion object { private const val CADENCE=50L }
}
