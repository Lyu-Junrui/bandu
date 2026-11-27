package cn.aibandu

import android.app.Activity
import android.app.AlertDialog
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*

/** Bottom settings sheet with live page preview supplied by the underlying reader. */
class ReadingSettingsDialog(private val activity:Activity,initial:ReadingPreferences,private val onChange:(ReadingPreferences)->Unit) {
    private val ui=UiKit(activity)
    private var value=initial
    private val labels=mutableListOf<TextView>()
    private val choices=mutableListOf<Pair<Button,()->Boolean>>()
    private val choiceRows=mutableListOf<LinearLayout>()
    private lateinit var dialog:AlertDialog
    private lateinit var font:SeekBar
    private lateinit var brightness:SeekBar
    private var closeButton:Button?=null
    private var pageMode=false
    private val sample=ui.text("把时光，留给阅读。",20f).apply{gravity=Gravity.CENTER;setPadding(0,ui.dp(12),0,ui.dp(16))}
    private val fontLabel=ui.text("字号",13f)
    private var panel=LinearLayout(activity).apply{orientation=LinearLayout.VERTICAL;setPadding(ui.dp(22),ui.dp(12),ui.dp(22),ui.dp(8))}
    private var pageContent:LinearLayout?=null
    private val serif by lazy{Typeface.createFromAsset(activity.assets,"fonts/NotoSerifSC-Regular.otf")}
    private fun heading(text:String) {
        if(pageMode) {
            panel=ui.settingsFormGroup(pageContent!!)
            labels.add(ui.settingsLabel(panel,text))
        } else panel.addView(ui.text(text,12f).also{labels.add(it)}.apply{setPadding(0,ui.dp(12),0,ui.dp(5))})
    }
    private fun save(next:ReadingPreferences) {value=next;onChange(value);refresh()}
    private fun options(items:List<Pair<String,()->Boolean>>,select:(Int)->Unit) {
        val row=LinearLayout(activity).apply{gravity=Gravity.CENTER_VERTICAL;setPadding(ui.dp(3),ui.dp(3),ui.dp(3),ui.dp(3))}
        choiceRows.add(row)
        items.forEachIndexed{index,(title,selected)->
            val b=ui.button(title,Action.TEXT){select(index)}.apply{textSize=if(pageMode)16f*ui.settingsScale else 13f;setPadding(ui.dp(3),ui.dp(7),ui.dp(3),ui.dp(7));minimumHeight=ui.dp(48)}
            choices.add(b to selected);row.addView(b,LinearLayout.LayoutParams(0,if(pageMode)-2 else ui.dp(48),1f).apply{setMargins(ui.dp(3),0,ui.dp(3),0)})
        };panel.addView(row)
    }
    private fun slider(description:String,maxValue:Int,start:Int,onStop:(Int)->Unit)=SeekBar(activity).apply {
        max=maxValue;progress=start;contentDescription=description;minimumHeight=ui.dp(48)
        setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar:SeekBar?,position:Int,fromUser:Boolean){if(description=="阅读字号，14到34"){fontLabel.text="字号  ${position+14}";sample.textSize=(position+14).toFloat()}}
            override fun onStartTrackingTouch(bar:SeekBar?){}
            override fun onStopTrackingTouch(bar:SeekBar?){onStop(progress)}
        })
    }
    fun show(asPage:Boolean=false):AlertDialog {
        pageMode=asPage
        val page=if(asPage)SettingsPageDialog(activity,"阅读外观") else null
        if(page!=null) {
            pageContent=page.content
            panel=ui.settingsFormGroup(page.content)
            fontLabel.textSize=15f*ui.settingsScale
        } else {
            panel.addView(View(activity).apply{background=ui.surface(value.colors.surfaceInt,3);importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO},LinearLayout.LayoutParams(ui.dp(32),ui.dp(4)).apply{gravity=Gravity.CENTER_HORIZONTAL;bottomMargin=ui.dp(10)})
            val header=LinearLayout(activity).apply{gravity=Gravity.CENTER_VERTICAL}
            header.addView(ui.text("阅读设置",21f,bold=true).also{labels.add(it)},LinearLayout.LayoutParams(0,-2,1f))
            header.addView(ui.iconButton("close","关闭阅读设置"){dialog.dismiss()}.also{closeButton=it})
            panel.addView(header)
        }
        panel.addView(sample);labels.add(sample)
        options(listOf("书页宋体" to {value.fontFamily=="serif"},"系统黑体" to {value.fontFamily=="sans"})){save(value.copy(fontFamily=if(it==0)"serif" else "sans"))}
        labels.add(fontLabel);panel.addView(fontLabel.apply{setPadding(0,ui.dp(12),0,0)})
        font=slider("阅读字号，14到34",20,value.fontSize-14){save(value.copy(fontSize=it+14))};panel.addView(font)
        heading("行距与段距")
        val lines=listOf(1.5 to 0.4,1.8 to 0.65,2.1 to 1.0)
        options(listOf("紧凑","适中","宽松").mapIndexed{i,s->s to {value.lineHeight==lines[i].first}}){save(value.copy(lineHeight=lines[it].first,paragraphSpacing=lines[it].second))}
        heading("页边留白")
        val margins=listOf(16,24,32)
        options(listOf("窄","适中","宽").mapIndexed{i,s->s to {value.margin==margins[i]}}){save(value.copy(margin=margins[it]))}
        heading("阅读背景")
        val themes=listOf("white","paper","green","night")
        options(listOf("原色","暖纸","浅绿","夜间").mapIndexed{i,s->s to {value.theme==themes[i]}}){save(value.copy(theme=themes[it]))}
        heading("屏幕亮度")
        brightness=slider("阅读亮度",95,if(value.brightness<0)45 else (value.brightness*100).toInt()-5){save(value.copy(brightness=(it+5)/100f))}
        panel.addView(brightness)
        val system=CheckBox(activity).apply{text="亮度跟随系统";textSize=13f;isChecked=value.brightness<0;minimumHeight=ui.dp(48);setOnCheckedChangeListener{_,checked->brightness.isEnabled=!checked;save(value.copy(brightness=if(checked)-1f else (brightness.progress+5)/100f))}}
        labels.add(system);panel.addView(system);brightness.isEnabled=value.brightness>=0
        val fullscreen=Switch(activity).apply{text="沉浸全屏";textSize=14f;isChecked=value.fullscreen;minimumHeight=ui.dp(48);setOnCheckedChangeListener{_,checked->save(value.copy(fullscreen=checked))}}
        labels.add(fullscreen);panel.addView(fullscreen)
        fun complete() {
            // Commit keyboard/accessibility/programmatic slider changes too.
            save(value.copy(fontSize=font.progress+14,brightness=if(system.isChecked)-1f else (brightness.progress+5)/100f))
        }
        if(page!=null) {
            system.textSize=16f*ui.settingsScale
            fullscreen.textSize=16f*ui.settingsScale
            dialog=page.dialog
            page.action("完成",true){dialog.dismiss()}
            dialog.setOnDismissListener{complete()}
            page.show()
            refresh()
            return dialog
        }
        val scroll=ScrollView(activity).apply{isVerticalScrollBarEnabled=false;defaultFocusHighlightEnabled=false;addView(panel)}
        val height=(activity.resources.displayMetrics.heightPixels*.72).toInt()
        val wrapper=LinearLayout(activity).apply{orientation=LinearLayout.VERTICAL;addView(scroll,LinearLayout.LayoutParams(-1,height))}
        dialog=AlertDialog.Builder(activity).setView(wrapper).setPositiveButton("完成"){_,_->complete()}.create()
        dialog.setOnDismissListener{onChange(value)}
        dialog.show();dialog.window?.apply{setGravity(Gravity.BOTTOM);setLayout(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);setDimAmount(.2f)}
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.apply{minimumHeight=ui.dp(48);textSize=15f;isAllCaps=false;setPadding(ui.dp(24),ui.dp(10),ui.dp(24),ui.dp(10));defaultFocusHighlightEnabled=false}
        refresh();return dialog
    }
    private fun refresh() {
        if(!::dialog.isInitialized)return
        val colors=value.colors
        labels.forEach{it.setTextColor(if(pageMode)UiKit.SETTINGS_INK else colors.inkInt)}
        fontLabel.text="字号  ${font.progress+14}";sample.textSize=(font.progress+14).toFloat();sample.typeface=if(value.fontFamily=="serif")serif else Typeface.create("sans-serif",Typeface.NORMAL)
        if(pageMode) {
            sample.setTextColor(colors.inkInt)
            sample.background=ui.surface(colors.backgroundInt,10)
        }
        val accent=if(!pageMode && value.theme=="night")colors.inkInt else UiKit.GREEN
        val sliderInk=ColorStateList(arrayOf(intArrayOf(-android.R.attr.state_enabled),intArrayOf()),intArrayOf(if(pageMode)UiKit.MUTED else colors.mutedInt,accent))
        val track=if(pageMode || value.theme=="white")UiKit.LINE else colors.surfaceInt
        listOf(font,brightness).forEach{it.progressTintList=sliderInk;it.thumbTintList=sliderInk;it.progressBackgroundTintList=ColorStateList.valueOf(track)}
        val tray=if(pageMode)UiKit.SETTINGS_BACKGROUND else if(value.theme=="white")UiKit.SEARCH else colors.backgroundInt
        val selectedFill=if(pageMode || value.theme=="white")UiKit.WHITE else colors.surfaceInt
        choiceRows.forEach{it.background=ui.surface(tray,18)}
        choices.forEach{(button,selected)->
            val active=selected()
            button.setTextColor(if(active)accent else if(pageMode)UiKit.SETTINGS_INK else colors.inkInt)
            button.background=ui.controlBackground(if(active)selectedFill else Color.TRANSPARENT,15)
            button.isSelected=active
        }
        closeButton?.let{ui.styleIconButton(it,"close",colors.mutedInt,22)}
        if(pageMode)return
        panel.setBackgroundColor(Color.TRANSPARENT)
        dialog.window?.setBackgroundDrawable(ui.frostedSurface(colors.backgroundInt,24))
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.apply{setTextColor(accent);background=ui.controlBackground(selectedFill,16)}
        dialog.window?.apply {
            clearFlags(android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN or android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)
            decorView.systemUiVisibility=activity.window.decorView.systemUiVisibility and
                (View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR)
        }
    }
}
