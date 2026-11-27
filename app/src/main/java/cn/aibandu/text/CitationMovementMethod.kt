package cn.aibandu.text

import android.text.Spannable
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.TextView
import kotlin.math.abs

/** Source links activate on a tap without selecting the span while a finger is down. */
class CitationMovementMethod : LinkMovementMethod() {
    private var downLink: ClickableSpan? = null
    private var downX = 0f
    private var downY = 0f

    override fun onTouchEvent(widget: TextView, buffer: Spannable, event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                downLink = linkAt(widget, buffer, event)
            }
            MotionEvent.ACTION_MOVE -> {
                val slop = ViewConfiguration.get(widget.context).scaledTouchSlop
                if (abs(event.x - downX) > slop || abs(event.y - downY) > slop) downLink = null
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> downLink = null
            MotionEvent.ACTION_UP -> {
                val link = downLink
                downLink = null
                val slop = ViewConfiguration.get(widget.context).scaledTouchSlop
                if (link != null && link === linkAt(widget, buffer, event) &&
                    abs(event.x - downX) <= slop && abs(event.y - downY) <= slop &&
                    event.eventTime - event.downTime < ViewConfiguration.getLongPressTimeout()) {
                    link.onClick(widget)
                    return true
                }
            }
        }
        // TextView keeps its normal long-press text selection and the parent owns scrolling.
        return false
    }

    private fun linkAt(widget: TextView, buffer: Spannable, event: MotionEvent): ClickableSpan? {
        val layout = widget.layout ?: return null
        val x = event.x - widget.totalPaddingLeft + widget.scrollX
        val y = event.y - widget.totalPaddingTop + widget.scrollY
        if (y < 0 || y >= layout.height) return null
        val line = layout.getLineForVertical(y.toInt())
        if (x < layout.getLineLeft(line) || x > layout.getLineRight(line)) return null
        val offset = layout.getOffsetForHorizontal(line, x)
        return buffer.getSpans(offset, offset, ClickableSpan::class.java)
            .firstOrNull { offset >= buffer.getSpanStart(it) && offset < buffer.getSpanEnd(it) }
    }
}
