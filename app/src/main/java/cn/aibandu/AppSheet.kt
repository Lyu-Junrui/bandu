package cn.aibandu

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.*

data class SheetAction(val title:String,val detail:String="",val icon:String="next",val danger:Boolean=false,val run:()->Unit)
enum class SheetPresentation { STANDARD, READER_CONTENTS, CHAT_ATTACHMENTS, CHAT_MORE }

/** Shared, keyboard-safe native sheet. Business actions run only after the sheet is dismissed. */
class AppSheet(private val activity:Activity,title:String,subtitle:String?=null,colors:ReadingColors?=null,showHeader:Boolean=true,private val presentation:SheetPresentation=SheetPresentation.STANDARD,private val anchor:View?=null) {
    private val ui=UiKit(activity)
    val background=colors?.backgroundInt?:UiKit.WHITE
    val ink=colors?.inkInt?:UiKit.INK
    val muted=colors?.mutedInt?:UiKit.MUTED
    val tint=colors?.surfaceInt?:UiKit.TINT
    val accent=if(colors?.background=="#191C1B")ink else UiKit.GREEN
    val content=LinearLayout(activity).apply{orientation=LinearLayout.VERTICAL;setPadding(ui.dp(22),0,ui.dp(22),ui.dp(12))}
    val footer=LinearLayout(activity).apply{gravity=Gravity.CENTER_VERTICAL;setPadding(ui.dp(19),ui.dp(4),ui.dp(19),ui.dp(14))}
    private val panel=object:LinearLayout(activity) {
        private val visibleFrame=Rect()
        override fun onMeasure(widthMeasureSpec:Int,heightMeasureSpec:Int) {
            if(presentation==SheetPresentation.READER_CONTENTS){super.onMeasure(widthMeasureSpec,heightMeasureSpec);return}
            activity.window.decorView.getWindowVisibleDisplayFrame(visibleFrame)
            val cap=(activity.resources.displayMetrics.heightPixels*.9).toInt().coerceAtMost(if(visibleFrame.height()>0)visibleFrame.height() else Int.MAX_VALUE)
            val supplied=View.MeasureSpec.getSize(heightMeasureSpec)
            super.onMeasure(widthMeasureSpec,View.MeasureSpec.makeMeasureSpec(if(supplied>0)cap.coerceAtMost(supplied) else cap,View.MeasureSpec.AT_MOST))
        }
    }.apply{
        orientation=LinearLayout.VERTICAL
        background=when(presentation) {
            SheetPresentation.READER_CONTENTS->ColorDrawable(this@AppSheet.background)
            SheetPresentation.CHAT_ATTACHMENTS->ui.surface(UiKit.WHITE,(38*ui.chatScale).toInt())
            SheetPresentation.CHAT_MORE->ui.surface(UiKit.WHITE,(26*ui.chatScale).toInt())
            else->ui.frostedSurface(this@AppSheet.background,28,opaque=true)
        }
        setPadding(0,if(presentation==SheetPresentation.STANDARD)ui.dp(10) else 0,0,0);clipToOutline=true
    }
    private val scroller=ScrollView(activity).apply{isVerticalScrollBarEnabled=false;defaultFocusHighlightEnabled=false;isFillViewport=false;addView(content)}
    val dialog:AlertDialog
    init {
        if(presentation==SheetPresentation.STANDARD)panel.addView(View(activity).apply{background=ui.surface(if(colorsAreDark())muted else UiKit.LINE,3);alpha=.8f;importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO},LinearLayout.LayoutParams(ui.dp(34),ui.dp(4)).apply{gravity=Gravity.CENTER_HORIZONTAL;bottomMargin=ui.dp(10)})
        val head=LinearLayout(activity).apply{gravity=Gravity.CENTER_VERTICAL;setPadding(ui.dp(22),0,ui.dp(10),ui.dp(8))}
        val texts=LinearLayout(activity).apply{orientation=LinearLayout.VERTICAL}
        texts.addView(ui.text(title,21f,ink,true).apply{setPadding(0,0,0,0);maxLines=2;ellipsize=android.text.TextUtils.TruncateAt.END})
        if(!subtitle.isNullOrBlank())texts.addView(ui.text(subtitle,12f,muted).apply{maxLines=2;ellipsize=android.text.TextUtils.TruncateAt.END;setPadding(0,ui.dp(5),0,0)})
        head.addView(texts,LinearLayout.LayoutParams(0,-2,1f))
        dialog=AlertDialog.Builder(activity).setView(panel).create()
        head.addView(ui.iconButton("close","关闭"){dialog.dismiss()}.apply{setCompoundDrawablesRelativeWithIntrinsicBounds(ui.icon("close",ink),null,null,null)})
        if(showHeader && presentation!=SheetPresentation.CHAT_ATTACHMENTS && presentation!=SheetPresentation.CHAT_MORE)panel.addView(head)
        panel.addView(scroller,LinearLayout.LayoutParams(-1,-2,1f))
        panel.addView(footer)
        if(presentation==SheetPresentation.CHAT_ATTACHMENTS) {
            panel.tag="chat-attachments"
            content.setPadding(0,ui.chatDp(9),0,ui.chatDp(9))
            if(android.os.Build.VERSION.SDK_INT>=28)panel.accessibilityPaneTitle=title
        }
        if(presentation==SheetPresentation.CHAT_MORE) {
            panel.tag="chat-more"
            content.setPadding(0,ui.chatDp(19),0,ui.chatDp(9))
            content.addView(ui.text(title,17f*ui.chatScale,UiKit.CHAT_ACTION).apply {
                tag="chat-more-scope"
                includeFontPadding=false
                maxLines=2
                ellipsize=android.text.TextUtils.TruncateAt.END
                setPadding(ui.chatDp(28),0,ui.chatDp(28),ui.chatDp(12))
            })
            if(android.os.Build.VERSION.SDK_INT>=28)panel.accessibilityPaneTitle="讨论菜单"
        }
    }
    fun message(text:String):AppSheet=apply{content.addView(ui.text(text,15.5f,ink).apply{setTextIsSelectable(true);setLineSpacing(ui.dp(4).toFloat(),1f)})}
    fun action(title:String,primary:Boolean=false,danger:Boolean=false,dismissOnClick:Boolean=true,callback:()->Unit={}):AppSheet=apply {
        footer.addView(ui.button(title,if(primary)Action.PRIMARY else if(danger)Action.DANGER else Action.TEXT){if(dismissOnClick)dialog.dismiss();callback()}.apply{
            if(primary){background=ui.controlBackground(if(danger)UiKit.RED else accent,16);ui.buttonInk(this,if(colorsAreDark() && !danger)backgroundColorText() else Color.WHITE)}else ui.buttonInk(this,if(danger)dangerInk() else ink)
        },LinearLayout.LayoutParams(0,-2,1f).apply{setMargins(ui.dp(3),0,ui.dp(3),0)})
    }
    private fun colorsAreDark()=Color.red(background)<60
    private fun backgroundColorText()=background
    private fun dangerInk()=if(colorsAreDark())Color.rgb(238,153,145) else UiKit.RED
    fun options(actions:List<SheetAction>):AppSheet=apply {
        if(presentation==SheetPresentation.CHAT_ATTACHMENTS) {
            actions.forEach { attachmentOption(it) }
            return@apply
        }
        if(presentation==SheetPresentation.CHAT_MORE) {
            actions.forEach { chatMoreOption(it) }
            return@apply
        }
        actions.forEachIndexed{index,item->
            if(item.danger && index>0)content.addView(View(activity).apply{setBackgroundColor(tint)},LinearLayout.LayoutParams(-1,ui.dp(1)).apply{setMargins(0,ui.dp(8),0,ui.dp(8))})
            val color=if(item.danger)dangerInk() else ink
            val row=LinearLayout(activity).apply{gravity=Gravity.CENTER_VERTICAL;minimumHeight=ui.dp(68);setPadding(ui.dp(4),ui.dp(9),ui.dp(4),ui.dp(9));isClickable=true;isFocusable=true;defaultFocusHighlightEnabled=false
                contentDescription=listOf(item.title,item.detail).filter{it.isNotBlank()}.joinToString("，")
                background=ui.controlBackground(radius=16)
                setOnClickListener{dialog.dismiss();item.run()}}
            row.addView(ImageView(activity).apply{setImageDrawable(ui.icon(item.icon,color));background=ui.frostedSurface(if(colorsAreDark())tint else UiKit.SEARCH,14,false);setPadding(ui.dp(10),ui.dp(10),ui.dp(10),ui.dp(10));importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO},LinearLayout.LayoutParams(ui.dp(42),ui.dp(42)))
            val copy=LinearLayout(activity).apply{orientation=LinearLayout.VERTICAL;setPadding(ui.dp(14),0,ui.dp(8),0);importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS}
            copy.addView(ui.text(item.title,15.5f,color,true).apply{setPadding(0,0,0,0)})
            if(item.detail.isNotBlank())copy.addView(ui.text(item.detail,12f,muted).apply{setPadding(0,ui.dp(4),0,0)})
            row.addView(copy,LinearLayout.LayoutParams(0,-2,1f))
            row.addView(ImageView(activity).apply{setImageDrawable(ui.icon("next",muted));importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO},LinearLayout.LayoutParams(ui.dp(16),ui.dp(20)))
            content.addView(row,LinearLayout.LayoutParams(-1,-2))
        }
    }
    private fun attachmentOption(item:SheetAction) {
        val row=LinearLayout(activity).apply {
            gravity=Gravity.CENTER_VERTICAL
            minimumHeight=maxOf(ui.dp(48),ui.chatDp(70))
            setPadding(ui.chatDp(18),ui.chatDp(9),ui.chatDp(18),ui.chatDp(9))
            isClickable=true;isFocusable=true;defaultFocusHighlightEnabled=false
            contentDescription=item.title
            background=ui.controlBackground(radius=(30*ui.chatScale).toInt(),frosted=false)
            accessibilityDelegate=object:View.AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(host:View,info:android.view.accessibility.AccessibilityNodeInfo) {
                    super.onInitializeAccessibilityNodeInfo(host,info)
                    info.className="android.widget.Button"
                }
            }
            setOnClickListener {dialog.dismiss();item.run()}
        }
        row.addView(ImageView(activity).apply {
            setImageDrawable(ui.icon(item.icon,UiKit.CHAT_INK))
            background=ui.circle(UiKit.CHAT_ATTACHMENT_ICON)
            val inset=ui.chatDp(13)
            setPadding(inset,inset,inset,inset)
            importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
        },LinearLayout.LayoutParams(ui.chatDp(52),ui.chatDp(52)))
        row.addView(ui.text(item.title,18f*ui.chatScale,UiKit.CHAT_INK).apply {
            includeFontPadding=false
            setPadding(0,0,0,0)
            importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
        },LinearLayout.LayoutParams(0,-2,1f).apply {leftMargin=ui.chatDp(14)})
        content.addView(row,LinearLayout.LayoutParams(-1,-2))
    }
    private fun chatMoreOption(item:SheetAction) {
        val color=if(item.danger)UiKit.CHAT_DELETE else UiKit.CHAT_INK
        val row=LinearLayout(activity).apply {
            gravity=Gravity.CENTER_VERTICAL
            minimumHeight=maxOf(ui.dp(48),ui.chatDp(56))
            setPadding(ui.chatDp(28),ui.chatDp(10),ui.chatDp(28),ui.chatDp(10))
            isClickable=true;isFocusable=true;defaultFocusHighlightEnabled=false
            contentDescription=item.title
            background=ui.controlBackground(radius=(20*ui.chatScale).toInt(),frosted=false)
            accessibilityDelegate=object:View.AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(host:View,info:android.view.accessibility.AccessibilityNodeInfo) {
                    super.onInitializeAccessibilityNodeInfo(host,info)
                    info.className="android.widget.Button"
                }
            }
            setOnClickListener {dialog.dismiss();item.run()}
        }
        row.addView(ImageView(activity).apply {
            setImageDrawable(ui.icon(item.icon,color))
            importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
        },LinearLayout.LayoutParams(ui.chatDp(28),ui.chatDp(28)))
        row.addView(ui.text(item.title,18f*ui.chatScale,color).apply {
            includeFontPadding=false
            setPadding(0,0,0,0)
            importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
        },LinearLayout.LayoutParams(0,-2,1f).apply {leftMargin=ui.chatDp(17)})
        content.addView(row,LinearLayout.LayoutParams(-1,-2))
    }
    /** Fixed-height virtualized content such as a chapter ListView must not live inside our ScrollView. */
    fun replaceScrollable(view:View,height:Int) {val index=panel.indexOfChild(scroller);panel.removeView(scroller);panel.addView(view,index,LinearLayout.LayoutParams(-1,height,1f))}
    private fun positionAttachmentMenu(window:android.view.Window) {
        val frame=Rect()
        activity.window.decorView.getWindowVisibleDisplayFrame(frame)
        val position=IntArray(2)
        anchor?.getLocationOnScreen(position)
        val width=ui.chatDp(299).coerceAtMost((frame.width()-ui.chatDp(32)).coerceAtLeast(1))
        val left=if(anchor!=null)position[0]-ui.chatDp(4) else ui.chatDp(40)
        val bottom=if(anchor!=null)position[1]+anchor.height+ui.chatDp(11) else frame.bottom-ui.dp(14)
        val x=left.coerceIn(frame.left,(frame.right-width).coerceAtLeast(frame.left))
        val y=(frame.bottom-bottom).coerceAtLeast(0)
        val params=window.attributes
        if(params.x!=x || params.y!=y || params.width!=width) {
            params.x=x;params.y=y;params.width=width
            window.attributes=params
        }
    }
    private fun positionChatMoreMenu(window:android.view.Window) {
        val frame=Rect()
        activity.window.decorView.getWindowVisibleDisplayFrame(frame)
        val position=IntArray(2)
        anchor?.getLocationOnScreen(position)
        val width=ui.chatDp(239).coerceAtMost((frame.width()-ui.chatDp(32)).coerceAtLeast(1))
        val right=frame.right-ui.chatDp(16)
        // The menu covers the toolbar capsule at its visible top edge, as in the reference.
        val top=if(anchor!=null)position[1]+(anchor.height-ui.chatDp(52))/2 else frame.top+ui.dp(12)
        val params=window.attributes
        val x=(right-width).coerceAtLeast(frame.left)
        val y=(top-frame.top).coerceAtLeast(0)
        if(params.x!=x || params.y!=y || params.width!=width) {
            params.x=x;params.y=y;params.width=width
            window.attributes=params
        }
    }
    fun show():AlertDialog {
        if(footer.childCount==0)footer.visibility=View.GONE
        dialog.show();dialog.window?.apply{
            if(presentation==SheetPresentation.CHAT_ATTACHMENTS || presentation==SheetPresentation.CHAT_MORE) {
                // Remove AlertDialog's standard content insets so the white surface owns its geometry.
                (panel.parent as? ViewGroup)?.removeView(panel)
                setContentView(panel,ViewGroup.LayoutParams(-1,-2))
                setBackgroundDrawable(panel.background)
                panel.background=null
                val more=presentation==SheetPresentation.CHAT_MORE
                setGravity((if(more)Gravity.TOP else Gravity.BOTTOM) or Gravity.START)
                setLayout(ui.chatDp(if(more)239 else 299),ViewGroup.LayoutParams.WRAP_CONTENT)
                if(more)positionChatMoreMenu(this) else positionAttachmentMenu(this)
                decorView.elevation=ui.chatDp(28).toFloat()
                if(android.os.Build.VERSION.SDK_INT>=28) {
                    decorView.outlineAmbientShadowColor=UiKit.CHAT_ATTACHMENT_SHADOW
                    decorView.outlineSpotShadowColor=UiKit.CHAT_ATTACHMENT_SHADOW
                }
                setDimAmount(0f)
                clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
                decorView.systemUiVisibility=activity.window.decorView.systemUiVisibility and
                    (View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR)
                statusBarColor=Color.TRANSPARENT;navigationBarColor=Color.TRANSPARENT
                if(android.os.Build.VERSION.SDK_INT>=29)isNavigationBarContrastEnforced=false
                dialog.setCanceledOnTouchOutside(true)
                val host=activity.window.decorView
                val reposition=android.view.ViewTreeObserver.OnGlobalLayoutListener {
                    if(more)positionChatMoreMenu(this) else positionAttachmentMenu(this)
                }
                host.viewTreeObserver.addOnGlobalLayoutListener(reposition)
                dialog.setOnDismissListener {
                    if(host.viewTreeObserver.isAlive)host.viewTreeObserver.removeOnGlobalLayoutListener(reposition)
                    anchor?.takeIf{it.isAttachedToWindow}?.apply {
                        if(more && isInTouchMode)clearFocus() else requestFocus()
                    }
                }
                return dialog
            }
            if(presentation==SheetPresentation.READER_CONTENTS) {
                (panel.parent as? ViewGroup)?.removeView(panel)
                setContentView(panel,ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT))
                setBackgroundDrawable(ColorDrawable(background));setLayout(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT)
                setDimAmount(0f);clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS or WindowManager.LayoutParams.FLAG_FULLSCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN)
                if(android.os.Build.VERSION.SDK_INT>=28)attributes=attributes.apply {
                    layoutInDisplayCutoutMode=if(android.os.Build.VERSION.SDK_INT>=30)WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
                if(android.os.Build.VERSION.SDK_INT>=30)setDecorFitsSystemWindows(false)
                @Suppress("DEPRECATION")
                decorView.systemUiVisibility=View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or if(colorsAreDark())0 else View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
                statusBarColor=Color.TRANSPARENT;navigationBarColor=Color.TRANSPARENT
                if(android.os.Build.VERSION.SDK_INT>=29)isNavigationBarContrastEnforced=false
                if(android.os.Build.VERSION.SDK_INT>=30)insetsController?.hide(android.view.WindowInsets.Type.statusBars())
                return dialog
            }
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT));setGravity(Gravity.BOTTOM);setLayout(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT)
            setDimAmount(.26f);setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            if(android.os.Build.VERSION.SDK_INT>=31 && activity.windowManager.isCrossWindowBlurEnabled) {
                addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                attributes=attributes.apply{blurBehindRadius=ui.dp(16)}
                setDimAmount(.18f)
            }
            // A dialog needs its own resizeable window: inherited immersive flags place its bottom behind the IME.
            clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)
            decorView.systemUiVisibility=activity.window.decorView.systemUiVisibility and (View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR)
            statusBarColor=background;navigationBarColor=background
        };return dialog
    }
}
