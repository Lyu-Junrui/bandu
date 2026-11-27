package cn.aibandu.ui

import android.app.Activity
import android.app.AlertDialog
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.LinearLayout

/** Settings subpages share the menu's header, safe areas and scrollable groups. */
class SettingsPageDialog(private val activity:Activity,title:String) {
    private val ui=UiKit(activity)
    private val root=LinearLayout(activity).apply {
        orientation=LinearLayout.VERTICAL
        setBackgroundColor(UiKit.SETTINGS_BACKGROUND)
        isFocusableInTouchMode=true
    }
    val dialog:AlertDialog=AlertDialog.Builder(activity).create()
    val content:LinearLayout
    private val footer=LinearLayout(activity).apply {
        orientation=LinearLayout.VERTICAL
        setPadding(ui.settingsDp(21f),ui.settingsDp(8f),ui.settingsDp(21f),ui.settingsDp(14f))
    }
    private var actions:LinearLayout?=null
    private var bottomInset=0
    init {
        root.addView(ui.settingsHeader(title){dialog.dismiss()})
        content=ui.settingsContent(root)
        root.addView(footer)
        root.setOnApplyWindowInsetsListener { view,insets ->
            if(Build.VERSION.SDK_INT>=30) {
                val safe=insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                val keyboard=insets.getInsets(WindowInsets.Type.ime())
                view.setPadding(safe.left,maxOf(safe.top,ui.settingsDp(48f)),safe.right,maxOf(safe.bottom,keyboard.bottom))
            } else {
                bottomInset=insets.systemWindowInsetBottom
                view.setPadding(insets.systemWindowInsetLeft,maxOf(insets.systemWindowInsetTop,ui.settingsDp(48f)),
                    insets.systemWindowInsetRight,bottomInset)
            }
            insets
        }
        if(Build.VERSION.SDK_INT<30)root.viewTreeObserver.addOnGlobalLayoutListener {
            // Older dialog windows can keep their full bounds while the IME covers the bottom.
            val visible=android.graphics.Rect()
            root.getWindowVisibleDisplayFrame(visible)
            val position=IntArray(2)
            root.getLocationOnScreen(position)
            val covered=(position[1]+root.height-visible.bottom).coerceAtLeast(0)
            val bottom=maxOf(bottomInset,covered)
            if(root.paddingBottom!=bottom)root.setPadding(root.paddingLeft,root.paddingTop,root.paddingRight,bottom)
        }
    }
    fun action(title:String,primary:Boolean=false,action:()->Unit):SettingsPageDialog=apply {
        val group=actions?:ui.settingsGroup(footer).also{actions=it}
        ui.settingsAction(group,title,if(primary)Action.PRIMARY else Action.TEXT,action)
    }
    fun show():AlertDialog {
        if(footer.childCount==0)footer.visibility=View.GONE
        dialog.show()
        dialog.window?.apply {
            setContentView(root,ViewGroup.LayoutParams(-1,-1))
            setBackgroundDrawable(ColorDrawable(UiKit.SETTINGS_BACKGROUND))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT)
            clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND or WindowManager.LayoutParams.FLAG_FULLSCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM)
            addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            if(Build.VERSION.SDK_INT>=30)setDecorFitsSystemWindows(false)
            decorView.systemUiVisibility=View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            statusBarColor=UiKit.SETTINGS_BACKGROUND
            navigationBarColor=UiKit.SETTINGS_BACKGROUND
        }
        root.requestFocus()
        root.requestApplyInsets()
        return dialog
    }
}
