package cn.aibandu.notes

import android.graphics.Typeface
import android.text.Spannable
import android.text.Spanned
import android.text.style.*
import cn.aibandu.data.obj
import cn.aibandu.data.objects
import org.json.JSONArray

/** Persist only document styles, never selection, composing or framework watcher spans. */
object NoteFormatting {
    fun encode(text: Spanned, density: Float): JSONArray = JSONArray().apply {
        text.getSpans(0, text.length, Any::class.java).forEach { storedSpan ->
            if (text.getSpanFlags(storedSpan) and Spanned.SPAN_COMPOSING != 0) return@forEach
            val span = if (storedSpan is CharacterStyle) storedSpan.underlying else storedSpan
            val kind: String
            val value: Any
            when (span) {
                is StyleSpan -> { kind = "style"; value = span.style }
                is RelativeSizeSpan -> { kind = "size"; value = span.sizeChange }
                is UnderlineSpan -> { kind = "underline"; value = 0 }
                is StrikethroughSpan -> { kind = "strike"; value = 0 }
                is ForegroundColorSpan -> { kind = "color"; value = span.foregroundColor }
                is BackgroundColorSpan -> { kind = "background"; value = span.backgroundColor }
                is TypefaceSpan -> { kind = "font"; value = span.family ?: "sans-serif" }
                is LeadingMarginSpan.Standard -> {
                    put(obj("kind" to "margin", "start" to text.getSpanStart(span), "end" to text.getSpanEnd(span),
                        "first" to span.getLeadingMargin(true) / density, "rest" to span.getLeadingMargin(false) / density))
                    return@forEach
                }
                else -> return@forEach
            }
            val start = text.getSpanStart(storedSpan)
            val end = text.getSpanEnd(storedSpan)
            if (end > start) put(obj("kind" to kind, "start" to start, "end" to end, "value" to value))
        }
    }

    fun restore(text: Spannable, styles: JSONArray, density: Float) {
        styles.objects().forEach { style ->
            val start = style.optInt("start").coerceIn(0, text.length)
            val end = style.optInt("end").coerceIn(start, text.length)
            if (start == end) return@forEach
            val span = when (style.optString("kind")) {
                "style" -> StyleSpan(style.optInt("value", Typeface.NORMAL))
                "size" -> RelativeSizeSpan(style.optDouble("value", 1.0).toFloat().coerceIn(.7f, 2f))
                "underline" -> UnderlineSpan()
                "strike" -> StrikethroughSpan()
                "color" -> ForegroundColorSpan(style.optInt("value"))
                "background" -> BackgroundColorSpan(style.optInt("value"))
                "font" -> TypefaceSpan(style.optString("value"))
                "margin" -> LeadingMarginSpan.Standard((style.optDouble("first") * density).toInt(),
                    (style.optDouble("rest") * density).toInt())
                else -> return@forEach
            }
            text.setSpan(span, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }
}
