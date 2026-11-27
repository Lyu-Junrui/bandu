package cn.aibandu

import android.annotation.SuppressLint
import android.app.Activity
import android.webkit.*
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.graphics.Rect
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.net.URLConnection

@SuppressLint("SetJavaScriptEnabled")
class ReaderView(val activity: Activity, val book: JSONObject, val onPage: (JSONObject)->Unit): WebView(activity) {
    private val store = Store.get(activity)
    var ready = false
    var onToggleControls: ()->Unit = {}
    var onAskSelection: (JSONObject)->Unit = {}
    var onListenSelection: (JSONObject)->Unit = {}
    private var selectionMode:ActionMode?=null
    private var askingSelection=false
    private val selectionMenu=SelectionMenu(this,::selectionAction)
    private var selectionVersion=-1
    private var selectionRect:Rect?=null
    private var touchingSelection=false
    private var selectAllAction:(()->Unit)?=null
    private val showSelectionMenu=Runnable {
        if(selectionMode!=null && !touchingSelection && !askingSelection && isAttachedToWindow)
            selectionRect?.let{selectionMenu.show(it,preferences.theme=="night")}
    }
    private var preferences=ReadingPreferences.from(store.config())
    private var pendingJump:Pair<String,Int>?=null
    private data class SpeechPosition(val segment:String="",val offset:Int=0,val length:Int=0)
    private var speechPosition=SpeechPosition()
    init {
        setBackgroundColor(preferences.colors.backgroundInt)
        settings.javaScriptEnabled = true
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = false
        // Older WebViews can fail GPU font rasterization on current emulator/drivers.
        if(android.os.Build.VERSION.SDK_INT<=29)setLayerType(android.view.View.LAYER_TYPE_SOFTWARE,null)
        isHorizontalScrollBarEnabled=false
        isVerticalScrollBarEnabled=false
        defaultFocusHighlightEnabled=false
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.blockNetworkLoads = true
        settings.domStorageEnabled = false
        settings.setSupportZoom(false)
        addJavascriptInterface(object {
            @JavascriptInterface fun page(raw: String) { activity.runOnUiThread {
                ready=true
                renderSpeechPosition()
                val target=pendingJump;pendingJump=null
                if(target!=null)jump(target.first,target.second) else onPage(JSONObject(raw))
            } }
            @JavascriptInterface fun controls() {activity.runOnUiThread{onToggleControls()}}
            @JavascriptInterface fun selectionChanged(raw:String) {activity.runOnUiThread {
                val data=runCatching{JSONObject(raw)}.getOrNull()?:return@runOnUiThread
                selectionVersion=data.getInt("version")
                removeCallbacks(showSelectionMenu)
                selectionMenu.hide()
                if(!data.optBoolean("active")) {selectionRect=null;selectionMenu.hide();return@runOnUiThread}
                val rect=data.getJSONObject("rect");val origin=IntArray(2);getLocationOnScreen(origin)
                val scale=width/data.getDouble("width")
                selectionRect=Rect(origin[0]+(rect.getDouble("left")*scale).toInt(),origin[1]+(rect.getDouble("top")*scale).toInt(),origin[0]+(rect.getDouble("right")*scale).toInt(),origin[1]+(rect.getDouble("bottom")*scale).toInt())
                postDelayed(showSelectionMenu,150)
            } }
        },"Reader")
        webViewClient = object: WebViewClient() {
            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest): WebResourceResponse {
                val url=request.url
                if(url.scheme=="https" && url.host=="epub.local" && url.path=="/reader-fonts/NotoSerifSC-Regular.otf")
                    return WebResourceResponse("font/otf",null,activity.assets.open("fonts/NotoSerifSC-Regular.otf"))
                if(url.scheme=="https" && url.host=="epub.local") {
                    val root=store.folder(book.getString("id")).resolve("content").canonicalFile
                    val file=root.resolve(url.path.orEmpty().removePrefix("/")).canonicalFile
                    if(file.toPath().startsWith(root.toPath()) && file.isFile && !file.extension.lowercase().let { it in listOf("html","xhtml","htm","js","svg","xml") }) {
                        return WebResourceResponse(URLConnection.guessContentTypeFromName(file.name)?:"application/octet-stream",null,file.inputStream())
                    }
                }
                return WebResourceResponse("text/plain","UTF-8",ByteArrayInputStream(ByteArray(0)))
            }
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest): Boolean {
                val uri=request.url
                if(uri.host=="epub.local") {
                    val key=uri.path.orEmpty().removePrefix("/")+(uri.fragment?.let { "#$it" }?:"")
                    val index=book.getJSONObject("locations").optInt(key,-1)
                    if(index>=0)jump("s$index",0)
                }
                return true
            }
        }
        val content=EpubContent.render(book,store.folder(book.getString("id")).resolve("content"))
        val position=book.optJSONObject("position")?:obj("segment" to "s0","offset" to 0)
        val p=preferences;val colors=p.colors
        val js=activity.assets.open("reader.js").bufferedReader().use { it.readText() }
        val publisherJs=activity.assets.open("publisher.js").bufferedReader().use { it.readText() }
        val html="""<!doctype html><html lang="zh-CN"><head><meta name="viewport" content="width=device-width, initial-scale=1, maximum-scale=1"><meta http-equiv="Content-Security-Policy" content="default-src 'none'; img-src https://epub.local; font-src https://epub.local; style-src 'unsafe-inline'; script-src 'unsafe-inline'"><style>
        @font-face {font-family:ReaderSerif;src:url('https://epub.local/reader-fonts/NotoSerifSC-Regular.otf') format('opentype');font-weight:400;font-display:block;}
        html {height:100%;overflow:hidden;touch-action:pan-y;} body {margin:0;height:100%;color:${colors.ink};background:${colors.background};overflow:hidden;touch-action:pan-y;}
        #book {--reader-font-size:${p.fontSize}px;--reader-paragraph:${p.paragraphSpacing}em;position:relative;box-sizing:border-box;height:100vh;column-width:calc(100vw - ${p.margin*2}px);column-gap:${p.margin*2}px;column-fill:auto;padding:10px ${p.margin}px;width:100vw;font-size:${p.fontSize}px;font-family:${if(p.fontFamily=="serif")"ReaderSerif,serif" else "sans-serif"};line-height:${p.lineHeight};overflow-x:auto;overflow-y:hidden;overflow-wrap:break-word;text-align:justify;line-break:strict;-webkit-text-size-adjust:100%;} #book::-webkit-scrollbar {display:none;} #book::after {content:"";position:absolute;left:var(--page-end,0px);top:0;width:1px;height:1px;pointer-events:none;}
        p {margin:0 0 ${p.paragraphSpacing}em;white-space:pre-wrap;orphans:2;widows:2;} h1,h2,h3,h4,h5,h6 {line-height:1.5;text-align:start;font-weight:600;margin:.5em 0 1em;font-size:1.3em;} img {max-width:100%;max-height:80vh;object-fit:contain;break-inside:avoid;} .highlight {background:#AD8B3840;} section {break-inside:auto;}
        #book > .epub-document,#book reader-html,#book reader-body {display:block!important;font-size:inherit!important;line-height:inherit!important;margin:0!important;padding:0!important;}
        #book reader-source {display:inline!important;font:inherit!important;letter-spacing:inherit!important;word-spacing:inherit!important;vertical-align:baseline!important;margin:0!important;padding:0!important;}
        #book p {margin-bottom:var(--reader-paragraph)!important;}
        table {max-width:100%;border-collapse:collapse;} td,th {padding:.2em .35em;vertical-align:top;} pre {white-space:pre-wrap;} a {color:inherit;}
        </style></head><body><article id="book">$content</article><script>$publisherJs
        $js
        initial=$position;
        applyReadingStyle(${p.toJson()},true);
        </script></body></html>"""
        loadDataWithBaseURL("https://epub.local/reader",html,"text/html","UTF-8",null)
    }
    fun jump(id: String, offset: Int) {if(!ready){pendingJump=id to offset;return};evaluateJavascript("jump(${JSONObject.quote(id)},$offset)",null)}
    fun setSpeechPosition(segment:String,offset:Int,length:Int) {
        val next=SpeechPosition(segment,offset.coerceAtLeast(0),length.coerceAtLeast(0))
        if(next==speechPosition)return
        speechPosition=next
        renderSpeechPosition()
    }
    private fun renderSpeechPosition() {
        if(!ready)return
        val marker=speechPosition
        evaluateJavascript("setSpeechPosition(${JSONObject.quote(marker.segment)},${marker.offset},${marker.length})",null)
    }
    fun positionVisible(segment:String,offset:Int,callback:(Boolean)->Unit) {
        if(!ready){callback(true);return}
        evaluateJavascript("isPositionVisible(${JSONObject.quote(segment)},$offset)"){callback(it=="true")}
    }
    fun move(delta: Int) { evaluateJavascript("move($delta)",null) }
    fun font(size: Int) { evaluateJavascript("font($size)",null) }
    fun applyPreferences(value: ReadingPreferences) {
        val reflow=value.fontSize!=preferences.fontSize || value.fontFamily!=preferences.fontFamily || value.lineHeight!=preferences.lineHeight || value.margin!=preferences.margin || value.paragraphSpacing!=preferences.paragraphSpacing || value.firstLineIndent!=preferences.firstLineIndent
        preferences=value;setBackgroundColor(value.colors.backgroundInt)
        if(reflow){finishSelection();ready=false}
        evaluateJavascript("applyReadingStyle(${value.toJson()},$reflow)",null)
    }
    fun progress(fraction: Float) {evaluateJavascript("go(Math.round((pages-1)*${fraction.coerceIn(0f,1f)}),false)",null)}
    fun capture(callback: (JSONObject?)->Unit) { if(!ready){callback(null);return};evaluateJavascript("JSON.stringify(capture())") { value -> callback(runCatching { JSONObject(org.json.JSONTokener(value).nextValue().toString()) }.getOrNull()) } }
    override fun startActionMode(callback:ActionMode.Callback):ActionMode? = startActionMode(callback,ActionMode.TYPE_FLOATING)
    override fun startActionMode(callback:ActionMode.Callback,type:Int):ActionMode? {
        val wrapped=object:ActionMode.Callback2() {
            override fun onCreateActionMode(mode:ActionMode,menu:Menu):Boolean {
                val created=callback.onCreateActionMode(mode,menu)
                val all=selectAllItem(menu)
                if(created && all!=null)selectAllAction={callback.onActionItemClicked(mode,all)}
                menu.clear()
                if(created){selectionMode=mode;evaluateJavascript("reportSelection()",null)}
                return created
            }
            override fun onPrepareActionMode(mode:ActionMode,menu:Menu):Boolean {
                callback.onPrepareActionMode(mode,menu)
                val all=selectAllItem(menu)
                if(all!=null)selectAllAction={callback.onActionItemClicked(mode,all)}
                menu.clear();return true
            }
            override fun onGetContentRect(mode:ActionMode,view:View,outRect:Rect) {
                if(callback is ActionMode.Callback2)callback.onGetContentRect(mode,view,outRect) else super.onGetContentRect(mode,view,outRect)
            }
            override fun onActionItemClicked(mode:ActionMode,item:MenuItem):Boolean {
                return true
            }
            override fun onDestroyActionMode(mode:ActionMode) {
                if(selectionMode===mode){selectionMode=null;selectAllAction=null;selectionRect=null;removeCallbacks(showSelectionMenu);selectionMenu.dismiss()}
                callback.onDestroyActionMode(mode)
            }
        }
        return super.startActionMode(wrapped,type)
    }
    private fun selectAllItem(menu:Menu):MenuItem? = menu.findItem(android.R.id.selectAll)
        ?: (0 until menu.size()).map{menu.getItem(it)}.firstOrNull{it.title?.toString()==activity.getString(android.R.string.selectAll)}
    private fun selectionAction(action:String) {
        val mode=selectionMode?:return
        if(askingSelection)return
        val version=selectionVersion
        if(action=="全选"){selectAllAction?.invoke();return}
        askingSelection=true
        evaluateJavascript("JSON.stringify(selectionAction(${JSONObject.quote(action)},$version))") { value ->
            askingSelection=false
            if(selectionMode!==mode || !isAttachedToWindow || selectionVersion!=version)return@evaluateJavascript
            val data=runCatching{JSONObject(org.json.JSONTokener(value).nextValue().toString())}.getOrNull()
            if(data==null){evaluateJavascript("reportSelection()",null);return@evaluateJavascript}
            finishSelection()
            if(action=="复制") {
                val clipboard=activity.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("原文",data.getString("text")))
                if(android.os.Build.VERSION.SDK_INT<33)android.widget.Toast.makeText(activity,"已复制",android.widget.Toast.LENGTH_SHORT).show()
            } else if(action=="从本句听")onListenSelection(data.getJSONObject("selected"))
            else onAskSelection(data.getJSONObject("selected"))
        }
    }
    fun finishSelection():Boolean {
        val mode=selectionMode
        removeCallbacks(showSelectionMenu);selectionMenu.dismiss();selectionRect=null
        mode?.finish()
        if(mode!=null)evaluateJavascript("getSelection().removeAllRanges()",null)
        return mode!=null
    }
    @SuppressLint("ClickableViewAccessibility") // WebView handles DOM clicks and its accessibility tree.
    override fun onTouchEvent(event:android.view.MotionEvent):Boolean {
        when(event.actionMasked){
            android.view.MotionEvent.ACTION_DOWN->{touchingSelection=true;removeCallbacks(showSelectionMenu);selectionMenu.hide()}
            android.view.MotionEvent.ACTION_UP,android.view.MotionEvent.ACTION_CANCEL->{touchingSelection=false;postDelayed(showSelectionMenu,180)}
        }
        return super.onTouchEvent(event)
    }
    override fun onDetachedFromWindow(){finishSelection();super.onDetachedFromWindow()}
    override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int){
        if(oldw>0 && oldh>0 && (w!=oldw || h!=oldh))finishSelection()
        super.onSizeChanged(w,h,oldw,oldh)
    }
    override fun destroy(){finishSelection();super.destroy()}
    companion object { fun escape(text: String) = text.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;") }
}
