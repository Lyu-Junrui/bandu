package cn.aibandu.ui

import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import cn.aibandu.R

internal fun startupView(context: Context, ui: UiKit): View {
    val page=LinearLayout(context).apply {
        orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER
        setBackgroundColor(UiKit.BACKGROUND);setPadding(ui.dp(28),ui.dp(24),ui.dp(28),ui.dp(24))
        fitsSystemWindows=true
    }
    val brand=LinearLayout(context).apply {
        orientation=LinearLayout.VERTICAL
        gravity=Gravity.CENTER_HORIZONTAL
    }
    val brandTypeface=Typeface.createFromAsset(context.assets,"fonts/NotoSerifSC-Regular.otf")
    brand.addView(ImageView(context).apply {
        setImageResource(R.drawable.logo_mark)
        scaleType=ImageView.ScaleType.FIT_CENTER
        importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
    },LinearLayout.LayoutParams(ui.dp(92),ui.dp(92)))
    brand.addView(ui.text(context.getString(R.string.app_name),36f,UiKit.GREEN).apply {
        letterSpacing=.12f;gravity=Gravity.CENTER
        typeface=Typeface.create(brandTypeface,Typeface.BOLD)
        includeFontPadding=false;setPadding(0,0,0,0);setLineSpacing(0f,1f)
    },LinearLayout.LayoutParams(-1,-2).apply{topMargin=ui.dp(22)})
    brand.addView(ui.text(context.getString(R.string.brand_tagline),14f,UiKit.MUTED).apply {
        letterSpacing=.04f;gravity=Gravity.CENTER
        typeface=brandTypeface
        includeFontPadding=false;setPadding(0,0,0,0);setLineSpacing(0f,1.15f)
    },LinearLayout.LayoutParams(-1,-2).apply{topMargin=ui.dp(12)})
    val content=LinearLayout(context).apply {
        orientation=LinearLayout.VERTICAL
        // Share spare height around the brand so short screens can still scroll naturally.
        addView(View(context),LinearLayout.LayoutParams(-1,0,.4f))
        addView(brand,LinearLayout.LayoutParams(-1,-2))
        addView(View(context),LinearLayout.LayoutParams(-1,0,.6f))
    }
    val scroll=ScrollView(context).apply{isFillViewport=true;defaultFocusHighlightEnabled=false;addView(content)}
    page.addView(scroll,LinearLayout.LayoutParams(-1,-1))
    return page
}
