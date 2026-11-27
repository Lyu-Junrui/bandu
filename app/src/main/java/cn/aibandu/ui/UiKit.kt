package cn.aibandu.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.StateListDrawable
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import cn.aibandu.reader.ReadingColors
import kotlin.math.roundToInt

enum class Action { PRIMARY, TONAL, TEXT, DANGER }

/** The app's visual language; native widgets retain focus, keyboard and accessibility behavior. */
class UiKit(private val context: Context) {
    private val readingTypeface by lazy {
        Typeface.createFromAsset(context.assets, "fonts/NotoSerifSC-Regular.otf")
    }
    val chatScale: Float get() = (context.resources.configuration.screenWidthDp / 421.333f).coerceAtMost(1f)
    fun chatDp(value: Int) = (value * chatScale * context.resources.displayMetrics.density).roundToInt()
    val chatControlSize: Int get() = maxOf(dp(48), chatDp(52))
    val chatToolbarHeight: Int get() = dp(12) + chatControlSize
    fun chatFade(top: Boolean): GradientDrawable {
        val clear = CHAT_EDGE and 0x00ffffff
        fun tint(color: Int, alpha: Int) = (color and 0x00ffffff) or (alpha shl 24)
        // Shared by the discussion and its history so white controls sit on the same gray-white fog.
        val colors = if (top)
            intArrayOf(tint(CHAT_EDGE, 224), tint(CHAT_FOG, 153), clear)
        else intArrayOf(clear, tint(CHAT_EDGE, 102), tint(CHAT_EDGE, 224), tint(CHAT_EDGE, 219))
        return GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, colors)
    }
    fun chatText(value: String) = text(value, 20f * chatScale, CHAT_INK).apply {
        includeFontPadding = false
        setPadding(0, 0, 0, 0)
        if (android.os.Build.VERSION.SDK_INT >= 28) isFallbackLineSpacing = false
        val metrics = paint.fontMetricsInt
        val height = (textSize * CHAT_LINE_HEIGHT).roundToInt()
        setLineSpacing((height - metrics.descent + metrics.ascent).toFloat(), 1f)
    }

    fun chatToolbar(onHistory: () -> Unit, onNew: () -> Unit,
        onMore: (View) -> Unit) = LinearLayout(context).apply {
        val target = chatControlSize
        val inset = (target - chatDp(52)) / 2
        gravity = Gravity.CENTER_VERTICAL
        setPadding(chatDp(16) - inset, dp(12), chatDp(16) - inset * 2, 0)
        clipChildren = false
        clipToPadding = false
        addView(iconButton("chat-history", "本书讨论历史", onHistory).apply {
            styleIconButton(this, "chat-history", CHAT_INK, 28, chatScale)
            background = InsetDrawable(controlBackground(WHITE, 26, circle = true, frosted = false), inset)
        }, LinearLayout.LayoutParams(target, target))
        addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        val actions = LinearLayout(context).apply {
            background = InsetDrawable(surface(WHITE, 26), inset * 2, inset, inset * 2, inset)
            setPadding(0, 0, 0, 0)
            clipToOutline = true
        }
        listOf(
            Triple("chat-new", "新开对话", onNew),
            Triple("more-vertical", "更多", { onMore(actions.getChildAt(1)) })
        ).forEach { (icon, label, action) ->
            actions.addView(iconButton(icon, label, action).apply {
                styleIconButton(this, icon, CHAT_INK, 28, chatScale)
                background = controlBackground(radius = 26, frosted = false)
            }, LinearLayout.LayoutParams(target, target))
        }
        addView(actions)
    }

    fun readingCircle(label: String, description: String, action: () -> Unit): Button =
        button(label, Action.TEXT, action = action).apply {
            contentDescription = description
            textSize = if (label == "AI") 25f else 27f
            typeface = readingTypeface
            includeFontPadding = false
            letterSpacing = if (label == "AI") .025f else 0f
            setSingleLine()
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(dp(54), dp(54))
            styleReadingCircle(this)
        }

    fun styleReadingCircle(button: Button, night: Boolean = false) {
        button.setTextColor(stateColors(Color.WHITE))
        button.background = controlBackground(if (night) READING_CIRCLE_NIGHT else READING_CIRCLE, 27, circle = true)
        button.elevation = 0f
    }

    fun dp(value: Int)=(value*context.resources.displayMetrics.density).toInt()
    fun surface(color: Int=WHITE,radius: Int=20,stroke: Boolean=false)=GradientDrawable().apply {
        setColor(color);cornerRadius=dp(radius).toFloat();if(stroke)setStroke(dp(1),LINE)
    }
    /** A quiet translucent surface. Foreground content always stays sharp. */
    fun frostedSurface(fill:Int=WHITE,radius:Int=24,stroke:Boolean=true,circle:Boolean=false,opaque:Boolean=false):GradientDrawable {
        val dark=isDark(fill)
        val top=when(fill) {
            GREEN -> ACCENT_TOP
            WHITE -> Color.argb(if(opaque)255 else 250,255,255,255)
            else -> blend(fill,Color.WHITE,if(dark).035f else .16f)
        }
        val bottom=when(fill) {
            GREEN -> ACCENT_BOTTOM
            WHITE -> Color.argb(if(opaque)255 else 246,248,250,252)
            else -> blend(fill,Color.BLACK,if(dark).025f else .008f)
        }
        return GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,intArrayOf(top,bottom)).apply {
            if(circle)shape=GradientDrawable.OVAL else cornerRadius=dp(radius).toFloat()
            if(stroke) {
                val edge=when {
                    fill==GREEN -> blend(GREEN,Color.WHITE,.18f)
                    dark -> blend(fill,Color.WHITE,.13f)
                    else -> SURFACE_EDGE
                }
                setStroke((context.resources.displayMetrics.density*.55f).roundToInt().coerceAtLeast(1),edge)
            }
        }
    }
    /** Native pressed, keyboard-focus and disabled states share one shape. */
    fun controlBackground(fill:Int=Color.TRANSPARENT,radius:Int=16,circle:Boolean=false,frosted:Boolean=true):RippleDrawable {
        fun flat(color:Int)=surface(color,radius).apply{if(circle)shape=GradientDrawable.OVAL}
        fun material(color:Int):GradientDrawable=if(Color.alpha(color)==0 || !frosted)flat(color) else frostedSurface(color,radius,true,circle)
        val dark=Color.alpha(fill)>0 && isDark(fill)
        val states=StateListDrawable().apply {
            val disabled=if(Color.alpha(fill)==0)Color.TRANSPARENT else blend(fill,if(dark)Color.rgb(74,80,89) else BACKGROUND,.68f)
            addState(intArrayOf(-android.R.attr.state_enabled),material(disabled))
            addState(intArrayOf(android.R.attr.state_focused),material(fill).apply {
                setStroke((context.resources.displayMetrics.density*1.5f).roundToInt().coerceAtLeast(2),if(dark)Color.rgb(153,192,225) else GREEN)
            })
            addState(intArrayOf(),material(fill))
        }
        return RippleDrawable(ColorStateList.valueOf(if(dark)0x28FFFFFF else 0x145B6C83),states,flat(Color.WHITE))
    }
    fun buttonInk(button:Button,tint:Int) {
        button.setTextColor(stateColors(tint))
        button.compoundDrawablesRelative.filterNotNull().forEach{it.colorFilter=PorterDuffColorFilter(tint,PorterDuff.Mode.SRC_IN)}
    }
    private fun stateColors(tint:Int)=ColorStateList(
        arrayOf(intArrayOf(-android.R.attr.state_enabled),intArrayOf()),
        intArrayOf(if(tint==Color.WHITE)MUTED else blend(tint,BACKGROUND,.58f),tint)
    )
    private fun isDark(color:Int)=Color.red(color)*.2126+Color.green(color)*.7152+Color.blue(color)*.0722<145
    private fun blend(from:Int,to:Int,amount:Float)=Color.argb(Color.alpha(from),
        (Color.red(from)+(Color.red(to)-Color.red(from))*amount).roundToInt(),
        (Color.green(from)+(Color.green(to)-Color.green(from))*amount).roundToInt(),
        (Color.blue(from)+(Color.blue(to)-Color.blue(from))*amount).roundToInt())
    fun text(value: String,size: Float=16f,color: Int=INK,bold: Boolean=false)=TextView(context).apply {
        text=value;textSize=size;setTextColor(color);setLineSpacing(dp(3).toFloat(),1f)
        typeface=Typeface.create("sans-serif",if(bold)Typeface.BOLD else Typeface.NORMAL)
        setPadding(0,dp(5),0,dp(5));setTextIsSelectable(false);defaultFocusHighlightEnabled=false
    }
    fun button(value: String,kind: Action=Action.TONAL,icon: String?=null,action: ()->Unit)=object:Button(context) {
        var onLabelChanged:(()->Unit)?=null
        override fun onTextChanged(text:CharSequence?,start:Int,lengthBefore:Int,lengthAfter:Int) {
            super.onTextChanged(text,start,lengthBefore,lengthAfter)
            onLabelChanged?.invoke()
        }
    }.apply {
        defaultFocusHighlightEnabled=false;includeFontPadding=false
        text=value;isAllCaps=false;textSize=14f;typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
        minimumHeight=dp(48);minHeight=dp(48);minWidth=0;minimumWidth=0
        gravity=Gravity.CENTER;setPadding(dp(14),dp(8),dp(14),dp(8));elevation=0f;stateListAnimator=null
        val fill=when(kind){Action.PRIMARY->GREEN;Action.TONAL->SEARCH;Action.TEXT,Action.DANGER->Color.TRANSPARENT}
        val ink=when(kind){Action.PRIMARY->Color.WHITE;Action.TONAL->TOOL;Action.DANGER->RED;Action.TEXT->GREEN}
        setTextColor(stateColors(ink))
        background=controlBackground(fill,16)
        if(icon!=null){setCompoundDrawablesRelativeWithIntrinsicBounds(this@UiKit.icon(icon,ink),null,null,null);compoundDrawablePadding=dp(7)}
        var centeredInlineContent=false
        fun centerInlineContents() {
            if(width<=0)return
            val inlineIcon=compoundDrawablesRelative[0]
            val label=transformationMethod?.getTransformation(text,this) ?: text
            if(inlineIcon==null || label.isEmpty()) {
                if(centeredInlineContent) {
                    centeredInlineContent=false
                    gravity=Gravity.CENTER
                    setPadding(dp(14),paddingTop,dp(14),paddingBottom)
                }
                return
            }
            centeredInlineContent=true
            if(compoundDrawablePadding!=dp(7))compoundDrawablePadding=dp(7)
            val minimumInset=dp(14)
            val labelWidth=kotlin.math.ceil(android.text.Layout.getDesiredWidth(label,paint).toDouble()).toInt()
            val contentWidth=inlineIcon.bounds.width()+compoundDrawablePadding+labelWidth
            val multiline=label.contains('\n') || contentWidth>width-minimumInset*2
            // Desired width stays independent of the previous layout and its wrapping.
            val inset=if(multiline || layoutParams?.width==ViewGroup.LayoutParams.WRAP_CONTENT)minimumInset
                else ((width-contentWidth)/2).coerceAtLeast(minimumInset)
            val contentGravity=Gravity.CENTER_VERTICAL or Gravity.START
            if(gravity!=contentGravity)gravity=contentGravity
            if(paddingLeft!=inset || paddingRight!=inset)
                setPadding(inset,paddingTop,inset,paddingBottom)
        }
        addOnLayoutChangeListener { _,_,_,_,_,_,_,_,_ -> centerInlineContents() }
        onLabelChanged=::centerInlineContents
        setOnClickListener{action()}
    }
    fun iconButton(name: String,description: String,action: ()->Unit)=button("",Action.TEXT,action=action).apply {
        contentDescription=description
        background=InsetDrawable(controlBackground(radius=20,circle=true),dp(4))
        layoutParams=LinearLayout.LayoutParams(dp(48),dp(48))
        styleIconButton(this,name)
    }
    fun styleIconButton(button:Button,name:String,tint:Int=TOOL,size:Int=24,scale:Float=1f) {
        button.text=""
        button.includeFontPadding=false
        button.compoundDrawablePadding=0
        button.gravity=Gravity.CENTER
        val pixels = (dp(size) * scale).roundToInt()
        val drawable=icon(name,tint).apply{setBounds(0,0,pixels,pixels)}
        button.setCompoundDrawablesRelative(drawable,null,null,null)
        // Several reader controls expand to equal-width cells. Recenter at their actual bounds.
        button.removeOnLayoutChangeListener(centerIcon)
        button.addOnLayoutChangeListener(centerIcon)
        centerIcon(button)
    }
    private val centerIcon=View.OnLayoutChangeListener { view,_,_,_,_,_,_,_,_ -> centerIcon(view as Button) }
    private fun centerIcon(button:Button) {
        val drawable=button.compoundDrawablesRelative[0]?:return
        val horizontal=((button.width-drawable.bounds.width())/2).coerceAtLeast(0)
        val vertical=((button.height-drawable.bounds.height())/2).coerceAtLeast(0)
        if(button.paddingLeft!=horizontal || button.paddingTop!=vertical)
            button.setPadding(horizontal,vertical,horizontal,vertical)
    }
    fun icon(name: String,color: Int=GREEN): Drawable=LineIcon(name,color,dp(20))
    fun circle(fill: Int=WHITE,stroke: Boolean=false)=GradientDrawable().apply {
        shape=GradientDrawable.OVAL;setColor(fill);if(stroke)setStroke(dp(1),LINE)
    }
    fun outline(radius: Int=16,fill: Int=WHITE)=GradientDrawable().apply {
        setColor(fill);cornerRadius=dp(radius).toFloat();setStroke(dp(1),LINE)
    }
    /** Shared round media and send control, with the caller owning its touch-target size. */
    fun iconCircle(name: String,description: String,fill: Int=GREEN,tint: Int=Color.WHITE,action: ()->Unit)=ImageButton(context).apply {
        contentDescription=description;isClickable=true;isFocusable=true;scaleType=ImageView.ScaleType.CENTER
        defaultFocusHighlightEnabled=false;elevation=0f;stateListAnimator=null
        background=controlBackground(fill,circle=true)
        setImageDrawable(icon(name,tint).apply{setBounds(0,0,dp(19),dp(19))})
        setPadding(0,0,0,0);setOnClickListener{action()}
    }
    /** Low-emphasis inline action under a message (copy, retry, open note). */
    fun small(value: String,iconName: String?=null,action: ()->Unit)=TextView(context).apply {
        text=value;textSize=13f;setTextColor(MUTED);gravity=Gravity.CENTER_VERTICAL
        setPadding(dp(9),dp(9),dp(9),dp(9));minHeight=dp(48);isClickable=true;isFocusable=true
        defaultFocusHighlightEnabled=false;background=controlBackground(radius=10)
        if(iconName!=null){setCompoundDrawablesRelativeWithIntrinsicBounds(icon(iconName,MUTED).apply{setBounds(0,0,dp(15),dp(15))},null,null,null);compoundDrawablePadding=dp(4)}
        setOnClickListener{action()}
    }
    /** Suggestion capsule for an empty conversation. */
    fun pill(value: String,action: ()->Unit)=TextView(context).apply {
        text=value;textSize=15f;setTextColor(INK);gravity=Gravity.CENTER_VERTICAL
        setPadding(dp(16),dp(13),dp(16),dp(13));minHeight=dp(48);isClickable=true;isFocusable=true
        defaultFocusHighlightEnabled=false;background=controlBackground(WHITE,20)
        setOnClickListener{action()}
    }
    fun groupLabel(value: String)=text(value,12f,GREEN,true).apply {letterSpacing=.06f;setPadding(dp(4),dp(16),dp(4),dp(2))}
    fun tap(radius: Int=14)=controlBackground(radius=radius)
    // The settings reference is 1264px wide at three pixels per reference point.
    val settingsScale: Float get() = (context.resources.configuration.screenWidthDp / (1264f / 3f)).coerceAtMost(1f)
    fun settingsDp(value: Float) = (value * settingsScale * context.resources.displayMetrics.density).roundToInt()
    fun settingsHeader(title: String, onBack: ()->Unit)=FrameLayout(context).apply {
        minimumHeight=maxOf(dp(48),settingsDp(64f))
        setBackgroundColor(SETTINGS_BACKGROUND)
        elevation=settingsDp(0.5f).toFloat()
        addView(text(title,18.5f * settingsScale,SETTINGS_TITLE).apply {
            gravity=Gravity.CENTER
            includeFontPadding=false
            typeface=Typeface.create("sans-serif",Typeface.BOLD)
            setPadding(settingsDp(64f),settingsDp(12f),settingsDp(64f),settingsDp(12f))
            if(android.os.Build.VERSION.SDK_INT>=28)isAccessibilityHeading=true
        },FrameLayout.LayoutParams(-1,-2,Gravity.CENTER))
        addView(iconButton("reader-back","返回",onBack).apply {
            styleIconButton(this,"reader-back",TOOL,28,settingsScale)
        },FrameLayout.LayoutParams(dp(48),dp(48),Gravity.START or Gravity.CENTER_VERTICAL).apply {
            marginStart=maxOf(0,settingsDp(29f) - dp(24))
        })
    }
    fun settingsGroup(parent: LinearLayout)=LinearLayout(context).apply {
        orientation=LinearLayout.VERTICAL
        val radius=settingsDp(14f).toFloat()
        background=GradientDrawable().apply {
            setColor(WHITE)
            cornerRadius=radius
        }
        clipToOutline=true
        parent.addView(this,LinearLayout.LayoutParams(-1,-2).apply {bottomMargin=settingsDp(14f)})
    }
    fun settingsContent(parent: LinearLayout): LinearLayout {
        val content=LinearLayout(context).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(settingsDp(21f),settingsDp(14f),settingsDp(21f),settingsDp(20f))
        }
        val scroll=ScrollView(context).apply {
            isFillViewport=true
            addView(content)
        }
        parent.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
        return content
    }
    fun settingsFormGroup(parent: LinearLayout)=settingsGroup(parent).apply {
        setPadding(settingsDp(19f),settingsDp(8f),settingsDp(19f),settingsDp(12f))
    }
    fun settingsLabel(parent: LinearLayout,title: String)=text(title,15f * settingsScale,SETTINGS_INK).apply {
        setPadding(0,settingsDp(14f),0,settingsDp(8f))
        parent.addView(this)
    }
    fun settingsField(parent: LinearLayout,title: String,value: String,hintText: String="",password: Boolean=false): EditText {
        val label=settingsLabel(parent,title)
        val field=input(EditText(context)).apply {
            id=View.generateViewId()
            label.labelFor=id
            setText(value)
            hint=hintText
            contentDescription=title
            isSingleLine=true
            inputType=android.text.InputType.TYPE_CLASS_TEXT or if(password)android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD else 0
            textSize=17f * settingsScale
            setTextColor(SETTINGS_INK)
            background=controlBackground(SETTINGS_BACKGROUND,10,frosted=false)
        }
        if(password) {
            val row=LinearLayout(context).apply {gravity=Gravity.CENTER_VERTICAL}
            row.addView(field,LinearLayout.LayoutParams(0,-2,1f))
            var visible=false
            row.addView(button("显示",Action.TEXT) {
                visible=!visible
                val position=field.selectionStart.coerceAtLeast(0)
                field.transformationMethod=if(visible)null else android.text.method.PasswordTransformationMethod.getInstance()
                field.setSelection(position.coerceAtMost(field.length()))
                (row.getChildAt(1) as Button).apply {
                    text=if(visible)"隐藏" else "显示"
                    contentDescription=if(visible)"隐藏$title" else "显示$title"
                }
            }.apply {
                contentDescription="显示$title"
                textSize=14f * settingsScale
                setPadding(dp(8),0,dp(8),0)
            },LinearLayout.LayoutParams(-2,-2))
            parent.addView(row,LinearLayout.LayoutParams(-1,-2))
        } else parent.addView(field,LinearLayout.LayoutParams(-1,-2))
        return field
    }
    fun settingsRow(parent: LinearLayout,title: String,action: ()->Unit)=button(title,Action.TEXT,action=action).apply {
        textSize=18f * settingsScale
        typeface=Typeface.create("sans-serif",Typeface.NORMAL)
        setTextColor(stateColors(SETTINGS_INK))
        gravity=Gravity.START or Gravity.CENTER_VERTICAL
        minimumHeight=maxOf(dp(48),settingsDp(65.4f))
        minHeight=minimumHeight
        if(android.os.Build.VERSION.SDK_INT>=28)isFallbackLineSpacing=false
        setPadding(settingsDp(19f),settingsDp(15f),settingsDp(17f),settingsDp(15f))
        background=controlBackground(radius=0,frosted=false)
        val arrow=icon("settings-chevron",SETTINGS_CHEVRON).apply {
            setBounds(0,0,settingsDp(16f),settingsDp(20f))
        }
        setCompoundDrawablesRelative(null,null,arrow,null)
        compoundDrawablePadding=settingsDp(12f)
        contentDescription=title
        parent.addView(this,LinearLayout.LayoutParams(-1,-2))
    }
    fun settingsAction(parent: LinearLayout,title: String,kind: Action=Action.TEXT,action: ()->Unit)=settingsRow(parent,title,action).apply {
        setCompoundDrawablesRelative(null,null,null,null)
        setTextColor(stateColors(when(kind) {
            Action.DANGER -> RED
            Action.PRIMARY -> GREEN
            else -> SETTINGS_INK
        }))
    }
    fun card(parent: LinearLayout,color: Int=WHITE): LinearLayout=LinearLayout(context).apply {
        orientation=LinearLayout.VERTICAL;background=frostedSurface(color);setPadding(dp(18),dp(16),dp(18),dp(16))
        parent.addView(this,LinearLayout.LayoutParams(-1,-2).apply {setMargins(0,dp(8),0,dp(8))})
    }
    fun input(view: EditText): EditText=view.apply {
        textSize=16f;setTextColor(INK);setHintTextColor(MUTED);setPadding(dp(15),dp(13),dp(15),dp(13))
        background=controlBackground(WHITE,16);minimumHeight=dp(52)
    }
    fun divider(parent: LinearLayout,insetStart:Int=0,spacing:Int=8) {
        parent.addView(View(context).apply{setBackgroundColor(LINE)},LinearLayout.LayoutParams(-1,dp(1)).apply{
            marginStart=dp(insetStart);topMargin=dp(spacing);bottomMargin=dp(spacing)
        })
    }
    fun caption(parent: LinearLayout,title: String,body: String?=null) {
        parent.addView(text(title,20f,INK,true).apply{setPadding(0,dp(18),0,dp(6))})
        if(body!=null)parent.addView(text(body,13f,MUTED))
    }
    fun empty(parent:LinearLayout,iconName:String,title:String,detail:String) {
        val box=card(parent).apply{gravity=Gravity.CENTER_HORIZONTAL;setPadding(dp(24),dp(36),dp(24),dp(36))}
        box.addView(ImageView(context).apply{setImageDrawable(icon(iconName));background=circle(TINT);setPadding(dp(16),dp(16),dp(16),dp(16));importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO},LinearLayout.LayoutParams(dp(60),dp(60)))
        box.addView(text(title,21f,INK,true).apply{gravity=Gravity.CENTER;setPadding(0,dp(20),0,dp(8))})
        box.addView(text(detail,14f,MUTED).apply{gravity=Gravity.CENTER})
    }
    fun badge(value:String)=text(value,11.5f,GREEN,true).apply{background=surface(TINT,8);setPadding(dp(9),dp(5),dp(9),dp(5))}
    fun navigationItem(name:String,label:String,selected:Boolean,action:()->Unit)=button(label,Action.TEXT,action=action).apply {
        val tint=if(selected)GREEN else MUTED
        val iconName=if(selected && name in listOf("shelf","user","listen","book","chat","note"))"$name-filled" else name
        val drawable=icon(iconName,tint).apply{setBounds(0,0,dp(27),dp(27))}
        setCompoundDrawablesRelative(null,drawable,null,null)
        compoundDrawablePadding=dp(5)
        setSingleLine()
        ellipsize=TextUtils.TruncateAt.END
        gravity=Gravity.TOP or Gravity.CENTER_HORIZONTAL
        minimumHeight=dp(72);textSize=12f;setTextColor(stateColors(tint))
        typeface=Typeface.create(if(selected)"sans-serif-medium" else "sans-serif",Typeface.NORMAL)
        contentDescription=label;isSelected=selected;background=InsetDrawable(tap(18),dp(4),dp(4),dp(4),dp(4))
        fun centerContents() {
            val metrics=paint.fontMetricsInt
            val labelHeight=layout?.height ?: (metrics.descent-metrics.ascent)
            val iconHeight=compoundDrawablesRelative[1]?.bounds?.height() ?: 0
            val blockHeight=iconHeight+compoundDrawablePadding+labelHeight
            val inset=((height-blockHeight)/2).coerceAtLeast(0)
            if(paddingLeft!=0 || paddingTop!=inset || paddingRight!=0 || paddingBottom!=inset)
                setPadding(0,inset,0,inset)
        }
        // TOP keeps the drawable and label together. CENTER would center only the label's remainder.
        addOnLayoutChangeListener { _,_,_,_,_,_,_,_,_ -> centerContents() }
        centerContents()
    }
    companion object {
        val READING_CIRCLE=Color.rgb(72,100,124)
        val READING_CIRCLE_NIGHT=Color.rgb(58,76,92)
        val CHAT_BUBBLE=Color.rgb(235,241,253)
        val CHAT_BACKGROUND=Color.rgb(252,252,252)
        val CHAT_EDGE=Color.rgb(247,247,247)
        val CHAT_FOG=Color.rgb(239,239,239)
        val CHAT_DIVIDER=Color.rgb(221,221,221)
        val CHAT_SCOPE_TRACK=Color.rgb(239,239,239)
        val CHAT_ATTACHMENT_ICON=Color.rgb(232,232,232)
        val CHAT_ATTACHMENT_SHADOW=0x80000000.toInt()
        const val CHAT_LINE_HEIGHT=1.5333333f
        val CHAT_INK=Color.rgb(15,15,15)
        val CHAT_ACTION=Color.rgb(143,143,143)
        val CHAT_DELETE=0xffe60033.toInt()
        val CHAT_SEND=0xff3467eb.toInt()
        val HISTORY_SCRIM=0x80000000.toInt()
        val SETTINGS_BACKGROUND=Color.rgb(244,245,247)
        val SETTINGS_INK=Color.rgb(35,40,49)
        val SETTINGS_TITLE=Color.rgb(55,60,69)
        val SETTINGS_CHEVRON=Color.rgb(135,141,150)
        val READER_PROGRESS_INK=Color.rgb(32,40,45)
        val READER_PROGRESS_MUTED=Color.rgb(150,151,153)
        val READER_PROGRESS_TRACK=Color.rgb(248,249,249)
        val READER_PROGRESS_READ=Color.rgb(237,238,238)
        val READER_PROGRESS_THUMB_EDGE=Color.rgb(219,221,221)
        val READER_PROGRESS_LINE=Color.rgb(235,236,237)
        val CONTENTS_COLORS=ReadingColors("#F4F5F7","#37383A","#9B9D9F","#E9EAEC")
        val CONTENTS_TOOL=Color.rgb(98,101,104)
        val CONTENTS_BLUE=Color.rgb(40,138,209)
        val CONTENTS_LINE=Color.rgb(228,230,233)
        val CONTENTS_NIGHT_TAB=Color.rgb(63,73,67)
        val BACKGROUND=Color.rgb(242,243,245)
        val WHITE=Color.rgb(255,255,255)
        val INK=Color.rgb(35,40,49)
        val MUTED=Color.rgb(99,107,119)
        val TOOL=Color.rgb(94,101,112)
        val SEARCH=Color.rgb(233,236,240)
        val GREEN=Color.rgb(35,110,169)
        val ACCENT_TOP=Color.rgb(40,115,177)
        val ACCENT_BOTTOM=Color.rgb(33,105,165)
        val TINT=Color.rgb(234,240,247)
        val LINE=Color.rgb(226,230,235)
        val SURFACE_EDGE=Color.rgb(228,232,237)
        val RED=Color.rgb(202,67,67)
    }
}
