package cn.aibandu.discussion

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.text.Spanned
import android.text.style.ClickableSpan
import android.view.*
import android.widget.*
import cn.aibandu.ui.UiKit
import kotlin.math.abs

/** Persistent chat controls float over the page. A content tap toggles only the reading shortcuts. */
@SuppressLint("ViewConstructor")
class DiscussionChrome(context: Context, private val content: View, private val top: View,
    private val bottom: View, onRead: () -> Unit, onListen: () -> Unit
) : FrameLayout(context) {
    private val ui = UiKit(context)
    private val quick = LinearLayout(context)
    private val topFade = fade(Gravity.TOP)
    private val bottomFade = fade(Gravity.BOTTOM)
    private val listen = ui.readingCircle("听", "朗读回答", onListen)
    private val jumpToBottom = ui.iconCircle("down", "回到最下方", fill = UiKit.WHITE, tint = UiKit.CHAT_INK) {
        onJumpToBottom?.invoke()
    }.apply {
        visibility = View.GONE
        elevation = ui.dp(3).toFloat()
    }
    var onJumpToBottom: (() -> Unit)? = null

    fun showJumpToBottom(visible: Boolean) {
        jumpToBottom.visibility = if (visible) View.VISIBLE else View.GONE
    }
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var downScrollY = 0
    private var moved = false
    private var contentTap = false
    private var safeTop = 0
    private var safeBottom = 0
    var menuVisible = false
        private set

    init {
        contentDescription = "讲书正文，点按显示或隐藏书和听按钮"
        isClickable = true
        isFocusable = true
        setBackgroundColor(UiKit.CHAT_BACKGROUND)
        if (content is ViewGroup) content.clipToPadding = false
        addView(content, LayoutParams(-1, -1))
        addView(topFade, LayoutParams(-1, ui.chatToolbarHeight + ui.chatDp(64), Gravity.TOP))
        addView(bottomFade, LayoutParams(-1, ui.chatDp(148), Gravity.BOTTOM))
        top.setBackgroundColor(Color.TRANSPARENT)
        bottom.setBackgroundColor(Color.TRANSPARENT)
        addView(top, LayoutParams(-1, ui.chatToolbarHeight, Gravity.TOP))
        addView(bottom, LayoutParams(-1, -2, Gravity.BOTTOM))
        addView(jumpToBottom, LayoutParams(ui.chatControlSize, ui.chatControlSize, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        quick.addView(ui.readingCircle("书", "返回阅读", onRead))
        quick.addView(listen, LinearLayout.LayoutParams(ui.dp(54), ui.dp(54)).apply { leftMargin = ui.dp(16) })
        addView(quick, LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END).apply {
            rightMargin = ui.dp(24); bottomMargin = ui.dp(88)
        })
        bottom.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            updateInsets()
        }
        showControls(false)
    }

    fun showControls(visible: Boolean) {
        menuVisible = visible
        quick.visibility = if (visible) View.VISIBLE else View.INVISIBLE
    }

    fun setSystemInsets(top: Int, bottom: Int) {
        safeTop = top
        safeBottom = bottom
        updateInsets()
    }

    private fun updateInsets() {
        fun place(view: View, topMargin: Int = 0, bottomMargin: Int = 0, height: Int = view.layoutParams.height) {
            val params = view.layoutParams as LayoutParams
            if (params.topMargin != topMargin || params.bottomMargin != bottomMargin || params.height != height) {
                params.topMargin = topMargin; params.bottomMargin = bottomMargin; params.height = height
                view.layoutParams = params
            }
        }
        place(top, topMargin = safeTop)
        place(bottom, bottomMargin = safeBottom)
        place(quick, bottomMargin = safeBottom + bottom.height + ui.dp(24))
        place(jumpToBottom, bottomMargin = safeBottom + bottom.height + ui.chatDp(12))
        place(topFade, height = safeTop + ui.chatToolbarHeight + ui.chatDp(64))
        place(bottomFade, height = safeBottom + bottom.height + ui.chatDp(64))
        content.setPadding(0, safeTop + ui.chatToolbarHeight + ui.chatDp(20),
            0, safeBottom + bottom.height + ui.chatDp(24))
    }

    private fun fade(gravity: Int) = View(context).apply {
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        background = ui.chatFade(gravity == Gravity.TOP)
    }

    fun updateSpeech(playing: Boolean) {
        listen.contentDescription = if (playing) "暂停朗读回答" else "朗读回答"
        if (playing) ui.styleIconButton(listen, "pause", Color.WHITE, 28)
        else {
            listen.setCompoundDrawablesRelative(null, null, null, null)
            listen.text = "听"
            listen.setPadding(0, 0, 0, 0)
        }
    }

    override fun performClick(): Boolean {
        super.performClick()
        showControls(!menuVisible)
        return true
    }

    // dispatchTouchEvent performs the click once for both empty space and selectable text.
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean = true

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x; downY = event.y; moved = false
                downScrollY = content.scrollY
                contentTap = !hitsControl(this, event.x, event.y)
            }
            MotionEvent.ACTION_MOVE -> if (abs(event.x - downX) > slop || abs(event.y - downY) > slop) moved = true
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> moved = true
        }
        val toggle = event.actionMasked == MotionEvent.ACTION_UP && contentTap && !moved &&
            event.eventTime - event.downTime < ViewConfiguration.getLongPressTimeout()
        val position = downScrollY
        val handled = super.dispatchTouchEvent(event)
        if (toggle) {
            performClick()
            // Selectable text can request focus on tap. Keep that focus change from scrolling the page.
            content.scrollTo(content.scrollX, position)
            content.post { content.scrollTo(content.scrollX, position) }
        }
        return handled || toggle
    }

    private fun hitsControl(view: View, x: Float, y: Float): Boolean {
        if (view is ViewGroup) {
            for (index in view.childCount - 1 downTo 0) {
                val child = view.getChildAt(index)
                if (child.visibility != View.VISIBLE) continue
                val localX = x + view.scrollX - child.left
                val localY = y + view.scrollY - child.top
                if (localX >= 0 && localY >= 0 && localX < child.width && localY < child.height &&
                    hitsControl(child, localX, localY)) return true
            }
        }
        if (view is TextView && view !is Button && view !is EditText) {
            val text = view.text as? Spanned
            val layout = view.layout
            if (text != null && layout != null) {
                val textY = y.toInt() - view.totalPaddingTop + view.scrollY
                val textX = x - view.totalPaddingLeft + view.scrollX
                if (textY in 0 until layout.height) {
                    val line = layout.getLineForVertical(textY)
                    if (textX >= layout.getLineLeft(line) && textX <= layout.getLineRight(line)) {
                        val offset = layout.getOffsetForHorizontal(line, textX)
                        if (text.getSpans(offset, offset, ClickableSpan::class.java).isNotEmpty()) return true
                    }
                }
            }
            return view.isClickable && !view.isTextSelectable
        }
        return view !== this && view !is ScrollView && view.isClickable
    }
}
