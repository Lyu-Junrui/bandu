package cn.aibandu.ai

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.*
import cn.aibandu.R
import cn.aibandu.data.Store
import cn.aibandu.ui.Action
import cn.aibandu.ui.UiKit
import org.json.JSONArray
import org.json.JSONObject

/** Native book-space views reuse the same typography, surfaces and buttons as the rest of the app. */
class KnowledgeViews(private val context:Context,private val ui:UiKit) {
    private fun column()=LinearLayout(context).apply{orientation=LinearLayout.VERTICAL}
    private fun scroll(parent:LinearLayout):LinearLayout {
        val content=column().apply{setPadding(ui.dp(20),ui.dp(6),ui.dp(20),ui.dp(24))}
        parent.addView(ScrollView(context).apply{isFillViewport=true;isVerticalScrollBarEnabled=false;addView(content)},LinearLayout.LayoutParams(-1,0,1f))
        return content
    }
    fun navigation(parent:LinearLayout,selected:String,onKnowledge:()->Unit,onDiscuss:()->Unit,onNotes:()->Unit) {
        parent.addView(View(context).apply{setBackgroundColor(UiKit.LINE)},LinearLayout.LayoutParams(-1,ui.dp(1)))
        val bar=LinearLayout(context).apply{gravity=Gravity.CENTER_VERTICAL;background=ui.frostedSurface(radius=0,stroke=false);setPadding(ui.dp(12),0,ui.dp(12),0)}
        listOf(Triple("总览","book",onKnowledge),Triple("讨论","chat",onDiscuss),Triple("笔记","note",onNotes)).forEach{(name,icon,action)->
            bar.addView(ui.navigationItem(icon,name,name==selected){if(name!=selected)action()},LinearLayout.LayoutParams(0,ui.dp(76),1f))
        };parent.addView(bar)
    }
    fun space(parent:LinearLayout,book:JSONObject,cover:View,onRead:()->Unit,onRetry:()->Unit,onSpeak:()->Unit,render:(String,JSONArray?)->TextView):(JSONObject)->Unit {
        val c=scroll(parent)
        val hero=LinearLayout(context).apply{gravity=Gravity.CENTER_VERTICAL;setPadding(0,ui.dp(10),0,ui.dp(18))}
        hero.addView(cover,LinearLayout.LayoutParams(ui.dp(68),ui.dp(98)))
        val info=column().apply{setPadding(ui.dp(16),0,0,0)}
        info.addView(ui.text(book.getString("title"),21f,UiKit.INK,true).apply{maxLines=2;ellipsize=android.text.TextUtils.TruncateAt.END})
        info.addView(ui.text(book.optString("author").ifBlank{"本地 EPUB"},13f,UiKit.MUTED))
        info.addView(ProgressBar(context,null,android.R.attr.progressBarStyleHorizontal).apply{max=1000;progress=(Rules.readingFraction(book)*1000).toInt();progressTintList=android.content.res.ColorStateList.valueOf(UiKit.GREEN);progressBackgroundTintList=android.content.res.ColorStateList.valueOf(UiKit.LINE)},LinearLayout.LayoutParams(-1,ui.dp(3)).apply{topMargin=ui.dp(10);bottomMargin=ui.dp(5)})
        info.addView(ui.text("已读约 ${(Rules.readingFraction(book)*100).toInt()}%",11.5f,UiKit.MUTED));hero.addView(info,LinearLayout.LayoutParams(0,-2,1f));c.addView(hero)
        c.addView(ui.button("继续阅读",Action.PRIMARY,action=onRead),LinearLayout.LayoutParams(-1,-2))
        ui.caption(c,"本书总览")
        val body=column();c.addView(body)
        var shown:String?=null
        var state:TextView?=null
        var retry:Button?=null
        val update:(JSONObject)->Unit={current->
            val overview=BookOverview.text(current)
            if(shown!=overview) {
                shown=overview;body.removeAllViews();state=null;retry=null
                if(overview.isNotBlank()){body.addView(ui.button("朗读总览",Action.TEXT,"audio",onSpeak));body.addView(render(overview,null))} else {
                    val pending=ui.card(body,UiKit.TINT)
                    state=ui.text("",16f,UiKit.INK,true).also{pending.addView(it)}
                    pending.addView(ui.text("阅读全文后，为你讲清这本书的内容、结构和核心观点。生成期间可以继续阅读。",14f,UiKit.MUTED))
                    retry=ui.button("",Action.TONAL,action=onRetry).also{pending.addView(it)}
                }
            }
            if(overview.isBlank()) {
                val configured=Provider.configured(Store.get(context).config())
                state?.text=Rules.analysisLabel(current,configured)
                retry?.text=if(configured)"生成总览" else "配置 AI 接口"
                retry?.visibility=if(AiTasks.active.containsKey("${current.getString("id")}:analysis"))View.GONE else View.VISIBLE
            }
        }
        update(book)
        return update
    }
}
