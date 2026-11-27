package cn.aibandu.notes

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.InsetDrawable
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.*
import cn.aibandu.ui.Action
import cn.aibandu.ui.UiKit
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Compact book notes, using the reference's single grouped list and floating create action. */
@SuppressLint("ViewConstructor")
class NotesPage(
    context: Context,
    private var notes: List<JSONObject>,
    private val state: State,
    bookTitle: String,
    onBack: () -> Unit,
    onBooks: () -> Unit,
    onMore: () -> Unit,
    onCreate: () -> Unit,
    private val onOpen: (JSONObject) -> Unit
) : FrameLayout(context) {
    class State(var query: String = "", var scrollY: Int = 0)

    private val ui = UiKit(context)
    private fun point(value: Int) = ui.chatDp(value)
    private val target = maxOf(ui.dp(48), point(47))
    private val inset = (target - point(47)) / 2
    private val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val rows = LinearLayout(context).apply {
        tag = "notes-list"
        orientation = LinearLayout.VERTICAL
        background = ui.surface(UiKit.WHITE, 25).apply { cornerRadius = point(25).toFloat() }
        clipToOutline = true
        setPadding(point(18), 0, point(18), 0)
    }
    private val scroller = ScrollView(context).apply {
        isVerticalScrollBarEnabled = false
        clipToPadding = false
        setPadding(point(19), 0, point(19), point(112))
        addView(rows, LayoutParams(-1, -2))
    }
    private val heading = FrameLayout(context)
    private val normalHeading = FrameLayout(context)
    private val searchBar = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        visibility = View.GONE
        background = ui.surface(UiKit.WHITE, 25)
    }
    private val query = EditText(context).apply {
        hint = "搜索笔记"
        contentDescription = "笔记搜索关键词"
        textSize = 17f * ui.chatScale
        setTextColor(UiKit.INK)
        setHintTextColor(UiKit.MUTED)
        setSingleLine()
        background = null
        setPadding(point(16), 0, 0, 0)
    }
    private val clear = ui.iconButton("close", "清空搜索") {
        query.setText("")
        query.requestFocus()
    }.apply { visibility = View.GONE }
    init {
        tag = "notes-page"
        setBackgroundColor(UiKit.BACKGROUND)
        val titleRow = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        titleRow.addView(circle("back", "返回", onBack), LinearLayout.LayoutParams(target, target))
        titleRow.addView(ui.button(bookTitle, Action.TEXT, action = onBooks).apply {
            tag = "notes-book-selector"
            contentDescription = "选择书籍，当前为$bookTitle"
            textSize = 17f * ui.chatScale
            setTextColor(UiKit.MUTED)
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.END
            minWidth = 0
            minimumWidth = 0
            setPadding(point(10), 0, point(4), 0)
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            background = ui.controlBackground(radius = 12, frosted = false)
        }, LinearLayout.LayoutParams(0, -1, 1f))
        normalHeading.addView(titleRow, LayoutParams(-1, -1).apply { rightMargin = target * 2 + point(12) - inset * 2 })
        val actions = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        actions.addView(circle("search", "搜索笔记") { showSearch() }, LinearLayout.LayoutParams(target, target))
        actions.addView(circle("more-vertical", "更多笔记操作", onMore), LinearLayout.LayoutParams(target, target).apply {
            leftMargin = point(12) - inset * 2
        })
        normalHeading.addView(actions, LayoutParams(-2, -1, Gravity.END))
        heading.addView(normalHeading, LayoutParams(-1, -1))
        searchBar.addView(query, LinearLayout.LayoutParams(0, -1, 1f))
        searchBar.addView(clear, LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)))
        searchBar.addView(ui.iconButton("back", "关闭搜索") { hideSearch() }, LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)))
        heading.addView(searchBar, LayoutParams(-1, -1))
        column.addView(heading, LinearLayout.LayoutParams(-1, maxOf(target, point(54))).apply {
            setMargins(point(19), point(4), point(19) - inset, 0)
        })

        column.addView(scroller, LinearLayout.LayoutParams(-1, 0, 1f))
        addView(column, LayoutParams(-1, -1))
        val addSize = maxOf(ui.dp(48), point(65))
        addView(ui.iconButton("add", "写笔记", onCreate).apply {
            ui.styleIconButton(this, "add", Color.WHITE, 43, ui.chatScale)
            background = ui.controlBackground(UiKit.GREEN, circle = true)
            elevation = point(5).toFloat()
        }, LayoutParams(addSize, addSize, Gravity.END or Gravity.BOTTOM).apply {
            rightMargin = point(19)
            bottomMargin = point(28)
        })
        query.setText(state.query)
        query.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                state.query = s?.toString().orEmpty()
                state.scrollY = 0
                clear.visibility = if (state.query.isEmpty()) View.GONE else View.VISIBLE
                renderRows()
                scroller.scrollTo(0, 0)
            }
            override fun afterTextChanged(s: Editable?) {}
        })
        if (state.query.isNotEmpty()) {
            searchBar.visibility = View.VISIBLE
            normalHeading.visibility = View.INVISIBLE
            clear.visibility = View.VISIBLE
        }
        renderRows()
        val initialPosition = state.scrollY
        scroller.post { scroller.scrollTo(0, initialPosition) }
        scroller.setOnScrollChangeListener { _, _, y, _, _ -> state.scrollY = y }
    }

    private fun label(text: String, size: Float, color: Int = UiKit.MUTED, bold: Boolean = false) =
        ui.text(text, size * ui.chatScale, color, bold).apply {
            includeFontPadding = false
            setPadding(0, 0, 0, 0)
            setLineSpacing(0f, 1f)
            if (android.os.Build.VERSION.SDK_INT >= 28) isFallbackLineSpacing = false
        }

    private fun circle(icon: String, description: String, action: () -> Unit) =
        ui.iconButton(icon, description, action).apply {
            ui.styleIconButton(this, icon, UiKit.INK, 29, ui.chatScale)
            background = InsetDrawable(ui.controlBackground(UiKit.WHITE, circle = true), inset)
        }

    fun refreshNotes(value: List<JSONObject>) {
        notes = value
        val position = scroller.scrollY
        renderRows()
        scroller.post { scroller.scrollTo(0, position) }
    }

    private fun renderRows() {
        rows.removeAllViews()
        val matches = notes.asReversed().sortedByDescending { it.optLong("created", it.optLong("updated")) }.filter { note ->
            (state.query.isBlank() || NoteTitles.title(note).contains(state.query.trim(), true) ||
                note.optString("text").contains(state.query.trim(), true))
        }
        if (matches.isEmpty()) {
            rows.addView(label(if (state.query.isNotBlank()) "没有找到相关笔记" else "还没有笔记", 17f).apply {
                gravity = Gravity.CENTER
                setPadding(point(12), point(32), point(12), point(32))
                accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            }, LinearLayout.LayoutParams(-1, -2))
        }
        val dateFormat = SimpleDateFormat("yyyy/M/d", Locale.CHINA)
        matches.forEachIndexed { index, note ->
            val title = NoteTitles.title(note)
            val date = note.optLong("created", note.optLong("updated"))
                .takeIf { it > 0 }?.let { dateFormat.format(Date(it)) }.orEmpty()
            val hasAiTitle = note.optString("title").isNotBlank()
            val preview = if (hasAiTitle) note.optString("text") else note.optString("text").lineSequence()
                .dropWhile { it.isBlank() }.drop(1).joinToString(" ")
            val content = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, point(18), 0, point(12))
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            }
            content.addView(label(title, 18.5f, UiKit.INK).apply {
                setSingleLine()
                ellipsize = TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(-1, -2))
            content.addView(label(listOf(date, preview.replace(Regex("\\s+"), " ")).filter { it.isNotBlank() }.joinToString(" "), 17f).apply {
                setSingleLine()
                ellipsize = TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = point(6) })
            val row = FrameLayout(context)
            row.addView(content, LayoutParams(-1, -2))
            row.addView(ui.button("", Action.TEXT) { onOpen(note) }.apply {
                tag = "note-row:${note.optString("id")}"
                contentDescription = listOf(title, date, if (note.optBoolean("favorite")) "已收藏" else "")
                    .filter { it.isNotBlank() }.joinToString("，")
                background = ui.controlBackground(radius = 0, frosted = false)
            }, LayoutParams(-1, -1))
            rows.addView(row, LinearLayout.LayoutParams(-1, -2))
            if (index < matches.lastIndex) rows.addView(View(context).apply { setBackgroundColor(UiKit.LINE) },
                LinearLayout.LayoutParams(-1, maxOf(1, point(1) / 2)))
        }
    }

    private fun showSearch() {
        normalHeading.visibility = View.INVISIBLE
        searchBar.visibility = View.VISIBLE
        query.requestFocus()
        (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
            .showSoftInput(query, InputMethodManager.SHOW_IMPLICIT)
    }

    fun hideSearch(): Boolean {
        if (searchBar.visibility != View.VISIBLE) return false
        query.setText("")
        query.clearFocus()
        searchBar.visibility = View.GONE
        normalHeading.visibility = View.VISIBLE
        (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
            .hideSoftInputFromWindow(query.windowToken, 0)
        return true
    }
}
