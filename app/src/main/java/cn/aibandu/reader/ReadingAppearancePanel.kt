package cn.aibandu.reader

import android.app.Activity
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.*
import cn.aibandu.ui.Action
import cn.aibandu.ui.AppSheet
import cn.aibandu.ui.SheetAction
import cn.aibandu.ui.UiKit
import kotlin.math.roundToInt

/** In-reader controls share the existing page, with native slider and button semantics. */
@SuppressLint("ViewConstructor") // Constructed with the reader's preference callback, never inflated from XML.
class ReadingAppearancePanel(
    private val activity: Activity,
    private val onChange: (ReadingPreferences) -> Unit
) : ScrollView(activity) {
    private val ui = UiKit(activity)
    private val scale = (resources.configuration.screenWidthDp / 421.333f).coerceAtMost(1f)
    private val verticalScale = scale * resources.configuration.fontScale.coerceAtLeast(1f)
    private var value = ReadingPreferences()
    private val fontPage = FrameLayout(activity)
    private val lightPage = FrameLayout(activity)
    private val pages = FrameLayout(activity)
    private val sliders = mutableListOf<AppearanceSlider>()
    private val labels = mutableListOf<TextView>()
    private val swatches = mutableListOf<Pair<Button, String>>()
    private val textures = mutableListOf<Pair<Button, String>>()
    private val font = slider("阅读字号，14到34", 20, "A", "A", true) { save(value.copy(fontSize = it + 14)) }
    private val margin = slider("页边距，12到36", 24, "小", "大") { save(value.copy(margin = it + 12)) }
    private val line = slider("阅读行距", 8, "紧", "松") { save(value.copy(lineHeight = (it + 14) / 10.0)) }
    private val brightness = slider("阅读亮度", 95, "☼", "") { save(value.copy(brightness = (it + 5) / 100f)) }

    init {
        isFillViewport = false
        isVerticalScrollBarEnabled = false
        defaultFocusHighlightEnabled = false
        clipChildren = false
        pages.addView(fontPage, FrameLayout.LayoutParams(-1, y(271)))
        pages.addView(lightPage, FrameLayout.LayoutParams(-1, y(271)))
        addView(pages)
        place(fontPage, font, 58)
        val spacing = LinearLayout(activity)
        spacing.addView(margin, LinearLayout.LayoutParams(0, ui.dp(48), 1f))
        spacing.addView(Space(activity), LinearLayout.LayoutParams(x(24), 1))
        spacing.addView(line, LinearLayout.LayoutParams(0, ui.dp(48), 1f))
        place(fontPage, spacing, 143)
        val options = LinearLayout(activity)
        fun option(title: String, action: () -> Unit) {
            val button = ui.button("$title ›", Action.TEXT, action = action).apply {
                contentDescription = title
                textSize = 15f * scale
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setPadding(0, 0, 0, 0)
                setSingleLine()
                labels.add(this)
            }
            if (options.childCount > 0) options.addView(Space(activity), LinearLayout.LayoutParams(x(12), 1))
            options.addView(button, LinearLayout.LayoutParams(0, ui.dp(48), 1f))
        }
        option("字体样式") { choose("字体样式", listOf("系统黑体", "书页宋体"), if (value.fontFamily == "sans") 0 else 1) { save(value.copy(fontFamily = if (it == 0) "sans" else "serif")) } }
        option("首行缩进") { choose("首行缩进", listOf("不缩进", "缩进两字"), if (value.firstLineIndent) 1 else 0) { save(value.copy(firstLineIndent = it == 1)) } }
        option("翻页方式") { choose("翻页方式", listOf("滑动翻页", "无动画翻页"), if (value.pageTurn == "slide") 0 else 1) { save(value.copy(pageTurn = if (it == 0) "slide" else "instant")) } }
        place(fontPage, options, 227)
        place(lightPage, brightness, 58)
        heading("颜色", 101)
        val colors = LinearLayout(activity)
        listOf("white" to "白色", "paper" to "暖纸", "green" to "浅绿", "night" to "夜间").forEach { (id, title) ->
            val button = ui.button(if (id == "night") "☾" else "", Action.TEXT) { save(value.copy(theme = id)) }.apply {
                contentDescription = "颜色主题$title"
                defaultFocusHighlightEnabled = true
                setPadding(0, 0, 0, 0)
                textSize = 27f * scale
            }
            if (colors.childCount > 0) colors.addView(Space(activity), LinearLayout.LayoutParams(x(12), 1))
            colors.addView(button, LinearLayout.LayoutParams(0, ui.dp(48), 1f))
            swatches.add(button to id)
        }
        place(lightPage, colors, 143)
        heading("背景", 187)
        val backgrounds = LinearLayout(activity)
        listOf("none" to "无", "paper" to "纸纹", "mist" to "雾白", "beach" to "海滩", "blue" to "蓝色").forEach { (id, title) ->
            val button = ui.button("", Action.TEXT) { save(value.copy(background = id)) }.apply {
                contentDescription = "阅读背景$title"
                defaultFocusHighlightEnabled = true
                setPadding(0, 0, 0, 0)
            }
            if (backgrounds.childCount > 0) backgrounds.addView(Space(activity), LinearLayout.LayoutParams(x(12), 1))
            backgrounds.addView(button, LinearLayout.LayoutParams(0, ui.dp(48), 1f))
            textures.add(button to id)
        }
        place(lightPage, backgrounds, 227)
        visibility = View.GONE
    }

    private fun x(points: Int) = (ui.dp(points) * scale).roundToInt()
    private fun y(points: Int) = (ui.dp(points) * verticalScale).roundToInt()
    private fun insetSurface(drawable: android.graphics.drawable.Drawable): android.graphics.drawable.Drawable {
        val inset = ((ui.dp(48) - x(42)) / 2).coerceAtLeast(0)
        return android.graphics.drawable.InsetDrawable(drawable, 0, inset, 0, inset)
    }
    private fun place(parent: FrameLayout, child: View, center: Int) {
        parent.addView(child, FrameLayout.LayoutParams(-1, ui.dp(48)).apply {
            leftMargin = x(24)
            rightMargin = x(24)
            topMargin = y(center) - ui.dp(24)
        })
    }
    private fun heading(title: String, top: Int) {
        val label = ui.text(title, 13f * scale).apply {
            includeFontPadding = false
            setPadding(0, 0, 0, 0)
            labels.add(this)
        }
        lightPage.addView(label, FrameLayout.LayoutParams(-2, -2).apply { leftMargin = x(28); topMargin = y(top) })
    }
    private fun slider(description: String, maximum: Int, left: String, right: String, number: Boolean = false, changed: (Int) -> Unit): AppearanceSlider =
        AppearanceSlider(activity, scale, left, right, number).apply {
            contentDescription = description
            max = maximum
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) { if (fromUser) changed(progress) }
                override fun onStartTrackingTouch(bar: SeekBar?) {}
                override fun onStopTrackingTouch(bar: SeekBar?) {}
            })
            sliders.add(this)
        }
    private fun save(next: ReadingPreferences) { value = next; onChange(next) }
    private fun choose(title: String, items: List<String>, selected: Int, action: (Int) -> Unit) {
        AppSheet(activity, title, colors = if (value.theme == "night") value.colors else null)
            .options(items.mapIndexed { index, item -> SheetAction(item, icon = if (index == selected) "check-circle" else "font") { action(index) } }).show()
    }
    fun showPage(page: String) {
        fontPage.visibility = if (page == "font") View.VISIBLE else View.GONE
        lightPage.visibility = if (page == "brightness") View.VISIBLE else View.GONE
        contentDescription = if (page == "font") "字体面板" else "亮度面板"
        visibility = View.VISIBLE
        scrollTo(0, 0)
    }
    fun applyPreferences(preferences: ReadingPreferences) {
        value = preferences
        val night = value.theme == "night"
        val ink = if (night) value.colors.inkInt else UiKit.READER_PROGRESS_INK
        val muted = if (night) value.colors.mutedInt else UiKit.READER_PROGRESS_MUTED
        font.progress = value.fontSize - 14
        margin.progress = value.margin - 12
        line.progress = (value.lineHeight * 10).roundToInt() - 14
        brightness.progress = if (value.brightness < 0) systemBrightness() else (value.brightness * 100).roundToInt() - 5
        font.thumbText = value.fontSize.toString()
        margin.thumbText = "边距"
        line.thumbText = "行距"
        sliders.forEach { it.applyColors(value, ink) }
        labels.forEach { label ->
            label.setTextColor(if (label is Button) ink else muted)
            if (label is Button) label.background = insetSurface(ui.controlBackground(if (night) value.colors.surfaceInt else UiKit.READER_PROGRESS_TRACK, 24, frosted = false))
        }
        swatches.forEach { (button, theme) ->
            val selected = value.theme == theme
            button.isSelected = selected
            button.setTextColor(UiKit.CONTENTS_BLUE)
            if (theme == "night") ui.styleIconButton(button, "moon-filled", UiKit.CONTENTS_BLUE, (22 * scale).roundToInt())
            val fill = if (theme == "white") Color.WHITE else value.copy(theme = theme).colors.backgroundInt
            val surface = GradientDrawable().apply {
                setColor(fill)
                cornerRadius = x(12).toFloat()
                if (selected) setStroke(ui.dp(2), UiKit.CONTENTS_BLUE)
            }
            button.background = insetSurface(android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x18000000), surface, null))
        }
        textures.forEach { (button, texture) ->
            button.isSelected = value.background == texture
            button.background = BackgroundPreview(texture, value.background == texture, scale, if (night) value.colors.backgroundInt else Color.WHITE, resources.displayMetrics.density)
        }
        setBackgroundColor(if (night) value.colors.backgroundInt else Color.WHITE)
    }
    private fun systemBrightness(): Int = runCatching {
        android.provider.Settings.System.getInt(activity.contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS) * 100 / 255 - 5
    }.getOrDefault(45).coerceIn(0, 95)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val cap = (resources.displayMetrics.heightPixels * .48f).roundToInt()
        super.onMeasure(widthMeasureSpec, View.MeasureSpec.makeMeasureSpec(minOf(y(271), cap), View.MeasureSpec.EXACTLY))
    }
}

/** Keeps Android's touch, keyboard and accessibility range handling. */
@SuppressLint("ViewConstructor") // Slider labels and reference scale are supplied by the owning panel.
private class AppearanceSlider(context: Context, private val scale: Float, private val left: String, private val right: String, private val number: Boolean) : SeekBar(context) {
    private val ui = UiKit(context)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private var ink = UiKit.READER_PROGRESS_INK
    private var track = UiKit.READER_PROGRESS_TRACK
    private var fill = UiKit.READER_PROGRESS_READ
    private var thumbFill = Color.WHITE
    var thumbText = ""
        set(value) { field = value; invalidate() }
    init {
        val radius = (ui.dp(21) * scale).roundToInt()
        setPadding(radius, 0, radius, 0)
        thumb = GradientDrawable().apply { setColor(Color.TRANSPARENT); setSize(radius * 2, radius * 2) }
        thumbOffset = radius
        minimumHeight = ui.dp(48)
        background = ui.controlBackground(Color.TRANSPARENT, 24)
        setLayerType(View.LAYER_TYPE_SOFTWARE, null)
    }
    fun applyColors(value: ReadingPreferences, color: Int) {
        ink = color
        track = if (value.theme == "night") value.colors.surfaceInt else UiKit.READER_PROGRESS_TRACK
        fill = if (value.theme == "night") value.colors.backgroundInt else UiKit.READER_PROGRESS_READ
        thumbFill = if (value.theme == "night") value.colors.surfaceInt else Color.WHITE
        invalidate()
    }
    override fun onDraw(canvas: Canvas) {
        val r = ui.dp(21) * scale
        val cy = height / 2f
        val cx = paddingLeft + (width - paddingLeft - paddingRight) * progress.toFloat() / max.coerceAtLeast(1)
        rect.set(0f, cy - r, width.toFloat(), cy + r)
        paint.color = track
        paint.style = Paint.Style.FILL
        canvas.drawRoundRect(rect, r, r, paint)
        canvas.save()
        canvas.clipRect(0f, 0f, cx, height.toFloat())
        paint.color = fill
        canvas.drawRoundRect(rect, r, r, paint)
        canvas.restore()
        paint.color = UiKit.TOOL
        paint.textAlign = Paint.Align.CENTER
        paint.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        paint.textSize = resources.displayMetrics.scaledDensity * 14 * scale
        fun text(label: String, x: Float) = canvas.drawText(label, x, cy - (paint.ascent() + paint.descent()) / 2, paint)
        if (left == "☼") {
            val size = (ui.dp(20) * scale).roundToInt()
            ui.icon("sun", UiKit.TOOL).apply {
                setBounds((r * 1.1f - size / 2).roundToInt(), (cy - size / 2).roundToInt(), (r * 1.1f + size / 2).roundToInt(), (cy + size / 2).roundToInt())
                draw(canvas)
            }
        } else text(left, r * 1.1f)
        paint.textSize = resources.displayMetrics.scaledDensity * 16 * scale
        text(right, width - r * 1.1f)
        paint.color = thumbFill
        paint.setShadowLayer(ui.dp(6).toFloat(), 0f, ui.dp(3).toFloat(), 0x1B000000)
        canvas.drawCircle(cx, cy, r - resources.displayMetrics.density * .5f, paint)
        paint.clearShadowLayer()
        paint.color = UiKit.READER_PROGRESS_THUMB_EDGE
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = resources.displayMetrics.density * .7f
        canvas.drawCircle(cx, cy, r - resources.displayMetrics.density * .5f, paint)
        paint.style = Paint.Style.FILL
        paint.color = ink
        paint.textSize = resources.displayMetrics.scaledDensity * (if (number) 17 else 14) * scale
        text(thumbText, cx)
    }
}

private class BackgroundPreview(private val texture: String, private val selected: Boolean, private val scale: Float, private val base: Int, private val density: Float) : android.graphics.drawable.Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun draw(canvas: Canvas) {
        val rect = RectF(bounds).apply { inset(density, ((bounds.height() - 42 * scale * density) / 2).coerceAtLeast(density)) }
        val radius = rect.height() / 2
        val path = Path().apply { addRoundRect(rect, radius, radius, Path.Direction.CW) }
        canvas.save()
        canvas.clipPath(path)
        paint.color = base
        canvas.drawRect(rect, paint)
        paint.shader = when (texture) {
            "paper" -> LinearGradient(0f, 0f, 0f, rect.bottom, intArrayOf(0xFFF8F8F8.toInt(), 0xFFFDFDFD.toInt(), 0xFFF3F3F3.toInt()), null, Shader.TileMode.CLAMP)
            "mist" -> LinearGradient(0f, 0f, rect.right, rect.bottom, intArrayOf(0xFFF9FAFC.toInt(), 0xFFF1F3F7.toInt(), 0xFFFFFFFF.toInt()), null, Shader.TileMode.CLAMP)
            "beach" -> LinearGradient(0f, 0f, 0f, rect.bottom, intArrayOf(0xFFEDF4FB.toInt(), 0xFFF2F7FC.toInt(), 0xFFF4D9C5.toInt(), 0xFFFAEEE1.toInt()), floatArrayOf(0f, .47f, .53f, 1f), Shader.TileMode.CLAMP)
            "blue" -> RadialGradient(rect.right, 0f, rect.width() * .7f, intArrayOf(0xFFFDFBFF.toInt(), 0xFFF2F0F9.toInt(), 0xFFA9D1E0.toInt()), floatArrayOf(0f, .65f, .71f), Shader.TileMode.CLAMP)
            else -> null
        }
        canvas.drawRect(rect, paint)
        paint.shader = null
        canvas.restore()
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = density * if (selected) 1.8f else .3f
        paint.color = if (selected) UiKit.CONTENTS_BLUE else UiKit.READER_PROGRESS_THUMB_EDGE
        canvas.drawRoundRect(rect, radius, radius, paint)
        paint.style = Paint.Style.FILL
    }
    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
    @Deprecated("Deprecated in Android") override fun getOpacity() = PixelFormat.TRANSLUCENT
}
