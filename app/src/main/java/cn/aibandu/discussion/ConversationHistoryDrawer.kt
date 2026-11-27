package cn.aibandu.discussion

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.InsetDrawable
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import cn.aibandu.R
import cn.aibandu.data.objects
import cn.aibandu.ui.UiKit
import org.json.JSONObject

/** The book's saved conversations, displayed over the current discussion. */
@SuppressLint("ViewConstructor")
class ConversationHistoryDrawer(
    context: Context,
    private val conversations: List<JSONObject>,
    private val onClose: () -> Unit,
    onNew: () -> Unit,
    private val onOpen: (JSONObject) -> Unit
) : FrameLayout(context) {
    private val ui = UiKit(context)
    private val controlInset = (ui.chatControlSize - ui.chatDp(52)) / 2
    private val panel = FrameLayout(context)
    private val rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val scroller = ScrollView(context).apply {
        isVerticalScrollBarEnabled = false
        clipToPadding = false
        addView(rows)
    }
    private val heading = FrameLayout(context).apply {
        clipChildren = false
        clipToPadding = false
    }
    private val searchBar = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        visibility = View.GONE
    }
    private val query = EditText(context).apply {
        hint = "搜索对话"
        contentDescription = "对话搜索关键词"
        textSize = 18f * ui.chatScale
        setTextColor(UiKit.CHAT_INK)
        setHintTextColor(UiKit.CHAT_ACTION)
        setSingleLine(true)
        background = null
        setPadding(0, 0, 0, 0)
    }
    private val clear = ui.iconButton("close", "清空搜索") {
        query.setText("")
        query.requestFocus()
    }.apply { visibility = View.GONE }
    private val title = ui.text(context.getString(R.string.app_name), 24f * ui.chatScale, UiKit.CHAT_INK, true).apply {
        typeface = android.graphics.Typeface.createFromAsset(context.assets, "fonts/SourceHanSerifCN-Bold.otf")
        includeFontPadding = false
        setPadding(0, 0, 0, 0)
        gravity = Gravity.CENTER_VERTICAL
        accessibilityHeadingCompat()
    }
    private val search = ui.iconButton("search", "搜索对话") { showSearch() }.apply {
        ui.styleIconButton(this, "search", UiKit.CHAT_INK, 28, ui.chatScale)
        background = InsetDrawable(ui.controlBackground(UiKit.WHITE, 26, circle = true, frosted = false), controlInset)
    }
    private val newChat = android.widget.Button(context).apply {
        text = "聊天"
        isAllCaps = false
        includeFontPadding = false
        gravity = Gravity.CENTER
        defaultFocusHighlightEnabled = false
        stateListAnimator = null
        elevation = 0f
        contentDescription = "新开对话"
        minimumWidth = ui.chatDp(127)
        minWidth = ui.chatDp(127)
        minimumHeight = ui.dp(48)
        minHeight = ui.dp(48)
        textSize = 18f * ui.chatScale
        typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
        background = InsetDrawable(ui.controlBackground(UiKit.CHAT_SEND, 26, frosted = false), 0, controlInset, 0, controlInset)
        ui.buttonInk(this, Color.WHITE)
        val icon = ui.icon("chat-new", Color.WHITE).apply { setBounds(0, 0, ui.chatDp(24), ui.chatDp(24)) }
        setCompoundDrawablesRelative(icon, null, null, null)
        compoundDrawablePadding = ui.chatDp(12)
        setPadding(ui.chatDp(24), 0, ui.chatDp(24), 0)
        setOnClickListener { onNew() }
    }
    private val topFade = fade(true)
    private val bottomFade = fade(false)
    private var safeTop = 0
    private var safeBottom = 0

    init {
        isFocusableInTouchMode = true
        defaultFocusHighlightEnabled = false
        val dismiss = View(context).apply {
            setBackgroundColor(UiKit.HISTORY_SCRIM)
            contentDescription = "关闭历史记录"
            isFocusable = true
            setOnClickListener { onClose() }
        }
        addView(dismiss, LayoutParams(-1, -1))
        panel.setBackgroundColor(UiKit.CHAT_BACKGROUND)
        panel.isClickable = true
        if (android.os.Build.VERSION.SDK_INT >= 28) panel.accessibilityPaneTitle = "对话历史"
        addView(panel, LayoutParams(0, -1, Gravity.START))
        panel.addView(scroller, LayoutParams(-1, -1))
        panel.addView(topFade, LayoutParams(-1, 0, Gravity.TOP))
        panel.addView(bottomFade, LayoutParams(-1, 0, Gravity.BOTTOM))
        heading.addView(title, LayoutParams(-1, -1).apply { rightMargin = ui.chatDp(64) })
        heading.addView(search, LayoutParams(ui.chatControlSize, ui.chatControlSize, Gravity.END or Gravity.CENTER_VERTICAL))
        searchBar.addView(query, LinearLayout.LayoutParams(0, -1, 1f))
        searchBar.addView(clear, LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)))
        searchBar.addView(ui.iconButton("close", "关闭搜索") { hideSearch() }, LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)))
        heading.addView(searchBar, LayoutParams(-1, -1))
        panel.addView(heading, LayoutParams(-1, ui.chatControlSize, Gravity.TOP))
        panel.addView(newChat, LayoutParams(-2, ui.chatControlSize, Gravity.START or Gravity.BOTTOM))
        query.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                clear.visibility = if (s.isNullOrEmpty()) View.GONE else View.VISIBLE
                renderRows(s?.toString().orEmpty())
            }
            override fun afterTextChanged(s: Editable?) {}
        })
        setOnApplyWindowInsetsListener { _, insets ->
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                safeTop = bars.top
                safeBottom = maxOf(bars.bottom, insets.getInsets(WindowInsets.Type.ime()).bottom)
                setPadding(bars.left, 0, bars.right, 0)
            } else {
                safeTop = insets.systemWindowInsetTop
                safeBottom = insets.systemWindowInsetBottom
                setPadding(insets.systemWindowInsetLeft, 0, insets.systemWindowInsetRight, 0)
            }
            updateInsets()
            insets
        }
        renderRows("")
        updateInsets()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = ((MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight) * .8f).toInt()
        (panel.layoutParams as LayoutParams).width = width
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    private fun updateInsets() {
        val left = ui.chatDp(37)
        (heading.layoutParams as LayoutParams).apply {
            leftMargin = left
            rightMargin = ui.chatDp(28) - controlInset
            topMargin = safeTop + ui.dp(12)
            heading.layoutParams = this
        }
        val fontExtra = (ui.chatDp(18) * (resources.configuration.fontScale - 1f).coerceAtLeast(0f)).toInt()
        val top = safeTop + ui.chatDp(84) + fontExtra
        scroller.setPadding(0, top, 0, safeBottom + ui.chatDp(100))
        (topFade.layoutParams as LayoutParams).apply { height = top; topFade.layoutParams = this }
        (bottomFade.layoutParams as LayoutParams).apply { height = safeBottom + ui.chatDp(112); bottomFade.layoutParams = this }
        (newChat.layoutParams as LayoutParams).apply {
            leftMargin = left
            bottomMargin = safeBottom + ui.chatDp(8)
            newChat.layoutParams = this
        }
    }

    private fun renderRows(filter: String) {
        rows.removeAllViews()
        val matches = conversations.filter { conversation ->
            conversation.optJSONArray("messages")?.objects()?.any {
                it.optString("role") == "user" && it.optString("text").isNotBlank()
            } == true && conversationTitle(conversation).contains(filter.trim(), ignoreCase = true)
        }
        matches.forEach { conversation ->
            val row = ui.text(conversationTitle(conversation), 18.3f * ui.chatScale, UiKit.CHAT_INK).apply {
                // Match the reference's CJK character width while retaining its measured ink height.
                textScaleX = 1.035f
                gravity = Gravity.CENTER_VERTICAL
                includeFontPadding = false
                setSingleLine(true)
                ellipsize = TextUtils.TruncateAt.END
                setPadding(ui.chatDp(37), 0, ui.chatDp(28), 0)
                minimumHeight = maxOf(ui.dp(48), ui.chatDp(56), (textSize * 1.6f).toInt())
                background = ui.controlBackground(radius = 0, frosted = false)
                isFocusable = true
                setOnClickListener { onOpen(conversation) }
            }
            rows.addView(row, LinearLayout.LayoutParams(-1, -2))
        }
        if (matches.isEmpty()) rows.addView(ui.text(if (filter.isBlank()) "还没有对话" else "未找到相关对话", 16f * ui.chatScale, UiKit.CHAT_ACTION).apply {
            setPadding(ui.chatDp(37), ui.chatDp(20), ui.chatDp(28), ui.chatDp(20))
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        })
        scroller.scrollTo(0, 0)
    }

    private fun conversationTitle(conversation: JSONObject): String = conversation.optJSONArray("messages")?.objects()
        ?.firstOrNull { it.optString("role") == "user" && it.optString("text").isNotBlank() }?.optString("text").orEmpty()
        .replace('\n', ' ').trim().ifBlank { "新聊天" }

    private fun showSearch() {
        title.visibility = View.GONE
        search.visibility = View.GONE
        searchBar.visibility = View.VISIBLE
        query.requestFocus()
        (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(query, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun hideSearch() {
        query.setText("")
        (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(windowToken, 0)
        searchBar.visibility = View.GONE
        title.visibility = View.VISIBLE
        search.visibility = View.VISIBLE
        search.requestFocus()
    }

    private fun fade(top: Boolean) = View(context).apply {
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        background = ui.chatFade(top)
    }

    private fun View.accessibilityHeadingCompat() {
        if (android.os.Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
    }
}
