package cn.aibandu.notes

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.InsetDrawable
import android.os.Handler
import android.os.Looper
import android.text.*
import android.text.style.*
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.*
import cn.aibandu.R
import cn.aibandu.text.CitationMovementMethod
import cn.aibandu.text.CitationUnderline
import cn.aibandu.ui.Action
import cn.aibandu.ui.AppSheet
import cn.aibandu.ui.SheetAction
import cn.aibandu.ui.UiKit
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** One editable document, with floating controls that remain reachable above the IME. */
@SuppressLint("ViewConstructor")
class NoteEditorPage(context: Context, note: JSONObject, initialBody: CharSequence,
    private val onSave: (String, String, org.json.JSONArray, Boolean) -> Boolean,
    onBack: () -> Unit, onMore: () -> Unit, onShare: () -> Unit,
    onVoice: () -> Unit, onTitle: () -> Unit
) : FrameLayout(context) {
    private val ui = UiKit(context)
    private val density = resources.displayMetrics.density
    private val handler = Handler(Looper.getMainLooper())
    private val target = ui.chatControlSize
    private fun point(value: Int) = ui.chatDp(value)
    private val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    val scroller = ScrollView(context).apply { isFillViewport = true; clipToPadding = false }
    private val top = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
    private val tools = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
    private val metadata = ui.text("", 14f * ui.chatScale, UiKit.MUTED).apply {
        includeFontPadding = false; setPadding(0, 0, 0, 0)
    }
    private val validation = ui.text("笔记内容不能为空", 13f * ui.chatScale, UiKit.RED).apply {
        visibility = View.GONE
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    val title = field("笔记标题", 28f, true).apply {
        hint = "笔记标题"; setText(if (note.optString("text").isBlank()) note.optString("title") else NoteTitles.title(note))
        imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI
    }
    val body = object : EditText(context) {
        private val citations = CitationMovementMethod()
        private var citationGesture = false
        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            // A source can be opened before editing. Native EditText owns the caret and selection.
            if (event.actionMasked == MotionEvent.ACTION_DOWN) citationGesture = !hasFocus()
            if (citationGesture && citations.onTouchEvent(this, text, event)) return true
            return super.onTouchEvent(event)
        }
        override fun requestRectangleOnScreen(rectangle: android.graphics.Rect, immediate: Boolean): Boolean {
            val visibleCaret = android.graphics.Rect(rectangle)
            if (hasFocus()) visibleCaret.bottom += tools.height + point(36)
            return super.requestRectangleOnScreen(visibleCaret, immediate)
        }
    }.apply {
        styleField(this, "笔记内容", 18.5f, false)
        tag = "note-body"
        hint = "写下你的想法…"
        setText(initialBody)
        setLineSpacing(point(8).toFloat(), 1f)
        overlay.add(CitationUnderline(this))
    }
    private val undo = circle("undo", "撤销") { undo() }
    private val redo = circle("redo", "重做") { redo() }
    private val share = circle("share", "分享笔记", onShare)
    private val done = ui.button("完成", Action.TEXT) { finishEditing() }.apply {
        textSize = 18f * ui.chatScale
        setPadding(0, 0, 0, 0); setSingleLine()
        setTextColor(UiKit.CHAT_INK)
        background = ui.controlBackground(UiKit.WHITE, 26)
        visibility = View.GONE
    }
    private val format = ui.button("格式", Action.TEXT) { showFormat() }.apply {
        textSize = 16f * ui.chatScale
        setPadding(0, 0, 0, 0); setSingleLine()
        setTextColor(UiKit.CHAT_INK)
        visibility = View.GONE
    }
    private data class Revision(val title: String, val body: SpannableStringBuilder,
        val start: Int, val end: Int, val titleChanged: Boolean)
    private val undoStack = java.util.ArrayDeque<Revision>()
    private val redoStack = java.util.ArrayDeque<Revision>()
    private var applying = false
    private var manualTitle = note.optBoolean("titleManual")
    private var savedTitle = title.text.toString()
    private var savedBody = body.text.toString()
    private var savedFormatting = NoteFormatting.encode(body.text, density).toString()
    private var updated = note.optLong("updated", note.optLong("created"))
    private var pendingTitle = false
    private val saveTask = object : Runnable {
        override fun run() {
            if (BaseInputConnection.getComposingSpanStart(body.text) >= 0 ||
                BaseInputConnection.getComposingSpanStart(title.text) >= 0) {
                handler.postDelayed(this, 500)
            } else save(false)
        }
    }

    init {
        tag = "note-editor-page"
        setBackgroundColor(UiKit.CHAT_BACKGROUND)
        isFocusableInTouchMode = true
        column.setPadding(point(28), point(14), point(28), point(130))
        column.addView(metadata, LinearLayout.LayoutParams(-1, -2))
        column.addView(title, LinearLayout.LayoutParams(-1, -2).apply { topMargin = point(30) })
        column.addView(body, LinearLayout.LayoutParams(-1, -2).apply { topMargin = point(22) })
        column.addView(validation, LinearLayout.LayoutParams(-1, -2))
        scroller.addView(column, LayoutParams(-1, -2))
        val layout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(this@NoteEditorPage.top, LinearLayout.LayoutParams(-1, -2))
            addView(scroller, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        top.setPadding(point(16), point(6), point(16), point(8))
        top.addView(circle("back", "返回", onBack), LinearLayout.LayoutParams(target, target))
        top.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        listOf(undo, redo, share).forEach { top.addView(it, LinearLayout.LayoutParams(target, target)) }
        top.addView(circle("more-vertical", "更多笔记操作", onMore), LinearLayout.LayoutParams(target, target))
        top.addView(done, LinearLayout.LayoutParams(maxOf(ui.dp(56), point(64)), target))
        addView(layout, LayoutParams(-1, -1))
        tools.background = ui.frostedSurface(UiKit.WHITE, 30, true)
        tools.elevation = point(5).toFloat()
        tools.setPadding(point(10), point(3), point(10), point(3))
        tools.addView(tool("spark", "生成笔记标题", onTitle))
        tools.addView(tool("check-circle", "待办事项") { prefixLine("☐ ") })
        tools.addView(format, LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)))
        tools.addView(tool("mic", "语音输入笔记", onVoice))
        tools.addView(tool("add-circle", "插入内容") { showInsert() })
        addView(tools, LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = point(24) })
        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {
                if (!applying) remember()
            }
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                if (applying) return
                if (s === title.text) manualTitle = true
                if (s === body.text) {
                    validation.visibility = View.GONE
                    s?.getSpans(0, s.length, ClickableSpan::class.java)?.forEach { s.removeSpan(it) }
                }
                changed()
            }
        }
        title.addTextChangedListener(watcher)
        body.addTextChangedListener(watcher)
        val focus = OnFocusChangeListener { _, _ -> updateEditing() }
        title.onFocusChangeListener = focus
        body.onFocusChangeListener = focus
        updateMetadata()
        updateHistory()
        requestFocus()
    }

    private fun field(description: String, size: Float, bold: Boolean) = EditText(context).apply {
        styleField(this, description, size, bold)
    }

    private fun styleField(field: EditText, description: String, size: Float, bold: Boolean) = with(field) {
        contentDescription = description
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI
        textSize = size * ui.chatScale
        typeface = Typeface.create("sans-serif", if (bold) Typeface.BOLD else Typeface.NORMAL)
        setTextColor(UiKit.CHAT_INK); setHintTextColor(UiKit.MUTED)
        background = null; setPadding(0, 0, 0, 0); includeFontPadding = false
        if (android.os.Build.VERSION.SDK_INT >= 28) isFallbackLineSpacing = false
        gravity = Gravity.TOP; setHorizontallyScrolling(false)
    }

    private fun circle(icon: String, description: String, action: () -> Unit) = ui.iconButton(icon, description, action).apply {
        ui.styleIconButton(this, icon, UiKit.CHAT_INK, 28, ui.chatScale)
        background = InsetDrawable(ui.controlBackground(UiKit.WHITE, circle = true), (target - point(47)) / 2)
    }

    private fun tool(icon: String, description: String, action: () -> Unit) = ui.iconButton(icon, description, action).apply {
        ui.styleIconButton(this, icon, if (icon == "spark") UiKit.GREEN else UiKit.CHAT_INK, 27, ui.chatScale)
        layoutParams = LinearLayout.LayoutParams(maxOf(ui.dp(48), point(54)), ui.dp(48))
    }

    private fun updateEditing() {
        val editing = title.hasFocus() || body.hasFocus()
        done.visibility = if (editing) View.VISIBLE else View.GONE
        share.visibility = if (editing) View.GONE else View.VISIBLE
        format.visibility = if (editing) View.VISIBLE else View.GONE
    }

    private fun snapshot() = Revision(title.text.toString(), SpannableStringBuilder(body.text),
        body.selectionStart.coerceAtLeast(0), body.selectionEnd.coerceAtLeast(0), manualTitle)

    private fun remember() {
        undoStack.addLast(snapshot())
        if (undoStack.size > 60) undoStack.removeFirst()
        redoStack.clear()
    }

    private fun changed() {
        handler.removeCallbacks(saveTask); handler.postDelayed(saveTask, 500)
        updateMetadata(); updateHistory()
    }

    private fun updateHistory() { undo.isEnabled = undoStack.isNotEmpty(); redo.isEnabled = redoStack.isNotEmpty() }

    private fun restore(revision: Revision) {
        applying = true
        title.setText(revision.title); body.setText(revision.body)
        body.setSelection(revision.start.coerceAtMost(body.length()), revision.end.coerceAtMost(body.length()))
        manualTitle = revision.titleChanged
        applying = false
        changed()
    }

    fun undo() { if (undoStack.isNotEmpty()) { redoStack.addLast(snapshot()); restore(undoStack.removeLast()) } }
    fun redo() { if (redoStack.isNotEmpty()) { undoStack.addLast(snapshot()); restore(redoStack.removeLast()) } }

    private fun updateMetadata() {
        val date = SimpleDateFormat("yyyy/M/d HH:mm", Locale.CHINA).format(Date(updated))
        val length = body.text.toString().codePointCount(0, body.length())
        metadata.text = if (updated > 0) context.getString(R.string.note_metadata, date, length)
            else context.getString(R.string.note_character_count, length)
    }

    private fun save(finalize: Boolean): Boolean {
        handler.removeCallbacks(saveTask)
        val text = body.text.toString()
        if (text.isBlank() && savedBody.isNotBlank()) {
            if (finalize) { validation.visibility = View.VISIBLE; body.requestFocus() }
            return !finalize
        }
        val heading = title.text.toString()
        val formatting = NoteFormatting.encode(body.text, density)
        val bodyChanged = savedBody != text
        val dirty = bodyChanged || savedTitle != heading || savedFormatting != formatting.toString()
        if (dirty) {
            if (!onSave(heading, text, formatting, manualTitle)) return false
            pendingTitle = pendingTitle || bodyChanged
            savedTitle = heading; savedBody = text; savedFormatting = formatting.toString()
            updated = System.currentTimeMillis(); updateMetadata()
        }
        if (finalize && pendingTitle && !manualTitle) {
            pendingTitle = false
            requestTitle?.invoke()
        }
        return true
    }

    var requestTitle: (() -> Unit)? = null
    fun flush(): Boolean = save(true)
    fun allowGeneratedTitle() { manualTitle = false }

    fun finishEditing() {
        if (!flush()) return
        (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(windowToken, 0)
        requestFocus(); updateEditing()
    }

    fun refreshTitle(note: JSONObject) {
        if (manualTitle) return
        applying = true
        val position = scroller.scrollY
        val selection = title.selectionStart.coerceAtLeast(0)
        title.setText(if (note.optString("text").isBlank()) note.optString("title") else NoteTitles.title(note)); savedTitle = title.text.toString()
        title.setSelection(selection.coerceAtMost(title.length()))
        applying = false
        scroller.post { scroller.scrollTo(0, position) }
    }

    fun insert(text: String) {
        body.requestFocus()
        val start = body.selectionStart.coerceAtLeast(0)
        val end = body.selectionEnd.coerceAtLeast(start)
        body.text.replace(start, end, text); body.setSelection(start + text.length)
    }

    private fun prefixLine(prefix: String) {
        val at = body.selectionStart.coerceAtLeast(0)
        val start = body.text.lastIndexOf('\n', (at - 1).coerceAtLeast(-1)) + 1
        body.requestFocus()
        if (body.text.startsWith(prefix, start)) body.text.delete(start, start + prefix.length)
        else body.text.insert(start, prefix)
    }

    private fun showInsert() {
        AppSheet(context as android.app.Activity, "插入内容").options(listOf(
            SheetAction("项目符号", icon = "list") { prefixLine("• ") },
            SheetAction("待办事项", icon = "check-circle") { prefixLine("☐ ") },
            SheetAction("日期时间", icon = "clock") { insert(SimpleDateFormat("yyyy/M/d HH:mm", Locale.CHINA).format(Date())) }
        )).show()
    }

    private fun showFormat() {
        AppSheet(context as android.app.Activity, "格式").options(listOf(
            SheetAction("标题", icon = "font") { applyFormat("heading") },
            SheetAction("正文", icon = "text-source") { applyFormat("plain") },
            SheetAction("加粗", icon = "edit") { applyFormat("bold") },
            SheetAction("斜体", icon = "edit") { applyFormat("italic") },
            SheetAction("下划线", icon = "edit") { applyFormat("underline") },
            SheetAction("删除线", icon = "edit") { applyFormat("strike") }
        )).show()
    }

    private fun applyFormat(kind: String) {
        var start = body.selectionStart.coerceAtLeast(0)
        var end = body.selectionEnd.coerceAtLeast(start)
        if (start == end) {
            start = body.text.lastIndexOf('\n', (start - 1).coerceAtLeast(-1)) + 1
            end = body.text.indexOf('\n', end).takeIf { it >= 0 } ?: body.length()
        }
        if (start == end) { body.requestFocus(); return }
        remember()
        val text = body.text
        val existing = text.getSpans(start, end, CharacterStyle::class.java).filter { stored ->
            val it = stored.underlying
            when (kind) {
                "bold" -> it is StyleSpan && it.style == Typeface.BOLD
                "italic" -> it is StyleSpan && it.style == Typeface.ITALIC
                "underline" -> it is UnderlineSpan
                "strike" -> it is StrikethroughSpan
                else -> it is StyleSpan || it is RelativeSizeSpan || it is UnderlineSpan || it is StrikethroughSpan
            }
        }
        var covered = start
        existing.sortedBy { text.getSpanStart(it) }.forEach { span ->
            if (text.getSpanStart(span) <= covered) covered = maxOf(covered, text.getSpanEnd(span))
        }
        val fullyStyled = covered >= end
        // Split intersecting styles so formatting a selection preserves the surrounding text.
        existing.forEach { span ->
            val left = text.getSpanStart(span); val right = text.getSpanEnd(span)
            text.removeSpan(span)
            if (left < start) text.setSpan(CharacterStyle.wrap(span.underlying), left, start, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (right > end) text.setSpan(CharacterStyle.wrap(span.underlying), end, right, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        if (!fullyStyled || kind == "heading") {
            val span = when (kind) {
                "heading" -> RelativeSizeSpan(1.4f)
                "bold" -> StyleSpan(Typeface.BOLD)
                "italic" -> StyleSpan(Typeface.ITALIC)
                "underline" -> UnderlineSpan()
                "strike" -> StrikethroughSpan()
                else -> null
            }
            if (span != null) text.setSpan(span, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (kind == "heading") text.setSpan(StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        body.requestFocus(); body.setSelection(start, end)
        body.invalidate(); changed()
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacks(saveTask)
        super.onDetachedFromWindow()
    }
}
