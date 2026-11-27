package cn.aibandu

import android.content.Context
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.*
import org.json.JSONObject
import java.io.File

data class LibraryState(var query:String="")

/** The library owns its transient search display state. */
class LibraryView(
    context: Context,
    private val books: List<JSONObject>,
    private val coverFile: (String, String) -> File,
    private val importedAt: (String) -> Long,
    private val onOpen: (String) -> Unit,
    private val onManage: (String) -> Unit,
    private val onImport: () -> Unit,
    private val state: LibraryState,
    private val initialFilter: String = "全部"
) : LinearLayout(context) {
    private val ui = UiKit(context)
    private val grid = LinearLayout(context).apply { orientation = VERTICAL }
    private val search = EditText(context)
    private val clear = ui.iconButton("close", "清除书架搜索") { search.text.clear(); search.requestFocus() }
    private var contentWidth = 0

    init {
        orientation = VERTICAL
        val searchBar = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = ui.frostedSurface(UiKit.SEARCH, 28, false)
            setPadding(ui.dp(14), 0, ui.dp(4), 0)
        }
        searchBar.addView(ImageView(context).apply {
            setImageDrawable(ui.icon("search", UiKit.MUTED))
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LayoutParams(ui.dp(22), ui.dp(22)))
        search.apply {
            hint = "搜索书架"
            setText(state.query)
            contentDescription = "搜索书架"
            textSize = 16f
            setSingleLine()
            setTextColor(UiKit.INK)
            setHintTextColor(UiKit.MUTED)
            background = null
            setPadding(ui.dp(10), ui.dp(12), 0, ui.dp(12))
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            setOnEditorActionListener { _, _, _ ->
                (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(windowToken, 0)
                clearFocus()
                true
            }
        }
        searchBar.addView(search, LayoutParams(0, -2, 1f))
        clear.visibility = GONE
        searchBar.addView(clear)
        addView(searchBar, LayoutParams(-1, -2).apply { setMargins(ui.dp(22), ui.dp(16), ui.dp(22), ui.dp(8)) })

        val scroller = ScrollView(context).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            setPadding(ui.dp(22), ui.dp(16), ui.dp(22), ui.dp(28))
            addView(grid)
        }
        addView(scroller, LayoutParams(-1, 0, 1f))
        scroller.addOnLayoutChangeListener { _, left, _, right, _, _, _, _, _ ->
            val width = right - left - ui.dp(44)
            if(width > 0 && width != contentWidth) {
                contentWidth = width
                renderBooks()
            }
        }
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                clear.visibility = if(s.isNullOrEmpty()) GONE else VISIBLE
                state.query = s.toString()
                renderBooks()
            }
            override fun afterTextChanged(s: Editable?) {}
        })
        // A searchable shelf should never open the keyboard merely on entry.
        isFocusableInTouchMode = true
        requestFocus()
        clear.visibility = if(state.query.isEmpty()) GONE else VISIBLE
    }

    private fun renderBooks() {
        if(contentWidth <= 0) return
        val query = search.text.toString().trim()
        val matches = books.filter { book ->
            val fraction = Rules.readingFraction(book)
            val inFilter = when(initialFilter) {
                "在读" -> fraction > 0 && fraction < 1
                "读完" -> fraction >= 1
                else -> true
            }
            inFilter && (book.optString("title").contains(query, true) || book.optString("author").contains(query, true))
        }
        val shown = matches.sortedByDescending { importedAt(it.getString("id")) }
        grid.removeAllViews()
        if(shown.isEmpty()) {
            grid.addView(ui.text(if(query.isNotBlank()) "没有找到相关书籍" else if(books.isEmpty()) "导入 EPUB，开始阅读" else "暂无${initialFilter}书籍", 16f, UiKit.MUTED).apply {
                gravity = Gravity.CENTER
                setPadding(0, ui.dp(70), 0, ui.dp(40))
            }, LayoutParams(-1, -2))
            if(query.isNotBlank()) return
        }
        val columns = if(contentWidth < ui.dp(290)) 2 else 3
        val gap = ui.dp(22)
        val cellWidth = (contentWidth - gap * (columns - 1)) / columns
        val tiles=shown.map<JSONObject,JSONObject?>{it}+listOf(null)
        tiles.chunked(columns).forEach { group ->
            val row = LinearLayout(context).apply { gravity = Gravity.TOP }
            grid.addView(row, LayoutParams(-1, -2).apply { bottomMargin = ui.dp(36) })
            group.forEachIndexed { index, book ->
                if(book==null) {
                    val add=FrameLayout(context).apply {
                        background=ui.controlBackground(UiKit.WHITE,1)
                        isClickable=true;isFocusable=true;contentDescription="导入 EPUB"
                        setOnClickListener{onImport()}
                        addView(ImageView(context).apply{setImageDrawable(ui.icon("add",0xFFB8BEC7.toInt()));importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO},FrameLayout.LayoutParams(ui.dp(38),ui.dp(38),Gravity.CENTER))
                    }
                    row.addView(add,LayoutParams(cellWidth,(cellWidth*1.44f).toInt()).apply{if(index>0)leftMargin=gap})
                    return@forEachIndexed
                }
                val id = book.getString("id")
                val cell = LinearLayout(context).apply { orientation = VERTICAL }
                row.addView(cell, LayoutParams(cellWidth, -2).apply { if(index > 0) leftMargin = gap })
                val cover = BookCoverView(context, book, coverFile(id, book.optString("cover"))) {
                    onOpen(id)
                }.apply {
                    setOnLongClickListener { onManage(id); true }
                    contentDescription = "${book.optString("title")}，开始阅读"
                }
                cell.addView(cover, LayoutParams(-1, (cellWidth * 1.44f).toInt()))
                cell.addView(ui.text(book.optString("title"), 14f, UiKit.INK, true).apply {
                    typeface=android.graphics.Typeface.create("sans-serif-medium",android.graphics.Typeface.NORMAL)
                    setSingleLine()
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(0, ui.dp(10), 0, 0)
                    importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
                }, LayoutParams(-1, -2))

            }
        }
        grid.addView(ui.text("${shown.size} 本书", 12f, UiKit.MUTED).apply { gravity=Gravity.CENTER }, LayoutParams(-1, -2))
    }
}
