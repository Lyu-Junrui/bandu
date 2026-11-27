package cn.aibandu.reader

import android.app.Activity
import android.app.AlertDialog
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.SpannableString
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.graphics.Typeface
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.*
import cn.aibandu.ui.Action
import cn.aibandu.ui.AppSheet
import cn.aibandu.ui.UiKit
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.Future

/** Ephemeral, per-book state. Never writes a query or search result into the book. */
class SearchSession {
    var query=""
    var hits:List<SearchHit> = emptyList()
    var complete=false
    var loaded=100
    var firstVisible=0
    var top=0
}

class FullTextSearchSheet(private val activity:Activity,book:JSONObject,private val session:SearchSession,colors:ReadingColors?,private val onRead:(SearchHit)->Unit) {
    private val ui=UiKit(activity)
    private val index=FullTextSearch(book)
    private val sheet=AppSheet(activity,"搜索全文",book.optString("title"),colors)
    private val handler=Handler(Looper.getMainLooper())
    private val worker=Executors.newSingleThreadExecutor()
    private var task:Future<*>?=null
    private var version=0
    private var closed=false
    private var pending:Runnable?=null
    private val search=ui.input(EditText(activity)).apply {
        hint="搜索本书正文";contentDescription="搜索本书正文";isSingleLine=true
        setTextColor(sheet.ink);setHintTextColor(sheet.muted);background=ui.surface(sheet.tint,14)
        setCompoundDrawablesRelativeWithIntrinsicBounds(ui.icon("search",sheet.muted),null,null,null);compoundDrawablePadding=ui.dp(8)
        imeOptions=android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
        setText(session.query);setSelection(text.length)
    }
    private val status=ui.text("",13f,sheet.muted)
    private val list=ListView(activity).apply{divider=null;isVerticalScrollBarEnabled=false;cacheColorHint=android.graphics.Color.TRANSPARENT}
    private val more=ui.button("加载更多",Action.TEXT) {
        session.loaded=(session.loaded+100).coerceAtMost(session.hits.size);render(false)
    }
    private class Holder(val row:LinearLayout,val chapter:TextView,val snippet:TextView)
    private val adapter=object:BaseAdapter() {
        override fun getCount()=session.hits.size.coerceAtMost(session.loaded)
        override fun getItem(position:Int)=session.hits[position]
        override fun getItemId(position:Int)=position.toLong()
        override fun getView(position:Int,convertView:View?,parent:ViewGroup):View {
            val holder=convertView?.tag as? Holder?:run {
                val row=LinearLayout(activity).apply{orientation=LinearLayout.VERTICAL;setPadding(ui.dp(22),ui.dp(12),ui.dp(22),ui.dp(12));minimumHeight=ui.dp(64);background=ui.tap(12)}
                val chapter=ui.text("",12f,sheet.muted)
                val snippet=ui.text("",16f,sheet.ink).apply{setLineSpacing(ui.dp(3).toFloat(),1f)}
                row.addView(chapter);row.addView(snippet)
                Holder(row,chapter,snippet).also{row.tag=it}
            }
            val hit=getItem(position)
            holder.chapter.text=hit.chapter
            holder.snippet.text=SpannableString(hit.snippet).apply {
                setSpan(ForegroundColorSpan(sheet.accent),hit.matchStart,hit.matchEnd,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(StyleSpan(Typeface.BOLD),hit.matchStart,hit.matchEnd,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            return holder.row
        }
    }
    private fun saveScroll(){session.firstVisible=list.firstVisiblePosition;session.top=list.getChildAt(0)?.top?:0}
    private fun render(restore:Boolean) {
        adapter.notifyDataSetChanged()
        val total=session.hits.size
        status.text=when {
            session.query.isBlank()->"输入关键词，查找本书正文"
            !session.complete->"正在搜索…"
            total==0->"没有找到相关正文"
            total>session.loaded->"找到 $total 处 · 已显示 ${session.loaded} 处"
            else->"找到 $total 处"
        }
        more.visibility=if(session.complete && total>session.loaded)View.VISIBLE else View.GONE
        sheet.footer.visibility=more.visibility
        if(restore)list.setSelectionFromTop(session.firstVisible,session.top)
    }
    private fun schedule() {
        val ticket=++version
        pending?.let{handler.removeCallbacks(it)};task?.cancel(true)
        if(session.query.isBlank()){session.complete=true;render(false);return}
        render(false)
        val query=session.query
        pending=Runnable {
            task=worker.submit {
                val result=index.search(query){Thread.currentThread().isInterrupted}
                if(!Thread.currentThread().isInterrupted)handler.post {
                    if(!closed && ticket==version && !activity.isDestroyed) {
                        session.hits=result;session.complete=true;render(true)
                    }
                }
            }
        }.also{handler.postDelayed(it,250)}
    }
    fun show():AlertDialog {
        val body=LinearLayout(activity).apply{orientation=LinearLayout.VERTICAL;isFocusableInTouchMode=true}
        body.addView(search,LinearLayout.LayoutParams(-1,-2).apply{setMargins(ui.dp(22),0,ui.dp(22),ui.dp(6))})
        body.addView(status,LinearLayout.LayoutParams(-1,-2).apply{setMargins(ui.dp(22),0,ui.dp(22),ui.dp(6))})
        body.addView(list,LinearLayout.LayoutParams(-1,0,1f));list.adapter=adapter
        more.setTextColor(sheet.accent);sheet.footer.addView(more,LinearLayout.LayoutParams(-1,-2))
        sheet.replaceScrollable(body,(activity.resources.displayMetrics.heightPixels*.65).toInt())
        list.setOnItemClickListener{_,_,position,_->
            val hit=session.hits.getOrNull(position)?:return@setOnItemClickListener
            saveScroll()
            (activity.getSystemService(Activity.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(search.windowToken,0)
            sheet.dialog.dismiss();onRead(hit)
        }
        search.addTextChangedListener(object:TextWatcher {
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
            override fun afterTextChanged(s:Editable?){}
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int) {
                session.query=s.toString();session.hits=emptyList();session.complete=false;session.loaded=100;session.firstVisible=0;session.top=0
                schedule()
            }
        })
        search.setOnEditorActionListener{_,action,_->
            if(action==android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) {
                (activity.getSystemService(Activity.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(search.windowToken,0);true
            }else false
        }
        sheet.dialog.setOnDismissListener {
            saveScroll();closed=true;version++;pending?.let{handler.removeCallbacks(it)};task?.cancel(true);worker.shutdownNow();handler.removeCallbacksAndMessages(null)
        }
        render(true)
        if(!session.complete)schedule()
        val dialog=sheet.show()
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        body.requestFocus()
        return dialog
    }
}
