package cn.aibandu.library

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import cn.aibandu.R
import cn.aibandu.ui.UiKit
import org.json.JSONObject
import java.io.File

/** App-owned fallback cover; imported publisher artwork is used only for its own book. */
class BookCoverView(context: Context,book: JSONObject,file: File,onClick: ()->Unit): FrameLayout(context) {
    init {
        val ui=UiKit(context)
        val palette=arrayOf(intArrayOf(0xFF41675B.toInt(),0xFF264E40.toInt()),intArrayOf(0xFFBDA27A.toInt(),0xFF886B4E.toInt()),intArrayOf(0xFF6D8094.toInt(),0xFF435971.toInt()),intArrayOf(0xFF997D77.toInt(),0xFF715653.toInt()))
        val colors=palette[(book.getString("id").hashCode().toLong().let {kotlin.math.abs(it)}%palette.size).toInt()]
        background=GradientDrawable(GradientDrawable.Orientation.TL_BR,colors).apply {cornerRadius=ui.dp(1).toFloat()}
        clipToOutline=true;contentDescription="${book.getString("title")}封面，开始阅读";isClickable=true;isFocusable=true;setOnClickListener{onClick()}
        defaultFocusHighlightEnabled=false;foreground=ui.controlBackground(radius=1)
        elevation=ui.dp(1).toFloat()
        val bitmap=if(file.isFile && file.extension.lowercase() in listOf("jpg","jpeg","png","webp"))runCatching{
            val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true};BitmapFactory.decodeFile(file.path,bounds)
            // Library thumbnails stay bounded even when the device has a wide display.
            val target=ui.dp(180)
            var sample=1;while(bounds.outWidth/sample>target || bounds.outHeight/sample>target)sample*=2
            BitmapFactory.decodeFile(file.path,BitmapFactory.Options().apply{inSampleSize=sample})
        }.getOrNull() else null
        if(bitmap!=null)addView(ImageView(context).apply {setBackgroundColor(Color.WHITE);setImageBitmap(bitmap);scaleType=ImageView.ScaleType.FIT_CENTER},LayoutParams(-1,-1)) else {
            addView(View(context).apply{setBackgroundColor(0x1A000000)},LayoutParams(ui.dp(5),-1))
            val title=TextView(context).apply {text=book.getString("title");textSize=15f;setTextColor(0xFFF8F5E9.toInt());typeface=Typeface.create("serif",Typeface.NORMAL);maxLines=4;if(android.os.Build.VERSION.SDK_INT>=29)breakStrategy=android.graphics.text.LineBreaker.BREAK_STRATEGY_BALANCED;ellipsize=android.text.TextUtils.TruncateAt.END;gravity=Gravity.TOP;setPadding(ui.dp(12),ui.dp(15),ui.dp(9),0)}
            addView(title,LayoutParams(-1,-2))
            addView(TextView(context).apply{text=context.getString(R.string.app_name);textSize=8f;letterSpacing=.12f;setTextColor(0xCCFFFFFF.toInt())},LayoutParams(-2,-2,Gravity.BOTTOM or Gravity.START).apply{setMargins(ui.dp(12),0,0,ui.dp(10))})
        }
    }
}
