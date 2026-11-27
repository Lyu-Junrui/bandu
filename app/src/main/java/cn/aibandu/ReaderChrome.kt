package cn.aibandu

import android.content.Context
import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.text.SpannableString
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import kotlin.math.ceil
import kotlin.math.roundToInt
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.*
import org.json.JSONObject

/** Reading tools overlay the page, so revealing them never changes pagination or selection. */
class ReaderChrome(
    context: Context,
    private val book: JSONObject,
    private val reader: ReaderView,
    onToc: () -> Unit,
    onExplain: () -> Unit,
    private val onNotes: () -> Unit,
    onListen: () -> Unit,
    onReturnToSpeech: () -> Unit = {},
    onAppSettings: () -> Unit = {},
    onReaderBack: () -> Unit = {},
    private val onControlsChanged: () -> Unit = {},
    onPreferencesChanged: (ReadingPreferences) -> Unit = {}
) : FrameLayout(context) {
    private val ui = UiKit(context)
    private val chapter = ui.text(book.getString("title"), 12f)
    private val position = ui.text("正在排版…", 13f)
    private val topActions = LinearLayout(context)
    private val bottom = LinearLayout(context)
    private val tools = LinearLayout(context)
    private val quickActions = LinearLayout(context)
    private val progressPanel = LinearLayout(context)
    private val appearancePanel = ReadingAppearancePanel(context as Activity, onPreferencesChanged)
    private var appearancePage: String? = null
    private var preferences = ReadingPreferences()
    private val referenceScale = (resources.configuration.screenWidthDp / 421.333f).coerceAtMost(1f)
    private val progressValue = statistic()
    private val timeValue = statistic()
    private val notesValue = statistic()
    private val remaining = ui.text("", 13f * referenceScale)
    private val statisticLabels = mutableListOf<TextView>()
    private val separators = mutableListOf<View>()
    private val toolbarLine = View(context)
    private val store = Store.get(context)
    private val readingSession = ReadingSession(store, book.getString("id"))
    private val entryPosition = JSONObject((book.optJSONObject("position") ?: JSONObject().put("segment", "s0").put("offset", 0)).toString())
    private val returnToEntry = ui.button("上次读到这里", Action.TEXT) {
        reader.jump(entryPosition.optString("segment", "s0"), entryPosition.optInt("offset"))
    }
    private val totalCharacters = book.getJSONArray("segments").objects().sumOf { it.optString("text").length.toLong() }
    private val refreshTime = object : Runnable {
        override fun run() {
            if (progressVisible) updateTime()
            postDelayed(this, 60_000)
        }
    }
    private val progress = ReadingProgressBar(context).apply {
        max = 1000
        contentDescription = "全书阅读进度"
        minimumHeight = ui.dp(48)
    }
    private val icons = mutableListOf<Pair<Button, String>>()
    private val quickButtons = mutableListOf<Button>()
    private var listenButton: Button? = null
    private var speechPlaying = false
    private val returnToSpeech = ui.button("返回播放", Action.TONAL) { }.apply {
        contentDescription = "返回播放位置"
        visibility = View.GONE
        minimumHeight = ui.dp(48)
    }
    private var progressButton: Button? = null
    private var toolColor = UiKit.TOOL
    private var night = false
    private var progressVisible = false
    private val compact = resources.configuration.screenHeightDp < 480
    private val chapterHeight = if (compact) 28 else 48
    private val footerHeight = if (compact) 24 else 28

    var menuVisible = false
        private set

    init {
        val paper = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        chapter.apply {
            contentDescription = "当前章节"
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ui.dp(32), 0, ui.dp(32), ui.dp(4))
        }
        paper.addView(chapter, LinearLayout.LayoutParams(-1, ui.dp(chapterHeight)))
        paper.addView(reader, LinearLayout.LayoutParams(-1, 0, 1f))
        position.apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            setPadding(ui.dp(32), 0, ui.dp(32), ui.dp(2))
        }
        paper.addView(position, LinearLayout.LayoutParams(-1, ui.dp(footerHeight)))
        addView(paper, LayoutParams(-1, -1))

        topActions.apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ui.dp(8), 0, ui.dp(8), 0)
            defaultFocusHighlightEnabled = false
            addView(icon("reader-back", "返回", onReaderBack), LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)))
            addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
            addView(icon("more-vertical", "设置", onAppSettings), LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)))
        }
        addView(topActions, LayoutParams(-1, ui.dp(48), Gravity.TOP))

        bottom.apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, 0)
            isClickable = true
            defaultFocusHighlightEnabled = false
        }
        createProgressPanel()
        bottom.addView(progressPanel)
        bottom.addView(appearancePanel)
        tools.apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, 0)
        }
        fun tool(name: String, description: String, action: () -> Unit) {
            val button = icon(name, description, action)
            if (name == "progress") progressButton = button
            tools.addView(button, LinearLayout.LayoutParams(0, ui.dp(if (compact) 56 else 64), 1f))
        }
        tool("menu", "目录", onToc)
        tool("reader-note", "笔记", onNotes)
        tool("progress", "阅读进度") {
            appearancePage = null
            appearancePanel.visibility = View.GONE
            progressVisible = !progressVisible
            progressPanel.visibility = if (progressVisible) View.VISIBLE else View.GONE
            if (progressVisible) refreshStatistics()
            paintProgressButton()
            applyPanelState()
        }
        tool("sun", "屏幕亮度") { showAppearance("brightness") }
        tool("font", "阅读设置") { showAppearance("font") }
        bottom.addView(toolbarLine, LinearLayout.LayoutParams(-1, 1))
        bottom.addView(tools)
        addView(bottom, LayoutParams(-1, -2, Gravity.BOTTOM))

        quickActions.apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        quickActions.addView(quickButton("AI", "问伴读", onExplain))
        quickActions.addView(quickButton("听", "朗读正文", onListen).also { listenButton = it }, LinearLayout.LayoutParams(ui.dp(54), ui.dp(54)).apply {
            leftMargin = ui.dp(16)
        })
        addView(quickActions, LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END).apply {
            rightMargin = ui.dp(24)
            bottomMargin = ui.dp(if (compact) 80 else 88)
        })
        returnToSpeech.setOnClickListener { onReturnToSpeech() }
        addView(returnToSpeech, LayoutParams(-2, ui.dp(48), Gravity.BOTTOM or Gravity.START).apply {
            leftMargin = ui.dp(24)
            bottomMargin = ui.dp(if (compact) 80 else 88)
        })
        bottom.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> positionFloatingActions() }
        showControls(false)
    }

    private fun icon(name: String, description: String, action: () -> Unit): Button =
        ui.iconButton(name, description, action).apply {
            icons.add(this to name)
        }

    private fun quickButton(label: String, description: String, action: () -> Unit): Button =
        ui.readingCircle(label, description, action).apply { quickButtons.add(this) }

    fun updateSpeech(playing: Boolean, away: Boolean) {
        speechPlaying = playing
        listenButton?.let { button ->
            button.contentDescription = if (playing) "暂停朗读" else "朗读正文"
            if (playing) ui.styleIconButton(button, "pause", Color.WHITE, 28)
            else {
                button.setCompoundDrawablesRelative(null, null, null, null)
                button.text = "听"
                button.setPadding(0, 0, 0, 0)
            }
        }
        returnToSpeech.visibility = if (away) View.VISIBLE else View.GONE
    }

    private fun statistic() = ui.text("", 33f * referenceScale).apply {
        gravity = Gravity.CENTER
        typeface = Typeface.create("sans-serif-condensed", Typeface.NORMAL)
        includeFontPadding = false
        setPadding(0, 0, 0, 0)
        setLineSpacing(0f, 1f)
        setSingleLine()
    }

    private fun withUnit(number: Long, unit: String): SpannableString {
        val value = "$number$unit"
        return SpannableString(value).apply {
            setSpan(RelativeSizeSpan(.45f), number.toString().length, value.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    private fun createProgressPanel() {
        progressPanel.apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, ui.dp(if (compact) 8 else (31 * referenceScale).roundToInt()), 0, 0)
            visibility = View.GONE
        }
        val statistics = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        fun column(value: TextView, label: TextView, action: (() -> Unit)? = null) {
            val column = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
            }
            column.addView(value, LinearLayout.LayoutParams(-1, maxOf(ui.dp(36), value.lineHeight)))
            label.apply {
                gravity = Gravity.CENTER
                setSingleLine()
                includeFontPadding = false
                setPadding(0, 0, 0, 0)
                setLineSpacing(0f, 1f)
                statisticLabels.add(this)
            }
            column.addView(label, LinearLayout.LayoutParams(-1, maxOf(ui.dp(23), label.lineHeight)))
            if (action != null) {
                column.isClickable = true
                column.isFocusable = true
                column.contentDescription = "查看本书笔记"
                column.setOnClickListener { action() }
                column.background = ui.controlBackground(Color.TRANSPARENT, 0)
            }
            statistics.addView(column, LinearLayout.LayoutParams(0, -2, 1f))
        }
        fun divider() {
            val divider = View(context)
            separators.add(divider)
            statistics.addView(divider, LinearLayout.LayoutParams(1, ui.dp(47)))
        }
        column(progressValue, remaining)
        divider()
        column(timeValue, ui.text("阅读时长", 13f * referenceScale))
        divider()
        column(notesValue, ui.text("笔记", 13f * referenceScale), onNotes)
        progressPanel.addView(statistics)
        val paging = FrameLayout(context)
        paging.addView(progress, LayoutParams(-1, -1))
        paging.addView(icon("back", "上一页") { reader.move(-1) }, LayoutParams(ui.dp(48), -1, Gravity.START))
        paging.addView(icon("next", "下一页") { reader.move(1) }, LayoutParams(ui.dp(48), -1, Gravity.END))
        progressPanel.addView(paging, LinearLayout.LayoutParams(-1, ui.dp(48)).apply {
            setMargins(ui.dp((24 * referenceScale).roundToInt()), ui.dp(if (compact) 8 else (22 * referenceScale).roundToInt()), ui.dp((24 * referenceScale).roundToInt()), 0)
        })
        returnToEntry.apply {
            textSize = 13f * referenceScale
            contentDescription = "上次读到这里"
            setPadding(0, 0, 0, 0)
        }
        progressPanel.addView(returnToEntry, LinearLayout.LayoutParams(-1, ui.dp(48)))
        var trackingTouch = false
        progress.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar?, value: Int, fromUser: Boolean) {
                if (fromUser) {
                    updateProgressStatistic(value / 1000f)
                    if (!trackingTouch) reader.progress(value / 1000f)
                }
            }
            override fun onStartTrackingTouch(bar: SeekBar?) { trackingTouch = true }
            override fun onStopTrackingTouch(bar: SeekBar?) {
                trackingTouch = false
                reader.progress(progress.progress / 1000f)
            }
        })
    }

    private fun updateProgressStatistic(fraction: Float) {
        progressValue.text = withUnit((fraction * 100).roundToInt().toLong(), "%")
        val minutes = ceil(totalCharacters * (1 - fraction) / 400.0).toLong()
        remaining.text = when {
            minutes <= 0 -> "已读完"
            minutes >= 60 -> "约${ceil(minutes / 60.0).toLong()}小时后读完"
            else -> "约${minutes}分钟后读完"
        }
    }

    private fun updateTime() {
        val minutes = readingSession.elapsedMillis() / 60_000
        timeValue.text = if (minutes >= 60) withUnit(minutes / 60, "小时") else withUnit(minutes, "分钟")
    }

    private fun refreshStatistics() {
        updateProgressStatistic(progress.progress / 1000f)
        updateTime()
        notesValue.text = withUnit(store.read(book.getString("id")).optJSONArray("notes")?.length()?.toLong() ?: 0L, "条")
    }

    private fun positionFloatingActions() {
        val gap = if (appearanceVisible) (24 * referenceScale).roundToInt() else 24
        val offset = if (menuVisible) bottom.height + ui.dp(gap) else ui.dp(if (compact) 80 else 88)
        listOf(quickActions, returnToSpeech).forEach { view ->
            val params = view.layoutParams as LayoutParams
            if (params.bottomMargin != offset) {
                params.bottomMargin = offset
                view.layoutParams = params
            }
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (windowVisibility == View.VISIBLE) readingSession.start()
        postDelayed(refreshTime, 60_000)
    }

    override fun onDetachedFromWindow() {
        readingSession.stop()
        removeCallbacks(refreshTime)
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (isAttachedToWindow) {
            if (visibility == View.VISIBLE) readingSession.start() else readingSession.stop()
        }
    }

    fun showControls(visible: Boolean) {
        menuVisible = visible
        chapter.visibility = if (visible) View.INVISIBLE else View.VISIBLE
        position.visibility = if (visible) View.INVISIBLE else View.VISIBLE
        listOf(topActions, bottom, quickActions).forEach { it.visibility = if (visible) View.VISIBLE else View.INVISIBLE }
        if (!visible) {
            appearancePage = null
            appearancePanel.visibility = View.GONE
            progressVisible = false
            progressPanel.visibility = View.GONE
            paintProgressButton()
        }
        positionFloatingActions()
        applyPanelState()
        onControlsChanged()
    }

    fun showProgress() {
        showControls(true)
        appearancePage = null
        appearancePanel.visibility = View.GONE
        progressVisible=true
        progressPanel.visibility=View.VISIBLE
        refreshStatistics()
        paintProgressButton()
        applyPanelState()
    }

    fun showAppearance(page: String) {
        showControls(true)
        progressVisible = false
        progressPanel.visibility = View.GONE
        appearancePage = if (appearancePage == page) null else page
        appearancePage?.let { appearancePanel.showPage(it) } ?: run { appearancePanel.visibility = View.GONE }
        applyPanelState()
        onControlsChanged()
    }

    val appearanceVisible get() = appearancePage != null

    private fun applyPanelState() {
        val expanded = appearanceVisible || progressVisible
        val toolHeight = ui.dp(if (appearanceVisible) maxOf(48, (64 * referenceScale).roundToInt()) else if (compact) 56 else 64)
        for (index in 0 until tools.childCount) {
            val button = tools.getChildAt(index)
            if (button.layoutParams.height != toolHeight) button.layoutParams = button.layoutParams.apply { height = toolHeight }
        }
        topActions.visibility = if (menuVisible && !expanded) View.VISIBLE else View.INVISIBLE
        chapter.visibility = if (!menuVisible || expanded) View.VISIBLE else View.INVISIBLE
        val panelColor = if (night) preferences.colors.backgroundInt else if (expanded) Color.WHITE else preferences.colors.backgroundInt
        bottom.setBackgroundColor(panelColor)
        icons.filter { it.second == "font" || it.second == "sun" }.forEach { (button, name) ->
            val active = appearancePage == if (name == "font") "font" else "brightness"
            button.isSelected = active
            val glyph = if (name == "font") "reader-font" else if (active) "sun-filled" else "sun"
            ui.styleIconButton(button, glyph, if (active) UiKit.CONTENTS_BLUE else toolColor, 28)
        }
        quickButtons.forEach { button ->
            val size = ui.dp(if (appearanceVisible) maxOf(48, (56 * referenceScale).roundToInt()) else 54)
            val params = button.layoutParams as LinearLayout.LayoutParams
            val gap = if (button === listenButton) ui.dp(if (appearanceVisible) (16 * referenceScale).roundToInt() else 16) else 0
            if (params.width != size || params.height != size || params.leftMargin != gap) {
                button.layoutParams = params.apply { width = size; height = size; leftMargin = gap }
            }
            ui.styleReadingCircle(button, night)
            if (appearanceVisible && !night) button.background = ui.controlBackground(Color.rgb(96,101,109), 27, circle = true, frosted = false)
        }
        val floatingParams = quickActions.layoutParams as? LayoutParams
        val rightMargin = ui.dp(if (appearanceVisible) (24 * referenceScale).roundToInt() else 24)
        if (floatingParams != null && floatingParams.rightMargin != rightMargin) quickActions.layoutParams = floatingParams.apply { this.rightMargin = rightMargin }
        paintProgressButton()
    }

    private fun paintProgressButton() {
        progressButton?.let { button ->
            button.isSelected = progressVisible
            ui.styleIconButton(button, if (progressVisible) "progress-filled" else "progress", if (progressVisible) UiKit.CONTENTS_BLUE else toolColor, 28)
            button.background = ui.controlBackground(Color.TRANSPARENT, 18)
        }
    }

    fun applyPreferences(p: ReadingPreferences) {
        preferences = p
        appearancePanel.applyPreferences(p)
        val colors = p.colors
        night = p.theme == "night"
        toolColor = if (night) colors.inkInt else UiKit.TOOL
        val panelColor = colors.backgroundInt
        setBackgroundColor(colors.backgroundInt)
        chapter.setTextColor(colors.mutedInt)
        position.setTextColor(colors.mutedInt)
        val muted = if (night) colors.mutedInt else UiKit.READER_PROGRESS_MUTED
        listOf(progressValue, timeValue, notesValue).forEach { it.setTextColor(if (night) colors.inkInt else UiKit.READER_PROGRESS_INK) }
        statisticLabels.forEach { it.setTextColor(muted) }
        returnToEntry.setTextColor(muted)
        returnToEntry.background = ui.controlBackground(Color.TRANSPARENT, 0)
        separators.plus(toolbarLine).forEach { it.setBackgroundColor(if (night) colors.surfaceInt else UiKit.READER_PROGRESS_LINE) }
        progress.applyColors(if (night) colors.surfaceInt else UiKit.READER_PROGRESS_TRACK, if (night) colors.backgroundInt else UiKit.READER_PROGRESS_READ, panelColor, if (night) colors.mutedInt else UiKit.READER_PROGRESS_THUMB_EDGE)
        topActions.background = android.graphics.drawable.ColorDrawable(panelColor)
        bottom.background = android.graphics.drawable.ColorDrawable(panelColor)
        icons.forEach { (button, name) ->
            ui.styleIconButton(button, name, toolColor, 28)
            button.background = ui.controlBackground(Color.TRANSPARENT, 18)
        }
        quickButtons.forEach { button ->
            ui.styleReadingCircle(button, night)
        }
        returnToSpeech.setTextColor(colors.inkInt)
        returnToSpeech.background = ui.controlBackground(colors.surfaceInt, 24)
        updateSpeech(speechPlaying, returnToSpeech.visibility == View.VISIBLE)
        paintProgressButton()
        applyPanelState()
        chapter.setPadding(ui.dp(p.margin), 0, ui.dp(p.margin), ui.dp(4))
        position.setPadding(ui.dp(p.margin), 0, ui.dp(p.margin), ui.dp(2))
    }

    fun update(info: JSONObject) {
        val page = info.getInt("page")
        val pages = info.getInt("pages")
        val index = info.getJSONObject("position").optString("segment").removePrefix("s").toIntOrNull() ?: 0
        chapter.text = book.getJSONArray("chapters").objects().lastOrNull { index >= it.optInt("start") }
            ?.optString("title") ?: book.getString("title")
        position.text = "${page + 1} / $pages"
        if (!progress.isPressed) progress.progress = if (pages > 1) page * 1000 / (pages - 1) else 0
        updateProgressStatistic(if (pages > 1) page.toFloat() / (pages - 1) else 0f)
    }
}

/** Native seek semantics and touch handling with the reference's capsule track and round thumb. */
private class ReadingProgressBar(context: Context) : SeekBar(context) {
    private val ui = UiKit(context)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val track = RectF()
    private var trackColor = UiKit.READER_PROGRESS_TRACK
    private var readColor = UiKit.READER_PROGRESS_READ
    private var thumbColor = Color.WHITE
    private var edgeColor = UiKit.READER_PROGRESS_THUMB_EDGE

    init {
        setPadding(ui.dp(56), 0, ui.dp(56), 0)
        thumb = GradientDrawable().apply { setColor(Color.TRANSPARENT); setSize(ui.dp(42), ui.dp(42)) }
        thumbOffset = ui.dp(21)
        background = ui.controlBackground(Color.TRANSPARENT, 24)
        setLayerType(View.LAYER_TYPE_SOFTWARE, null)
    }

    fun applyColors(track: Int, read: Int, thumb: Int, edge: Int) {
        trackColor = track
        readColor = read
        thumbColor = thumb
        edgeColor = edge
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val centerY = height / 2f
        val radius = ui.dp(21).toFloat()
        val fraction = progress.toFloat() / max.coerceAtLeast(1)
        val x = paddingLeft + (width - paddingLeft - paddingRight) * fraction
        track.set(0f, centerY - radius, width.toFloat(), centerY + radius)
        paint.style = Paint.Style.FILL
        paint.color = trackColor
        canvas.drawRoundRect(track, radius, radius, paint)
        canvas.save()
        canvas.clipRect(0f, 0f, x, height.toFloat())
        paint.color = readColor
        canvas.drawRoundRect(track, radius, radius, paint)
        canvas.restore()
        paint.color = thumbColor
        paint.setShadowLayer(ui.dp(4).toFloat(), 0f, ui.dp(1).toFloat(), 0x16000000)
        canvas.drawCircle(x, centerY, radius - ui.dp(1), paint)
        paint.clearShadowLayer()
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = resources.displayMetrics.density * .8f
        paint.color = edgeColor
        canvas.drawCircle(x, centerY, radius - ui.dp(1), paint)
        paint.style = Paint.Style.FILL
    }
}
