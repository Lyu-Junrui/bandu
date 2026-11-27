package cn.aibandu.discussion

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.InsetDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import cn.aibandu.ui.UiKit
import kotlin.math.abs
import kotlin.math.roundToInt

/** A draggable reading-scope pill with native radio controls for taps and accessibility. */
@SuppressLint("ViewConstructor")
class ChatScopeSelector(context: Context, scopeType: String,
    private val onScope: (String, () -> Unit) -> Unit) : FrameLayout(context) {
    private val ui = UiKit(context)
    private val types = listOf("book", "chapter", "page")
    private val selectedIndex = types.indexOf(scopeType).coerceAtLeast(0)
    private val inset = ui.chatDp(3)
    private val trackHeight = ui.chatDp(50)
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val track = View(context)
    private val indicator = View(context)
    private val choices = RadioGroup(context)
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private var cancelled = false
    private var switching = false
    private val step: Float get() = choices.width / 3f

    init {
        tag = "chat-scope-selector"
        isClickable = true
        clipToPadding = false
        setPadding(inset, 0, inset, 0)
        track.tag = "chat-scope-track"
        track.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        track.background = ui.surface(UiKit.CHAT_SCOPE_TRACK, (25 * ui.chatScale).toInt())
        addView(track, LayoutParams(0, 0))
        indicator.tag = "chat-scope-indicator"
        indicator.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        indicator.background = ui.surface(UiKit.WHITE, (22 * ui.chatScale).toInt())
        addView(indicator, LayoutParams(0, 0))
        choices.orientation = RadioGroup.HORIZONTAL
        choices.gravity = Gravity.CENTER_VERTICAL
        addView(choices, LayoutParams(-1, -2))
        val touchHeight = maxOf(ui.dp(48), trackHeight)
        listOf("全书", "本章", "本页").forEachIndexed { index, label ->
            choices.addView(RadioButton(context).apply {
                id = View.generateViewId()
                tag = "chat-scope-${types[index]}"
                text = label
                textSize = 17f * ui.chatScale
                typeface = Typeface.create("sans-serif", Typeface.NORMAL)
                buttonDrawable = null
                gravity = Gravity.CENTER
                includeFontPadding = false
                setPadding(0, ui.chatDp(8), 0, ui.chatDp(8))
                minHeight = touchHeight
                minimumHeight = touchHeight
                minWidth = 0
                minimumWidth = 0
                isChecked = index == selectedIndex
                setTextColor(if (isChecked) UiKit.CHAT_INK else UiKit.MUTED)
                background = ui.controlBackground(radius = (22 * ui.chatScale).toInt(), frosted = false)
                setOnClickListener {
                    choices.check(choices.getChildAt(selectedIndex).id)
                    settle(index)
                }
            }, RadioGroup.LayoutParams(0, -2, 1f))
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        val selected = choices.getChildAt(selectedIndex)
        val trackTop = (height - trackHeight) / 2
        track.layout(0, trackTop, width, trackTop + trackHeight)
        indicator.layout(choices.left, track.top + inset, choices.left + selected.width, track.bottom - inset)
        if (!dragging && !switching) indicator.translationX = selected.left.toFloat()
    }

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        super.onSizeChanged(width, height, oldWidth, oldHeight)
        for (index in 0 until choices.childCount) {
            val option = choices.getChildAt(index) as RadioButton
            val topInset = ((option.measuredHeight - trackHeight) / 2).coerceAtLeast(0)
            val bottomInset = (option.measuredHeight - trackHeight - topInset).coerceAtLeast(0)
            option.background = InsetDrawable(ui.controlBackground(radius = (22 * ui.chatScale).toInt(),
                frosted = false), 0, topInset, 0, bottomInset)
            option.setPadding(0, ui.chatDp(8), 0, ui.chatDp(8))
        }
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        if (switching) return true
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                dragging = false
                cancelled = false
                indicator.animate().withEndAction(null).cancel()
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - downX
                val dy = event.y - downY
                if (!cancelled && abs(dx) > slop && abs(dx) > abs(dy)) {
                    dragging = true
                    parent.requestDisallowInterceptTouchEvent(true)
                    return true
                }
                if (abs(dy) > slop) cancelled = true
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                cancelled = true
                return true
            }
        }
        return false
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (switching) return true
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> if (dragging && !cancelled) {
                indicator.translationX = (selectedIndex * step + event.x - downX).coerceIn(0f, step * 2)
            }
            MotionEvent.ACTION_POINTER_DOWN -> cancelled = true
            MotionEvent.ACTION_UP -> {
                val target = if (dragging && !cancelled && step > 0)
                    (indicator.translationX / step).roundToInt().coerceIn(0, 2) else selectedIndex
                dragging = false
                settle(target)
                parent.requestDisallowInterceptTouchEvent(false)
            }
            MotionEvent.ACTION_CANCEL -> {
                dragging = false
                settle(selectedIndex)
                parent.requestDisallowInterceptTouchEvent(false)
            }
        }
        return true
    }

    private fun settle(target: Int) {
        if (switching) return
        switching = true
        indicator.animate().translationX(target * step)
            .setDuration(if (ValueAnimator.areAnimatorsEnabled()) 180 else 0)
            .withEndAction {
                switching = false
                if (target != selectedIndex && isAttachedToWindow) {
                    onScope(types[target]) {
                        if (isAttachedToWindow) settle(selectedIndex)
                    }
                }
            }.start()
    }

    override fun onDetachedFromWindow() {
        indicator.animate().withEndAction(null).cancel()
        super.onDetachedFromWindow()
    }
}
