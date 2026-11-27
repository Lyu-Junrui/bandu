package cn.aibandu.reader

import android.annotation.SuppressLint
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.PopupWindow
import cn.aibandu.R
import cn.aibandu.ui.Action
import cn.aibandu.ui.UiKit

/** A non-focusable window leaves WebView's selection handles and range intact. */
class SelectionMenu(private val anchor:View, action:(String)->Unit) {
    private val ui=UiKit(anchor.context)
    private val row=LinearLayout(anchor.context).apply {
        orientation=LinearLayout.HORIZONTAL
        setPadding(ui.dp(4),ui.dp(4),ui.dp(4),ui.dp(4))
        listOf("复制","问伴读","从本句听","全选").forEach { label ->
            addView(ui.button(label,Action.TEXT){action(label)}.apply {
                id=R.id.selection_action
                textSize=14f
                setPadding(ui.dp(6),ui.dp(8),ui.dp(6),ui.dp(8))
            },LinearLayout.LayoutParams(-2,-2))
        }
    }
    private val popup=PopupWindow(row,-2,-2,false).apply {
        setBackgroundDrawable(ColorDrawable(android.graphics.Color.TRANSPARENT))
        isOutsideTouchable=false
        elevation=ui.dp(6).toFloat()
        inputMethodMode=PopupWindow.INPUT_METHOD_NOT_NEEDED
        animationStyle=0
    }
    @SuppressLint("RtlHardcoded") // Absolute screen coordinates, independent of paragraph direction.
    fun show(selection:Rect,night:Boolean) {
        if(!anchor.isAttachedToWindow)return
        val visible=Rect();if(!anchor.getGlobalVisibleRect(visible))return
        val frame=Rect();anchor.getWindowVisibleDisplayFrame(frame)
        if(!visible.intersect(frame))return
        val edge=ui.dp(8);visible.inset(edge,edge)
        if(visible.width()<=0 || visible.height()<=0)return
        row.background=ui.surface(if(night)0xff2a322d.toInt() else UiKit.WHITE,16)
        for(i in 0 until row.childCount)(row.getChildAt(i) as android.widget.Button).setTextColor(if(night)0xffc6e2cf.toInt() else UiKit.GREEN)
        row.measure(View.MeasureSpec.makeMeasureSpec(visible.width(),View.MeasureSpec.AT_MOST),View.MeasureSpec.makeMeasureSpec(visible.height(),View.MeasureSpec.AT_MOST))
        val w=row.measuredWidth;val h=row.measuredHeight
        val x=(selection.centerX()-w/2).coerceIn(visible.left,(visible.right-w).coerceAtLeast(visible.left))
        val gap=ui.dp(12)
        val preferred=if(selection.top-h-gap>=visible.top)selection.top-h-gap else selection.bottom+ui.dp(24)
        val y=preferred.coerceIn(visible.top,(visible.bottom-h).coerceAtLeast(visible.top))
        // Popup coordinates are in the window, while selection and clipping use screen pixels.
        val screen=IntArray(2);val window=IntArray(2)
        anchor.getLocationOnScreen(screen);anchor.getLocationInWindow(window)
        val px=x-screen[0]+window[0];val py=y-screen[1]+window[1]
        popup.width=w;popup.height=h
        if(popup.isShowing)popup.update(px,py,w,h) else popup.showAtLocation(anchor,Gravity.TOP or Gravity.LEFT,px,py)
    }
    fun hide() {popup.dismiss()}
    fun dismiss() {popup.dismiss()}
}
