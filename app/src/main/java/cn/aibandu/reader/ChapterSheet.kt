package cn.aibandu.reader

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.*
import cn.aibandu.ai.AiTasks
import cn.aibandu.ai.BookOverview
import cn.aibandu.data.objects
import cn.aibandu.ui.Action
import cn.aibandu.ui.AppSheet
import cn.aibandu.ui.SheetPresentation
import cn.aibandu.ui.UiKit
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

/** Full-height reader contents, with the outline and reading tools in the same surface. */
class ChapterSheet(
    private val activity:Activity,
    book:JSONObject,
    private val position:JSONObject?,
    colors:ReadingColors?,
    private val onRead:(JSONObject)->Unit,
    private val onSearch:()->Unit,
    private val onRetry:()->Unit,
    private val loadBook:()->JSONObject,
    private val outlineView:(JSONObject)->View,
    private val onCurrent:()->Unit={},
    private val onBookmark:(Boolean)->Unit={},
    private val onProgress:()->Unit={},
    private val onTheme:()->Unit={},
    private val onBrightness:()->Unit={},
    private val onSettings:()->Unit={}
) {
    private val ui=UiKit(activity)
    private val metrics=activity.resources.displayMetrics
    // The reference is 421 1/3 logical points wide. Keep its proportions on phone screens.
    private val scale=(activity.resources.configuration.screenWidthDp/(1264f/3f)).coerceIn(.72f,1.2f)
    private fun size(value:Float)=(value*scale*metrics.density).roundToInt()
    private fun size(value:Int)=size(value.toFloat())
    private val dark=colors?.let{Color.red(it.backgroundInt)<60}==true
    private val palette=if(dark)colors!! else UiKit.CONTENTS_COLORS
    private val toolColor=if(dark)palette.inkInt else UiKit.CONTENTS_TOOL
    private val accent=if(dark)palette.inkInt else UiKit.CONTENTS_BLUE
    private val lineColor=if(dark)palette.surfaceInt else UiKit.CONTENTS_LINE
    private val sheet=AppSheet(activity,"目录",colors=palette,showHeader=false,presentation=SheetPresentation.READER_CONTENTS)
    private val chapters=book.getJSONArray("chapters").objects()
    private val segment=position?.optString("segment")?.removePrefix("s")?.toIntOrNull()?:0
    private val current=chapters.indexOfLast{segment>=it.optInt("start") && segment<it.optInt("end")}
    private val tree=ChapterTree(chapters.map{it.optString("title")},chapters.map{it.optInt("depth",0)})
    private val collapsed=hashSetOf<Int>()
    private data class Entry(val chapter:Int,val marker:Boolean=false)
    private var visible=entries()
    private var pageNumbers=emptyList<Int>()
    private var currentPage=-1
    private var bookmarked=book.optJSONArray("bookmarks")?.objects()?.any{
        it.optString("segment")==position?.optString("segment") && it.optInt("offset")==position?.optInt("offset")
    }==true
    private var outlineSelected=false
    private var outlineState="\u0000"
    private val handler=Handler(Looper.getMainLooper())
    private val refresh=object:Runnable {
        override fun run(){if(outlineSelected)renderOutline();handler.postDelayed(this,700)}
    }
    private val list=ListView(activity).apply {
        divider=null;dividerHeight=0;cacheColorHint=Color.TRANSPARENT
        isVerticalScrollBarEnabled=false;setSelector(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
        clipToPadding=false;setPadding(0,0,0,size(64))
        contentDescription="本书目录"
    }
    private val outline=LinearLayout(activity).apply {
        orientation=LinearLayout.VERTICAL;setPadding(size(32),size(12),size(32),size(76))
    }
    private val outlineScroll=ScrollView(activity).apply {
        addView(outline);visibility=View.GONE;isVerticalScrollBarEnabled=false
    }
    private val contentFrame=FrameLayout(activity)
    private val scrollGrip=FrameLayout(activity)
    private var emptyContents:TextView?=null
    private lateinit var contentsTab:Button
    private lateinit var outlineTab:Button

    private fun entries()=tree.visible(collapsed).flatMap { index ->
        if(index==current)listOf(Entry(index),Entry(index,true)) else listOf(Entry(index))
    }

    private fun label(text:String,fontSize:Float,color:Int=palette.inkInt,bold:Boolean=false)=ui.text(text,fontSize*scale,color,bold).apply {
        includeFontPadding=false;setPadding(0,0,0,0);setLineSpacing(0f,1.22f)
    }

    private fun flatButton(text:String,fontSize:Float=17f,action:()->Unit)=ui.button(text,Action.TEXT,action=action).apply {
        textSize=fontSize*scale;typeface=Typeface.create("sans-serif",Typeface.NORMAL)
        setTextColor(toolColor);setPadding(0,0,0,0)
        background=ui.controlBackground(frosted=false)
    }

    private fun dismissAnd(action:()->Unit){sheet.dialog.dismiss();action()}

    private class ChapterRow(val root:FrameLayout,val title:Button,val arrow:Button,val page:TextView)
    private val adapter=object:BaseAdapter() {
        override fun getCount()=visible.size
        override fun getItem(position:Int)=chapters[visible[position].chapter]
        override fun getItemId(position:Int)=position.toLong()
        override fun getViewTypeCount()=2
        override fun getItemViewType(position:Int)=if(visible[position].marker)1 else 0
        override fun getView(position:Int,convertView:View?,parent:ViewGroup):View {
            val entry=visible[position]
            if(entry.marker)return markerRow()
            val holder=convertView?.tag as? ChapterRow?:chapterRow()
            val index=entry.chapter
            val chapter=chapters[index]
            val level=tree.level[index].coerceAtMost(5)
            val indent=51+level*19
            holder.title.text=chapter.optString("title")
            holder.title.typeface=Typeface.create(if(index==current)"sans-serif-medium" else "sans-serif",Typeface.NORMAL)
            holder.title.setTextColor(if(index==current && !dark)UiKit.INK else palette.inkInt)
            (holder.title.layoutParams as FrameLayout.LayoutParams).leftMargin=size(indent)
            holder.title.setOnClickListener{dismissAnd{onRead(chapter)}}
            holder.arrow.visibility=if(tree.children[index].isEmpty())View.INVISIBLE else View.VISIBLE
            ui.styleIconButton(holder.arrow,if(index in collapsed)"chevron-right" else "chevron-down",palette.mutedInt,20)
            (holder.arrow.layoutParams as FrameLayout.LayoutParams).leftMargin=size(6+level*19)
            holder.arrow.contentDescription=(if(index in collapsed)"展开 " else "折叠 ")+chapter.optString("title")
            holder.arrow.setOnClickListener {
                if(!collapsed.remove(index))collapsed.add(index)
                visible=entries();notifyDataSetChanged()
            }
            holder.page.text=pageNumbers.getOrNull(index)?.takeIf{it>=0}?.let{(it+1).toString()}.orEmpty()
            holder.root.requestLayout()
            return holder.root
        }
    }

    private fun divider()=View(activity).apply {
        setBackgroundColor(lineColor);importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private fun chapterRow():ChapterRow {
        val root=FrameLayout(activity).apply {minimumHeight=maxOf(ui.dp(48),size(61))}
        val title=flatButton(""){}.apply {
            gravity=Gravity.START or Gravity.CENTER_VERTICAL
            setPadding(0,size(18),size(12),size(18));setLineSpacing(0f,1f)
        }
        root.addView(title,FrameLayout.LayoutParams(-1,-2).apply{leftMargin=size(51);rightMargin=size(64);gravity=Gravity.CENTER_VERTICAL})
        val page=label("",14f,palette.mutedInt).apply{gravity=Gravity.END or Gravity.CENTER_VERTICAL}
        root.addView(page,FrameLayout.LayoutParams(size(42),-1,Gravity.END).apply{rightMargin=size(32)})
        val arrow=ui.iconButton("chevron-down","折叠章节"){}.apply{background=ui.controlBackground(frosted=false)}
        root.addView(arrow,FrameLayout.LayoutParams(ui.dp(48),ui.dp(48),Gravity.CENTER_VERTICAL).apply{leftMargin=size(6)})
        root.addView(divider(),FrameLayout.LayoutParams(-1,maxOf(1,size(.5f)),Gravity.BOTTOM).apply{leftMargin=size(24);rightMargin=size(32)})
        return ChapterRow(root,title,arrow,page).also{root.tag=it}
    }

    private fun markerRow():View {
        val indent=51+tree.level[current].coerceAtMost(5)*19
        val root=FrameLayout(activity).apply {minimumHeight=size(84)}
        val resume=flatButton("当前读到") {dismissAnd(onCurrent)}.apply {
            gravity=Gravity.START or Gravity.CENTER_VERTICAL
            typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL);setTextColor(accent)
            minHeight=0;minimumHeight=0
        }
        root.addView(resume,FrameLayout.LayoutParams(-1,ui.dp(48)).apply{leftMargin=size(indent+46);rightMargin=size(64);topMargin=size(7)})
        val bookmark=flatButton(if(bookmarked)"已添加书签" else "添加书签",15f) {
            bookmarked=!bookmarked;onBookmark(bookmarked);adapter.notifyDataSetChanged()
        }.apply {gravity=Gravity.START or Gravity.CENTER_VERTICAL;setTextColor(palette.mutedInt);minHeight=0;minimumHeight=0}
        root.addView(bookmark,FrameLayout.LayoutParams(-1,ui.dp(48)).apply{leftMargin=size(indent+46);rightMargin=size(64);topMargin=size(36)})
        root.addView(ImageView(activity).apply {
            setImageDrawable(ui.icon("book",accent));importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
        },FrameLayout.LayoutParams(size(20),size(20)).apply{leftMargin=size(indent+19);topMargin=size(23)})
        root.addView(label(if(currentPage>=0)(currentPage+1).toString() else "",14f,palette.mutedInt).apply{gravity=Gravity.END},FrameLayout.LayoutParams(size(42),-2,Gravity.END).apply{rightMargin=size(32);topMargin=size(25)})
        root.addView(divider(),FrameLayout.LayoutParams(-1,maxOf(1,size(.5f)),Gravity.BOTTOM).apply{leftMargin=size(24);rightMargin=size(32)})
        return root
    }

    private fun selectOutline(selected:Boolean) {
        outlineSelected=selected
        list.visibility=if(selected || chapters.isEmpty())View.GONE else View.VISIBLE
        emptyContents?.visibility=if(!selected && chapters.isEmpty())View.VISIBLE else View.GONE
        outlineScroll.visibility=if(selected)View.VISIBLE else View.GONE
        scrollGrip.visibility=if(selected)View.GONE else View.VISIBLE
        val selectedFill=if(dark)UiKit.CONTENTS_NIGHT_TAB else Color.WHITE
        contentsTab.background=ui.controlBackground(if(selected)Color.TRANSPARENT else selectedFill,40,frosted=false)
        outlineTab.background=ui.controlBackground(if(selected)selectedFill else Color.TRANSPARENT,40,frosted=false)
        contentsTab.isSelected=!selected;outlineTab.isSelected=selected
        if(selected)renderOutline()
    }

    private fun renderOutline() {
        val latest=loadBook();val text=BookOverview.text(latest)
        val active=AiTasks.active.containsKey("${latest.optString("id")}:analysis")
        val state=text+latest.optString("status")+active
        if(state==outlineState)return
        outlineState=state;outline.removeAllViews()
        if(text.isNotBlank())outline.addView(outlineView(latest).apply{if(this is TextView)setTextColor(palette.inkInt)})
        else {
            outline.addView(label(latest.optString("status").ifBlank{"尚未生成 AI 大纲"},16f,palette.mutedInt))
            if(!active)outline.addView(flatButton("生成 AI 大纲"){dismissAnd(onRetry)})
        }
    }

    private fun header():View {
        val header=FrameLayout(activity).apply{setBackgroundColor(palette.backgroundInt)}
        val close=FrameLayout(activity).apply {
            contentDescription="关闭目录";isClickable=true;isFocusable=true
            background=ui.controlBackground(frosted=false);setOnClickListener{sheet.dialog.dismiss()}
        }
        close.addView(View(activity).apply{background=ui.surface(if(dark)palette.mutedInt else Color.rgb(214,215,217),3)},FrameLayout.LayoutParams(size(42),size(5),Gravity.CENTER))
        val compact=activity.resources.configuration.screenHeightDp<480
        val handleY=if(compact)20 else 81
        header.addView(close,FrameLayout.LayoutParams(size(72),ui.dp(48),Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply{topMargin=size(handleY)-ui.dp(24)})
        val tabs=LinearLayout(activity).apply {
            gravity=Gravity.CENTER_VERTICAL;background=ui.surface(palette.surfaceInt,48)
            setPadding(size(4),size(4),size(4),size(4))
        }
        val search=flatButton("搜本书",16f){dismissAnd(onSearch)}.apply {
            gravity=Gravity.START or Gravity.CENTER_VERTICAL;setPadding(size(37),0,0,0)
        }
        val searchCell=FrameLayout(activity)
        searchCell.addView(search,FrameLayout.LayoutParams(-1,-1))
        searchCell.addView(ImageView(activity).apply {
            setImageDrawable(ui.icon("search",toolColor));importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
        },FrameLayout.LayoutParams(size(20),size(20),Gravity.CENTER_VERTICAL).apply{leftMargin=size(10)})
        contentsTab=flatButton("目录",16f){selectOutline(false)}
        outlineTab=flatButton("AI 大纲",16f){selectOutline(true)}
        outlineTab.text=android.text.SpannableString("AI 大纲").apply {
            setSpan(object:android.text.style.ReplacementSpan() {
                override fun getSize(paint:android.graphics.Paint,text:CharSequence,start:Int,end:Int,fm:android.graphics.Paint.FontMetricsInt?)=paint.measureText("AI").roundToInt()
                override fun draw(canvas:android.graphics.Canvas,text:CharSequence,start:Int,end:Int,x:Float,top:Int,y:Int,bottom:Int,paint:android.graphics.Paint) {
                    canvas.drawText("A",x,y.toFloat(),paint)
                    val stem=x+paint.measureText("A")+paint.textSize*.12f
                    canvas.drawRect(stem,y-paint.textSize*.58f,stem+paint.textSize*.08f,y.toFloat(),paint)
                    ui.icon("spark",paint.color).apply {
                        setBounds((stem-paint.textSize*.12f).roundToInt(),(y-paint.textSize).roundToInt(),(stem+paint.textSize*.26f).roundToInt(),(y-paint.textSize*.62f).roundToInt())
                        draw(canvas)
                    }
                }
            },0,2,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        listOf(searchCell,contentsTab,outlineTab).forEach{tabs.addView(it,LinearLayout.LayoutParams(0,-1,1f).apply{leftMargin=size(2);rightMargin=size(2)})}
        header.addView(tabs,FrameLayout.LayoutParams(-1,size(43)).apply{leftMargin=size(21);rightMargin=size(21);topMargin=size(if(compact)37 else 105)})
        header.addView(divider(),FrameLayout.LayoutParams(-1,maxOf(1,size(.5f)),Gravity.BOTTOM))
        return header
    }

    private fun toolbar():View {
        val bar=LinearLayout(activity).apply {
            gravity=Gravity.CENTER_VERTICAL;setBackgroundColor(if(dark)palette.backgroundInt else Color.WHITE)
        }
        fun tool(icon:String,description:String,selected:Boolean=false,action:()->Unit) {
            val button=ui.iconButton(icon,description,action).apply {
                ui.styleIconButton(this,icon,if(selected)accent else toolColor,32)
                background=ui.controlBackground(frosted=false);isSelected=selected
            }
            bar.addView(button,LinearLayout.LayoutParams(0,-1,1f))
        }
        tool("menu","关闭目录",true){sheet.dialog.dismiss()}
        tool("compass","阅读进度"){dismissAnd(onProgress)}
        tool("progress",if(dark)"切换日间模式" else "切换夜间模式"){dismissAnd(onTheme)}
        tool("sun","屏幕亮度"){dismissAnd(onBrightness)}
        tool("font","阅读设置"){dismissAnd(onSettings)}
        return bar
    }

    private fun createScrollGrip() {
        scrollGrip.addView(label("=",13f,palette.mutedInt).apply {
            gravity=Gravity.CENTER;background=ui.surface(if(dark)palette.surfaceInt else Color.WHITE,12)
            importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
        },FrameLayout.LayoutParams(size(14),size(46),Gravity.CENTER))
        scrollGrip.contentDescription="目录滚动条";scrollGrip.isClickable=true
        scrollGrip.setOnTouchListener { _,event ->
            if(event.actionMasked==MotionEvent.ACTION_DOWN || event.actionMasked==MotionEvent.ACTION_MOVE) {
                val location=IntArray(2);contentFrame.getLocationOnScreen(location)
                val fraction=((event.rawY-location[1])/contentFrame.height.coerceAtLeast(1)).coerceIn(0f,1f)
                list.setSelection((fraction*(adapter.count-1)).roundToInt().coerceAtLeast(0));true
            } else {if(event.actionMasked==MotionEvent.ACTION_UP)scrollGrip.performClick();true}
        }
        list.setOnScrollListener(object:AbsListView.OnScrollListener {
            override fun onScrollStateChanged(view:AbsListView?,state:Int){}
            override fun onScroll(view:AbsListView?,first:Int,count:Int,total:Int) {
                scrollGrip.visibility=if(outlineSelected || total<=count)View.GONE else View.VISIBLE
                val travel=(contentFrame.height-size(52)).coerceAtLeast(0)
                scrollGrip.translationY=if(total>count)travel*first.toFloat()/(total-count) else 0f
            }
        })
    }

    fun setPages(values:JSONArray,currentPage:Int=-1) {
        pageNumbers=List(values.length()){values.optInt(it,-1)}
        this.currentPage=currentPage;adapter.notifyDataSetChanged()
    }

    fun show():AlertDialog {
        val body=LinearLayout(activity).apply {
            orientation=LinearLayout.VERTICAL;isFocusableInTouchMode=true
            setOnApplyWindowInsetsListener { view,insets ->
                val windowInsets=sheet.dialog.window?.decorView?.rootWindowInsets?:insets
                val bottom=if(android.os.Build.VERSION.SDK_INT>=30)windowInsets.getInsets(android.view.WindowInsets.Type.navigationBars()).bottom
                    else maxOf(windowInsets.stableInsetBottom,windowInsets.systemWindowInsetBottom)
                view.setPadding(insets.systemWindowInsetLeft,0,insets.systemWindowInsetRight,bottom)
                insets
            }
            setBackgroundColor(if(dark)palette.backgroundInt else Color.WHITE)
        }
        body.addView(header(),LinearLayout.LayoutParams(-1,size(if(activity.resources.configuration.screenHeightDp<480)90 else 161)))
        contentFrame.setBackgroundColor(palette.backgroundInt)
        contentFrame.addView(list,FrameLayout.LayoutParams(-1,-1))
        contentFrame.addView(outlineScroll,FrameLayout.LayoutParams(-1,-1))
        list.adapter=adapter
        if(chapters.isEmpty()) {
            emptyContents=label("本书暂无目录",16f,palette.mutedInt).apply{gravity=Gravity.CENTER}
            contentFrame.addView(emptyContents,FrameLayout.LayoutParams(-1,-1));list.emptyView=emptyContents
        }
        createScrollGrip()
        contentFrame.addView(scrollGrip,FrameLayout.LayoutParams(ui.dp(48),ui.dp(48),Gravity.TOP or Gravity.END).apply{rightMargin=size(-14)})
        val bottom=flatButton("去底部",16f) {
            if(outlineSelected)outlineScroll.fullScroll(View.FOCUS_DOWN) else list.setSelection((adapter.count-1).coerceAtLeast(0))
        }.apply {
            background=ui.controlBackground(if(dark)palette.surfaceInt else Color.WHITE,40,frosted=false)
            setSingleLine()
            setCompoundDrawablesRelative(ui.icon("bottom",toolColor).apply{setBounds(0,0,size(18),size(18))},null,null,null)
            compoundDrawablePadding=size(6);elevation=metrics.density*.5f
        }
        val fontScale=activity.resources.configuration.fontScale.coerceAtLeast(1f)
        val bottomWidth=size(106f*fontScale).coerceAtMost(metrics.widthPixels-size(42))
        contentFrame.addView(bottom,FrameLayout.LayoutParams(bottomWidth,size(41f*fontScale),Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply{bottomMargin=size(18)})
        body.addView(contentFrame,LinearLayout.LayoutParams(-1,0,1f))
        body.addView(toolbar(),LinearLayout.LayoutParams(-1,maxOf(ui.dp(56),size(64))))
        sheet.replaceScrollable(body,0)
        selectOutline(false)
        val dialog=sheet.show()
        dialog.setOnDismissListener{handler.removeCallbacks(refresh)}
        body.requestFocus();body.requestApplyInsets();handler.post(refresh)
        list.post {
            if(current>=0) {
                val first=(visible.indexOfFirst{it.chapter==current}-5).coerceAtLeast(0)
                list.setSelectionFromTop(first,if(first>0)-size(17) else 0)
            }
        }
        return dialog
    }
}
