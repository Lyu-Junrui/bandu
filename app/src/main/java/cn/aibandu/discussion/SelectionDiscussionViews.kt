package cn.aibandu.discussion

import android.text.SpannableString
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ClickableSpan
import android.view.View
import android.widget.LinearLayout
import cn.aibandu.data.objects
import cn.aibandu.text.CitationMovementMethod
import cn.aibandu.ui.Action
import cn.aibandu.ui.UiKit
import org.json.JSONObject

/** A source card shared by fresh, restored and streaming selection discussions. */
class SelectionDiscussionViews(private val ui:UiKit) {
    fun add(parent:LinearLayout,scope:JSONObject,onQuote:(String,Int,String)->Unit) {
        val card=ui.card(parent)
        card.addView(ui.text("选中原文 · ${scope.optString("chapter").ifBlank{"正文"}}",12f,UiKit.GREEN,true))
        val pieces=scope.getJSONArray("pieces").objects()
        val quote=SpannableString(scope.getString("quote"));var offset=0
        pieces.forEach { p ->
            val text=p.getString("text")
            quote.setSpan(object:ClickableSpan(){override fun onClick(widget:View){onQuote(p.getString("id"),p.getInt("start"),text)}},offset,offset+text.length,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            offset+=text.length+1
        }
        val body=ui.text("",15f,UiKit.INK).apply{
            setText(quote,android.widget.TextView.BufferType.SPANNABLE);movementMethod=CitationMovementMethod();setLinkTextColor(UiKit.GREEN)
            maxLines=4;ellipsize=TextUtils.TruncateAt.END;setPadding(0,ui.dp(8),0,ui.dp(4));setLineSpacing(ui.dp(3).toFloat(),1f)
        }
        card.addView(body)
        var expanded=false
        val toggle=ui.button("展开原文",Action.TEXT){}.apply{visibility=View.GONE}
        toggle.setOnClickListener{expanded=!expanded;body.maxLines=if(expanded)Int.MAX_VALUE else 4;body.ellipsize=if(expanded)null else TextUtils.TruncateAt.END;toggle.text=if(expanded)"收起原文" else "展开原文"}
        card.addView(toggle)
        body.addOnLayoutChangeListener { _,_,_,_,_,_,_,_,_ ->
            val layout=body.layout
            val overflow=layout!=null && (layout.lineCount>4 || (0 until layout.lineCount).any{layout.getEllipsisCount(it)>0})
            val visible=if(expanded || overflow)View.VISIBLE else View.GONE
            if(toggle.visibility!=visible)toggle.visibility=visible
        }
        card.addView(ui.text("点击原文查看出处",11.5f,UiKit.MUTED))
    }
}
