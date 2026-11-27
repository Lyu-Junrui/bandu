package cn.aibandu.speech

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Rect
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.*
import cn.aibandu.SpeechService
import cn.aibandu.SpeechState
import cn.aibandu.reader.ReadingColors
import cn.aibandu.ui.Action
import cn.aibandu.ui.UiKit

/**
 * RikkaHub-style speech label: a small draggable control that appears only while a session is
 * active. It lives on the Activity decor (not a system overlay), so it survives every show()
 * rebuild without SYSTEM_ALERT_WINDOW and never outlives the Activity.
 */
class SpeechFloat(
    private val activity:Activity,
    private val colors:()->ReadingColors?,
    private val listen:()->Unit
) {
    private val ui=UiKit(activity)
    private val overlay=FrameLayout(activity).apply {
        clipChildren=false;clipToPadding=false;isClickable=false;isFocusable=false
    }
    private val container=LinearLayout(activity).apply{orientation=LinearLayout.VERTICAL}
    private val chip=LinearLayout(activity).apply {
        orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL
        setPadding(ui.dp(4),ui.dp(2),ui.dp(4),ui.dp(2));elevation=ui.dp(2).toFloat()
    }
    private val handle=object:ImageButton(activity) {
        // Dragging lives in OnTouchListener; keep the accessibility click contract intact.
        override fun performClick():Boolean=super.performClick()
    }.apply {
        contentDescription="拖动朗读控制条";scaleType=ImageView.ScaleType.CENTER
        background=ui.controlBackground(radius=24);layoutParams=LinearLayout.LayoutParams(ui.dp(48),ui.dp(48))
    }
    private val toggle=ui.iconButton("pause","暂停朗读"){togglePlayback()}
    private val listenButton=ui.button("听",Action.TEXT){listen()}.apply {
        contentDescription="断点续听"
        textSize=16f;includeFontPadding=false
    }

    private var attached=false
    private var placed=false
    private var placeAttempts=0
    private var accent=UiKit.GREEN
    private var lastBackground:Int?=null
    private var safeTop=0
    private var safeBottom=0
    private var dragging=false
    private var downX=0f
    private var downY=0f
    private var originLeft=0
    private var originTop=0

    init {
        chip.addView(handle);chip.addView(toggle)
        chip.addView(listenButton,LinearLayout.LayoutParams(ui.dp(48),ui.dp(48)))
        container.addView(chip)
        overlay.setOnApplyWindowInsetsListener { _,insets->
            safeTop=if(Build.VERSION.SDK_INT>=30)insets.getInsets(WindowInsets.Type.systemBars()).top else @Suppress("DEPRECATION") insets.systemWindowInsetTop
            safeBottom=if(Build.VERSION.SDK_INT>=30)insets.getInsets(WindowInsets.Type.systemBars()).bottom else @Suppress("DEPRECATION") insets.systemWindowInsetBottom
            if(attached)container.post{clampPosition()}
            insets
        }
        overlay.addOnLayoutChangeListener { _,_,_,_,_,_,_,_,_->if(attached)clampPosition() }
    }

    private fun togglePlayback() {
        val action=if(SpeechService.state.playing)SpeechService.PAUSE else SpeechService.PLAY
        SpeechService.command(activity,action)
    }
    private val dragListener=View.OnTouchListener { v,event->
        val lp=container.layoutParams as? FrameLayout.LayoutParams
        if(lp==null)return@OnTouchListener false
        when(event.actionMasked) {
            MotionEvent.ACTION_DOWN->{
                dragging=true;downX=event.rawX;downY=event.rawY
                originLeft=lp.leftMargin;originTop=lp.topMargin
                v.parent.requestDisallowInterceptTouchEvent(true);true
            }
            MotionEvent.ACTION_MOVE->{
                if(!dragging)false else {
                    moveTo(originLeft+(event.rawX-downX).toInt(),originTop+(event.rawY-downY).toInt());true
                }
            }
            MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL->{
                if(dragging){dragging=false;v.performClick();snap()};true
            }
            else->false
        }
    }

    // The handle overrides performClick() and the drag listener calls it on ACTION_UP.
    @SuppressLint("ClickableViewAccessibility")
    private fun attach() {
        if(attached)return
        handle.setOnTouchListener(dragListener)
        val decor=activity.window.decorView as? ViewGroup?:return
        if(overlay.parent==null)decor.addView(overlay,FrameLayout.LayoutParams(-1,-1))
        if(container.parent==null)overlay.addView(container,FrameLayout.LayoutParams(-2,-2,Gravity.TOP or Gravity.START))
        attached=true
        container.visibility=View.VISIBLE
        overlay.post{if(attached)placeInitial()}
    }
    private fun detach() {
        if(!attached)return
        (overlay.parent as? ViewGroup)?.removeView(overlay)
        attached=false
    }
    private fun placeInitial() {
        if(placed||overlay.width==0||container.width==0) {
            if(!placed && placeAttempts++<5)overlay.post{placeInitial()}
            return
        }
        val frame=Rect();activity.window.decorView.getWindowVisibleDisplayFrame(frame)
        if(safeTop==0)safeTop=frame.top
        if(safeBottom==0)safeBottom=(overlay.height-frame.bottom).coerceAtLeast(0)
        placed=true
        moveTo(overlay.width-container.width-ui.dp(12),overlay.height-safeBottom-container.height-ui.dp(24))
    }
    private fun moveTo(x:Int,y:Int) {
        val lp=container.layoutParams as? FrameLayout.LayoutParams?:return
        val maxX=(overlay.width-container.width).coerceAtLeast(0)
        val minY=safeTop+ui.dp(8)
        val maxY=(overlay.height-safeBottom-container.height-ui.dp(8)).coerceAtLeast(minY)
        val left=x.coerceIn(0,maxX)
        val top=y.coerceIn(minY,maxY)
        if(lp.leftMargin==left && lp.topMargin==top)return
        lp.leftMargin=left;lp.topMargin=top
        container.layoutParams=lp
    }
    private fun clampPosition() {
        val lp=container.layoutParams as? FrameLayout.LayoutParams?:return
        moveTo(lp.leftMargin,lp.topMargin)
    }
    /** Snap to the nearest horizontal edge; the label never covers a whole narrow screen. */
    private fun snap() {
        val lp=container.layoutParams as? FrameLayout.LayoutParams?:return
        val edge=ui.dp(8)
        val maxX=(overlay.width-container.width-edge).coerceAtLeast(edge)
        val target=if(lp.leftMargin+container.width/2<overlay.width/2)edge else maxX
        if(target==lp.leftMargin)return
        ValueAnimator.ofInt(lp.leftMargin,target).apply {
            duration=180
            addUpdateListener {
                val p=container.layoutParams as? FrameLayout.LayoutParams?:return@addUpdateListener
                p.leftMargin=it.animatedValue as Int;container.layoutParams=p
            }
            start()
        }
    }
    /** Rebuild only when the reader theme changes; state updates are far more frequent. */
    private fun paint(c:ReadingColors?) {
        val bg=c?.backgroundInt?:UiKit.WHITE
        val ink=c?.inkInt?:UiKit.INK
        val muted=c?.mutedInt?:UiKit.MUTED
        val dark=c?.background=="#191C1B"
        accent=if(dark)ink else UiKit.GREEN
        if(lastBackground!=bg) {
            chip.background=ui.frostedSurface(bg,26,opaque=true)
            listenButton.background=ui.controlBackground(radius=24)
            toggle.background=ui.controlBackground(radius=24,circle=true)
            handle.background=ui.controlBackground(radius=24,circle=true)
            lastBackground=bg
        }
        listenButton.setTextColor(accent)
        handle.setImageDrawable(ui.icon("grip",muted))
    }
    fun render(state:SpeechState,showFloating:Boolean=true) {
        if(!state.active || !showFloating){detach();return}
        attach()
        paint(colors())
        ui.styleIconButton(toggle,if(state.playing)"pause" else "play",accent,22)
        toggle.contentDescription=if(state.playing)"暂停朗读" else if(state.status=="error")"重试朗读" else if(state.status=="complete")"重播朗读" else "继续朗读"
    }
    fun destroy(){detach()}
}
