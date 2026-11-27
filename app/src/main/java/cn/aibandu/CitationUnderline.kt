package cn.aibandu

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.text.Spanned
import android.text.style.ClickableSpan
import android.widget.TextView

/** Draws source-link underlines using the actual shaped, wrapped text geometry. */
class CitationUnderline(private val view: TextView) : Drawable() {
    private val density = view.resources.displayMetrics.density
    private val selection = Path()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = UiKit.MUTED
        style = Paint.Style.STROKE
        strokeWidth = density
        pathEffect = DashPathEffect(floatArrayOf(2f * density, 3f * density), 0f)
    }

    override fun draw(canvas: Canvas) {
        val text = view.text as? Spanned ?: return
        val layout = view.layout ?: return
        val save = canvas.save()
        canvas.translate(
            (view.compoundPaddingLeft - view.scrollX).toFloat(),
            (view.baseline - layout.getLineBaseline(0) - view.scrollY).toFloat()
        )
        text.getSpans(0, text.length, ClickableSpan::class.java).forEach { link ->
            val start = text.getSpanStart(link)
            val end = text.getSpanEnd(link)
            if (start < end) {
                selection.reset()
                layout.getSelectionPath(start, end, selection)
                val clipped = canvas.save()
                canvas.clipPath(selection)
                for (line in layout.getLineForOffset(start)..layout.getLineForOffset(end - 1)) {
                    val y = layout.getLineBaseline(line) + 4f * density
                    canvas.drawLine(layout.getLineLeft(line), y, layout.getLineRight(line), y, paint)
                }
                canvas.restoreToCount(clipped)
            }
        }
        canvas.restoreToCount(save)
    }

    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
    @Deprecated("Drawable opacity is unused on modern Android")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
