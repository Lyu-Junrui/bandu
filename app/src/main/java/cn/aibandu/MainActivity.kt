package cn.aibandu

import android.app.Activity
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

class MainActivity: Activity() {
    lateinit var store: Store
    private lateinit var engine: AiEngine
    private lateinit var root: LinearLayout
    private val ui by lazy {UiKit(this)}
    private val knowledgeViews by lazy {KnowledgeViews(this,ui)}
    private val speechUi by lazy {SpeechUi(this,store,{if(screen=="read")ReadingPreferences.from(store.config()).colors else null}){id,segment,offset->
        val returnTo=when(screen){"knowledge"->{val b=activeBook;({lecture(b)})};"chat"->{val b=activeBook;val s=activeScope;val c=activeConversation;({chat(b,s,c)})};else->({shelf()})}
        navigate(returnTo,{read(id,obj("segment" to segment,"offset" to offset))})
    }}
    private val speechFloat by lazy {SpeechFloat(this,{if(screen=="read")ReadingPreferences.from(store.config()).colors else null},listen={speechUi.resume()})}
    private val speechObserver:(SpeechState)->Unit={state->speechFloat.render(state,screen!="shelf" && screen!="profile" && screen!="read" && screen!="chat" && screen!="history" && screen!="note");updateListeningBar(state);updateReaderSpeech(state);discussionChrome?.updateSpeech(state.playing && state.source.startsWith("answer:$activeBook:$activeConversation:"))}
    private var overviewStamp=""
    private var updateOverview:((JSONObject)->Unit)?=null
    private lateinit var toolbarActions: LinearLayout
    private val handler=Handler(Looper.getMainLooper())
    private val back=java.util.ArrayDeque<()->Unit>()
    private var screen="shelf"
    private var activeBook=""
    private var activeScope=""
    private var activeConversation=""
    private var reader: ReaderView?=null
    private var readerChrome: ReaderChrome?=null
    private var discussionChrome: DiscussionChrome?=null
    private var historyDrawer: ConversationHistoryDrawer?=null
    private var notesPage: NotesPage?=null
    private var noteEditor: NoteEditorPage?=null
    private var activeNote=""
    private var voiceNote: String?=null
    private val notePositions=mutableMapOf<String,Int>()
    private var noteTitleRefresh:(()->Unit)?=null
    private var noteTitlesPending=false
    private val notesStates=mutableMapOf<String,NotesPage.State>()
    private var historyBackgroundFocusability=ViewGroup.FOCUS_BEFORE_DESCENDANTS
    private var historyBackgroundFocusable=false
    private var historyBackgroundTouchFocusable=false
    private var readerBook=""
    private var readLocation: JSONObject?=null
    private var chatScroller: ScrollView?=null
    private var readingPageLabel: TextView?=null
    private var chatScrollKey=""
    private val chatPositions=mutableMapOf<String,Int>()
    // A streaming answer is written into its own bubble; the page around it is never rebuilt.
    private var chatThread: LinearLayout?=null
    private var chatHeader: LinearLayout?=null
    private var chatWelcome: View?=null
    private var liveBlock: LinearLayout?=null
    private data class AnswerBinding(val key:String,val answer:LiveAnswer)
    @Volatile private var liveBinding:AnswerBinding?=null
    private val streamTexts=java.util.concurrent.ConcurrentHashMap<String,String>()
    private var chatInput: EditText?=null
    private var chatSend: ImageButton?=null
    private var voiceConversation: String?=null
    private val generatingKeys=java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private var chatFollow=true
    private var indexBook=""
    private var indexCache: BookIndex?=null
    private var searchDialog:AlertDialog?=null
    private var chatAttachmentDialog:AlertDialog?=null
    private var chatMoreDialog:AlertDialog?=null
    companion object {
        // No Views or Activity references; session data survives Activity recreation.
        private val searchSessions=mutableMapOf<String,SearchSession>()
    }
    private var draftSaver: (()->Unit)?=null
    private var listeningBar:LinearLayout?=null
    private var listeningTitle:TextView?=null
    private var listeningStatus:TextView?=null
    private var listeningPlay:ImageButton?=null
    private var listeningStop:View?=null
    private var listeningArtwork:ImageView?=null
    private var listeningBookId:String?=null
    private var shelfFilter="全部"
    private val libraryState=LibraryState()
    private var mcpSettingsPage: BanduMcpSettings?=null
    private val mcpCertificateRequest=15
    private val mcpNotificationRequest=16
    private val refresh=object: Runnable { override fun run() {
        if(screen=="knowledge")refreshOverview()
        if(noteTitlesPending && screen in setOf("notes","note"))refreshNoteTitles(activeBook)
        handler.postDelayed(this,1500)
    } }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store=Store.get(this);engine=AiEngine(store)
        if(store.config().optInt("readerLayoutVersion",0)<2) {
            store.update("config") { config ->
                val previous=ReadingPreferences.from(config)
                previous.copy(
                    theme=if(previous.theme=="night")"night" else "white",
                    margin=previous.margin.coerceAtMost(24),
                    paragraphSpacing=previous.paragraphSpacing.coerceAtMost(0.25)
                ).writeTo(config)
                config.put("readerLayoutVersion",2)
            }
        }
        if(android.os.Build.VERSION.SDK_INT>=33)onBackInvokedDispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT) { navigateBack() }
        // A killed process leaves partial messages visible, never finalized.
        store.books().forEach { b ->
            if(b.getJSONArray("conversations").objects().any { c -> c.getJSONArray("messages").objects().any { it.optString("state")=="generating" && !AiTasks.active.containsKey("${b.getString("id")}:${c.getString("id")}") } }) {
                store.update(b.getString("id")) { book -> book.getJSONArray("conversations").objects().forEach { c -> c.getJSONArray("messages").objects().filter { it.optString("state")=="generating" && !AiTasks.active.containsKey("${b.getString("id")}:${c.getString("id")}") }.forEach { it.put("state","incomplete").put("error","上次生成被中断，可重试") } } }
            }
        }
        if(intent.action==BanduMcpService.OPEN || savedInstanceState?.getBoolean("mcpSettings")==true){
            shelf();openMcpFromNotification()
        }
        else if(intent.getBooleanExtra("speech",false)){shelf();speechUi.resume()} else if(savedInstanceState==null)showStartup() else shelf()
        SpeechService.observe(speechObserver)
        handler.post(refresh);AnalysisJob.schedule(this)
    }
    private fun showStartup() {
        screen="startup"
        configureReadingWindow(null)
        val page=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER
            setBackgroundColor(UiKit.BACKGROUND);setPadding(dp(28),dp(24),dp(28),dp(24))
            fitsSystemWindows=true
        }
        val brand=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            gravity=Gravity.CENTER_HORIZONTAL
        }
        val brandTypeface=android.graphics.Typeface.createFromAsset(assets,"fonts/NotoSerifSC-Regular.otf")
        brand.addView(ImageView(this).apply {
            setImageResource(R.drawable.logo_mark)
            scaleType=ImageView.ScaleType.FIT_CENTER
            importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
        },LinearLayout.LayoutParams(dp(92),dp(92)))
        brand.addView(ui.text(getString(R.string.app_name),36f,UiKit.GREEN).apply {
            letterSpacing=.12f;gravity=Gravity.CENTER
            typeface=android.graphics.Typeface.create(brandTypeface,android.graphics.Typeface.BOLD)
            includeFontPadding=false;setPadding(0,0,0,0);setLineSpacing(0f,1f)
        },LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(22)})
        brand.addView(ui.text(getString(R.string.brand_tagline),14f,UiKit.MUTED).apply {
            letterSpacing=.04f;gravity=Gravity.CENTER
            typeface=brandTypeface
            includeFontPadding=false;setPadding(0,0,0,0);setLineSpacing(0f,1.15f)
        },LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(12)})
        val content=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            // Share spare height around the brand so short screens can still scroll naturally.
            addView(View(this@MainActivity),LinearLayout.LayoutParams(-1,0,.4f))
            addView(brand,LinearLayout.LayoutParams(-1,-2))
            addView(View(this@MainActivity),LinearLayout.LayoutParams(-1,0,.6f))
        }
        val scroll=ScrollView(this).apply{isFillViewport=true;defaultFocusHighlightEnabled=false;addView(content)}
        page.addView(scroll,LinearLayout.LayoutParams(-1,-1))
        setContentView(page)
        // Start the short brand moment after layout; recreation and return from background skip it.
        page.post {handler.postDelayed({if(!isFinishing && !isDestroyed && screen=="startup")shelf()},1000)}
    }
    override fun onPause(){mcpSettingsPage?.conceal();draftSaver?.invoke();super.onPause()}
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("mcpSettings",screen=="mcpSettings")
    }
    override fun onDestroy(){SpeechService.removeObserver(speechObserver);speechFloat.destroy();speechUi.close();searchDialog?.dismiss();searchDialog=null;chatAttachmentDialog?.dismiss();chatAttachmentDialog=null;chatMoreDialog?.dismiss();chatMoreDialog=null;liveBinding?.answer?.stop();liveBinding=null;handler.removeCallbacksAndMessages(null);reader?.destroy();super.onDestroy()}
    override fun onNewIntent(intent:Intent){
        super.onNewIntent(intent);setIntent(intent)
        if(intent.action==BanduMcpService.OPEN)openMcpFromNotification()
        else if(intent.getBooleanExtra("speech",false))speechUi.resume()
    }
    @SuppressLint("GestureBackNavigation")
    @Deprecated("Platform dispatcher is registered on API 33+") override fun onBackPressed(){navigateBack()}
    private fun navigateBack(){
        if(screen=="note" && noteEditor?.flush()==false)return
        if(historyDrawer!=null){closeHistory();if(screen=="history")navigateBack();return}
        if(screen=="chat" && discussionChrome?.menuVisible==true){discussionChrome?.showControls(false);return}
        if(screen=="notes" && notesPage?.hideSearch()==true)return
        if(screen=="read" && reader?.finishSelection()==true)return
        if(screen=="read" && readerChrome?.menuVisible==true){readerChrome?.showControls(false);return}
        draftSaver?.invoke();if(back.isNotEmpty())back.removeLast().invoke() else if(screen!="shelf")shelf() else finish()
    }
    override fun onWindowFocusChanged(hasFocus:Boolean){super.onWindowFocusChanged(hasFocus);if(hasFocus && screen=="read" && ::store.isInitialized)configureReadingWindow(ReadingPreferences.from(store.config()))}
    @Suppress("DEPRECATION")
    private fun configureReadingWindow(p:ReadingPreferences?) {
        val full=p?.fullscreen==true
        val light=p?.theme!="night"
        val tools=full && readerChrome?.menuVisible==true
        val appearance=full && readerChrome?.appearanceVisible==true
        var flags=if(light)View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR else 0
        if(full) {
            flags=flags or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            if(!tools)flags=flags or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            if(appearance)flags=flags or View.SYSTEM_UI_FLAG_FULLSCREEN
        }
        if(android.os.Build.VERSION.SDK_INT>=30)window.setDecorFitsSystemWindows(!full)
        window.decorView.systemUiVisibility=flags
        window.attributes=window.attributes.apply{
            screenBrightness=p?.brightness?:-1f
            if(android.os.Build.VERSION.SDK_INT>=28)layoutInDisplayCutoutMode=if(full)android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES else android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
        }
        window.statusBarColor=p?.colors?.backgroundInt?:UiKit.BACKGROUND;window.navigationBarColor=p?.colors?.backgroundInt?:UiKit.BACKGROUND
        if(android.os.Build.VERSION.SDK_INT>=29)window.isNavigationBarContrastEnforced=true
        if(android.os.Build.VERSION.SDK_INT>=30)window.insetsController?.apply{
            systemBarsBehavior=android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if(full && !tools)hide(android.view.WindowInsets.Type.systemBars()) else {
                show(android.view.WindowInsets.Type.systemBars())
                if(appearance)hide(android.view.WindowInsets.Type.statusBars())
            }
        }
        if(::root.isInitialized) {
            root.setBackgroundColor(p?.colors?.backgroundInt?:UiKit.BACKGROUND)
            root.requestApplyInsets()
        }
    }
    private fun dp(n: Int)=(n*resources.displayMetrics.density).toInt()
    private fun label(text: String, size: Float=16f): TextView = ui.text(text,size,if(size<=14f)UiKit.MUTED else UiKit.INK,size>=20f).apply{if(size>=15f && size<20f)setTextIsSelectable(true)}
    private fun button(text: String, action: ()->Unit) = ui.button(text,action=action)
    private fun primary(text: String,icon: String?=null,action: ()->Unit) = ui.button(text,Action.PRIMARY,icon,action)
    private fun textButton(text: String,action: ()->Unit) = ui.button(text,Action.TEXT,action=action)
    private fun row(parent: LinearLayout, vararg children: View): LinearLayout = LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL;children.forEach { addView(it,LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f).apply{setMargins(dp(3),dp(3),dp(3),dp(3))}) };parent.addView(this) }
    private fun column(parent: LinearLayout): LinearLayout = ui.card(parent)
    private fun scroll(parent: LinearLayout, weight: Boolean=true): LinearLayout {
        val s=ScrollView(this).apply {isFillViewport=true;isVerticalScrollBarEnabled=false;defaultFocusHighlightEnabled=false};val c=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL;setPadding(dp(20),dp(6),dp(20),dp(20)) };s.addView(c)
        parent.addView(s,if(weight)LinearLayout.LayoutParams(-1,0,1f) else LinearLayout.LayoutParams(-1,-2));return c
    }
    private fun hairline(parent: LinearLayout) {parent.addView(View(this).apply{setBackgroundColor(UiKit.LINE)},LinearLayout.LayoutParams(-1,dp(1)))}
    private fun show(name: String,title: String,subtitle: String?=null): LinearLayout {
        if(name!="mcpSettings")mcpSettingsPage=null
        chatAttachmentDialog?.dismiss();chatAttachmentDialog=null
        chatMoreDialog?.dismiss();chatMoreDialog=null
        closeHistory()
        if(screen=="chat")chatPositions[chatScrollKey]=chatScroller?.scrollY?:0
        // The old bubble belongs to the view being replaced; the stream keeps running and is
        // re-attached by whichever page shows the conversation next.
        liveBinding?.answer?.stop();liveBinding=null
        updateOverview=null
        if(screen=="note")notePositions["$activeBook:$activeNote"]=noteEditor?.scroller?.scrollY?:0
        draftSaver?.invoke();draftSaver=null;discussionChrome=null;notesPage=null;noteEditor=null;noteTitleRefresh=null;noteTitlesPending=false;screen=name
        listeningBar=null;listeningTitle=null;listeningStatus=null;listeningPlay=null;listeningStop=null;listeningArtwork=null;listeningBookId=null
        if(name!="read"){readerChrome=null;configureReadingWindow(null)}
        if(name in setOf("settings","aiSettings","backupSettings","mcpSettings","notes","note")) {
            if(android.os.Build.VERSION.SDK_INT>=30)window.setDecorFitsSystemWindows(false)
            window.decorView.systemUiVisibility=View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        }
        root=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL;setBackgroundColor(UiKit.BACKGROUND) }
        root.setOnApplyWindowInsetsListener { v,insets ->
            if(screen=="read" && ReadingPreferences.from(store.config()).fullscreen) {
                // Keep a stable reading viewport even while system bars are hidden.
                // Stable bar insets also protect gesture navigation and landscape cutouts.
                if(android.os.Build.VERSION.SDK_INT>=30) {
                    val safe=insets.getInsetsIgnoringVisibility(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout())
                    v.setPadding(safe.left,safe.top,safe.right,safe.bottom)
                } else {
                    val windowInsets=window.decorView.rootWindowInsets?:insets
                    val cutout=android.graphics.Rect()
                    if(android.os.Build.VERSION.SDK_INT>=28)windowInsets.displayCutout?.let {
                        cutout.set(it.safeInsetLeft,it.safeInsetTop,it.safeInsetRight,it.safeInsetBottom)
                    }
                    v.setPadding(maxOf(windowInsets.stableInsetLeft,cutout.left),
                        maxOf(windowInsets.stableInsetTop,cutout.top),
                        maxOf(windowInsets.stableInsetRight,cutout.right),
                        maxOf(windowInsets.stableInsetBottom,cutout.bottom))
                }
            } else if(screen=="chat") {
                if(android.os.Build.VERSION.SDK_INT>=30) {
                    val safe=insets.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout())
                    val keyboard=insets.getInsets(android.view.WindowInsets.Type.ime())
                    v.setPadding(safe.left,0,safe.right,0)
                    discussionChrome?.setSystemInsets(safe.top,maxOf(safe.bottom,keyboard.bottom))
                } else {
                    v.setPadding(insets.systemWindowInsetLeft,0,insets.systemWindowInsetRight,0)
                    discussionChrome?.setSystemInsets(insets.systemWindowInsetTop,insets.systemWindowInsetBottom)
                }
            } else if(screen in setOf("notes","note")) {
                v.setPadding(insets.systemWindowInsetLeft,maxOf(insets.systemWindowInsetTop,ui.chatDp(48)),
                    insets.systemWindowInsetRight,insets.systemWindowInsetBottom)
            } else if(screen in setOf("settings","aiSettings","backupSettings")) {
                v.setPadding(insets.systemWindowInsetLeft,maxOf(insets.systemWindowInsetTop,ui.settingsDp(48f)),
                    insets.systemWindowInsetRight,insets.systemWindowInsetBottom)
            } else v.setPadding(insets.systemWindowInsetLeft,insets.systemWindowInsetTop,insets.systemWindowInsetRight,insets.systemWindowInsetBottom)
            insets
        }
        setContentView(root);root.requestApplyInsets()
        if(name in setOf("notes","note")) {
            toolbarActions=LinearLayout(this)
            speechFloat.render(SpeechService.state,false)
            return root
        }
        if(name in setOf("settings","aiSettings","backupSettings","mcpSettings")) {
            root.setBackgroundColor(UiKit.SETTINGS_BACKGROUND)
            window.statusBarColor=UiKit.SETTINGS_BACKGROUND
            window.navigationBarColor=UiKit.SETTINGS_BACKGROUND
            toolbarActions=LinearLayout(this)
            root.addView(ui.settingsHeader(title){onBackPressed()})
            speechFloat.render(SpeechService.state,true)
            return root
        }
        val header=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL;minimumHeight=dp(if(name=="shelf")70 else 58);setPadding(dp(if(name=="shelf")20 else 6),dp(6),dp(8),dp(6)) }
        if(name!="shelf")header.addView(ui.iconButton("back","返回") {onBackPressed()})
        val titles=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER_VERTICAL;setPadding(dp(if(name=="shelf")0 else 4),0,0,0)}
        titles.addView(ui.text(title,if(name=="shelf")26f else 17.5f,UiKit.INK,true).apply{setSingleLine(true);ellipsize=android.text.TextUtils.TruncateAt.END;contentDescription=title;setPadding(0,0,0,0)})
        // A model name under the title is the whole point of the chat header: you always know which service answers.
        if(subtitle!=null)titles.addView(ui.text(subtitle,11.5f,UiKit.MUTED).apply{setSingleLine(true);ellipsize=android.text.TextUtils.TruncateAt.END;setPadding(0,dp(2),0,0)})
        header.addView(titles,LinearLayout.LayoutParams(0,-2,1f))
        toolbarActions=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL};toolbarActions.addView(ui.iconButton("audio","断点续听"){speechUi.resume()});header.addView(toolbarActions);root.addView(header)
        speechFloat.render(SpeechService.state,name!="shelf" && name!="profile" && name!="read" && name!="chat")
        return root
    }
    private fun navigate(returnTo: ()->Unit, next: ()->Unit){back.addLast(returnTo);next()}
    private fun toast(text: String){Toast.makeText(this,text,Toast.LENGTH_LONG).show()}
    private fun sheet(title:String,subtitle:String?=null)=AppSheet(this,title,subtitle,if(screen=="read")ReadingPreferences.from(store.config()).colors else null)
    private fun message(title:String,text:String)=sheet(title).message(text).action("知道了",true).show()
    private fun error(e: Exception){message("操作未完成",e.message?:e.javaClass.simpleName)}
    private fun confirm(title: String,message: String, action: ()->Unit){sheet(title).message(message).action("取消").action("确认",true,title.contains("删除") || title.contains("清除")){runCatching(action).onFailure { error(it as Exception) }}.show()}
    private fun status(b: JSONObject): String = Rules.analysisLabel(b,Provider.configured(store.config()))
    private fun copyText(text: String) {
        if(text.isBlank())return
        (getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("伴读",text))
        toast("已复制")
    }
    private fun importBook(){startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply{type="*/*";addCategory(Intent.CATEGORY_OPENABLE)},10)}
    fun shelf() {
        back.clear()
        show("shelf",getString(R.string.app_name))
        root.removeAllViews()
        root.addView(LibraryView(this,store.books(),
            coverFile={id,path->File(store.folder(id),"content/$path")},
            importedAt={id->File(store.folder(id),"original.epub").lastModified()},
            onOpen={id->navigate({shelf()},{read(id)})},
            onManage={id->bookActions(id)},
            onImport={importBook()},state=libraryState,initialFilter=shelfFilter),LinearLayout.LayoutParams(-1,0,1f))
        addListeningBar()
    }
    private fun addListeningBar() {
        val bar=LinearLayout(this).apply {
            gravity=Gravity.CENTER_VERTICAL
            setPadding(dp(18),dp(6),dp(8),dp(6))
            background=ui.frostedSurface(radius=0,stroke=false)
        }
        val open=LinearLayout(this).apply {
            gravity=Gravity.CENTER_VERTICAL
            isClickable=true;isFocusable=true;contentDescription="断点续听";background=ui.tap(0)
            setOnClickListener{speechUi.resume()}
        }
        listeningArtwork=ImageView(this).apply {
            setImageDrawable(ui.icon("audio",UiKit.TOOL));background=ui.surface(UiKit.SEARCH,8)
            clipToOutline=true
            setPadding(dp(10),dp(10),dp(10),dp(10));importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        open.addView(listeningArtwork,LinearLayout.LayoutParams(dp(44),dp(44)))
        val text=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(12),0,dp(8),0)}
        listeningTitle=ui.text("",15f,UiKit.INK,true).apply{setSingleLine();ellipsize=android.text.TextUtils.TruncateAt.END;setPadding(0,0,0,0)}
        listeningStatus=ui.text("",12f,UiKit.MUTED).apply{setPadding(0,dp(3),0,0)}
        text.addView(listeningTitle);text.addView(listeningStatus)
        open.addView(text,LinearLayout.LayoutParams(0,-2,1f))
        bar.addView(open,LinearLayout.LayoutParams(0,dp(52),1f))
        listeningPlay=ui.iconCircle("play","继续朗读",UiKit.WHITE,UiKit.TOOL) {
            if(SpeechService.state.playing)SpeechService.command(this,SpeechService.PAUSE) else speechUi.resume()
        }.apply{scaleType=ImageView.ScaleType.FIT_CENTER;setPadding(dp(8),dp(8),dp(8),dp(8))}
            .also{bar.addView(it,LinearLayout.LayoutParams(dp(48),dp(48)))}
        listeningStop=ui.iconButton("close","停止朗读"){SpeechService.command(this,SpeechService.STOP)}
            .also{bar.addView(it)}
        root.addView(bar);listeningBar=bar
        updateListeningBar(SpeechService.state)
    }
    private fun updateListeningBar(state:SpeechState) {
        if(listeningBar==null)return
        val bookId=if(state.active)state.bookId else store.config().optString("lastSpeechBook")
        val book=if(bookId.isBlank())null else store.read(bookId).takeIf{it.has("id")}
        val hasContent=state.active || book!=null
        if(listeningArtwork!=null && listeningBookId!=bookId) {
            listeningBookId=bookId
            val cover=book?.optString("cover").orEmpty()
            val image=if(cover.isBlank())null else runCatching {
                val file=File(store.folder(bookId),"content/$cover")
                val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
                BitmapFactory.decodeFile(file.path,bounds)
                var sample=1
                while(bounds.outWidth/sample>dp(88)*2 || bounds.outHeight/sample>dp(88)*2)sample*=2
                BitmapFactory.decodeFile(file.path,BitmapFactory.Options().apply{inSampleSize=sample})
            }.getOrNull()
            listeningArtwork?.apply {
                if(image!=null){setPadding(0,0,0,0);scaleType=ImageView.ScaleType.CENTER_CROP;setImageBitmap(image)}
                else{setPadding(dp(10),dp(10),dp(10),dp(10));scaleType=ImageView.ScaleType.FIT_CENTER;setImageDrawable(ui.icon("audio",UiKit.TOOL))}
            }
        }
        listeningTitle?.text=if(state.active)state.title else book?.optString("title") ?: "听书"
        val status=when(state.status){"loading"->"准备中";"playing"->"朗读中";"error"->"朗读未完成";"complete"->"已完成";else->"已暂停"}
        listeningStatus?.text=when {
            !hasContent->"在阅读页点击听，开始听书"
            !state.active->"断点续听"
            state.total>0->"$status · ${minOf(state.index+1,state.total)} / ${state.total} 段"
            else->status
        }
        listeningStop?.isEnabled=state.active
        listeningPlay?.apply {
            isEnabled=hasContent
            setImageDrawable(ui.icon(if(state.playing)"pause" else "play",UiKit.TOOL))
            contentDescription=if(state.playing)"暂停朗读" else "继续朗读"
        }
    }
    private fun profile() {
        back.clear();show("profile","我");root.removeAllViews()
        val tools=LinearLayout(this).apply{gravity=Gravity.END;setPadding(dp(12),dp(10),dp(12),0)}
        tools.addView(ui.iconButton("tune","设置"){navigate({profile()},{settings()})});root.addView(tools)
        val content=scroll(root)
        val identity=LinearLayout(this).apply{gravity=Gravity.CENTER_VERTICAL;setPadding(dp(2),dp(20),0,dp(20))}
        identity.addView(ImageView(this).apply {
            setImageResource(R.drawable.logo_mark);background=ui.frostedSurface(circle=true)
            setPadding(dp(14),dp(14),dp(14),dp(14));importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
        },LinearLayout.LayoutParams(dp(70),dp(70)))
        identity.addView(ui.text("我的阅读",25f,UiKit.INK,true).apply{setPadding(dp(18),0,0,0)})
        content.addView(identity)
        val books=store.books()
        val reading=books.count{Rules.readingFraction(it)>0 && Rules.readingFraction(it)<1}
        val finished=books.count{Rules.readingFraction(it)>=1}
        val totalNotes=books.sumOf{it.optJSONArray("notes")?.length()?:0}
        val totalChats=books.sumOf{it.optJSONArray("conversations")?.length()?:0}
        val summary=ui.card(content).apply{
            setPadding(dp(22),dp(14),dp(22),dp(14))
            (layoutParams as LinearLayout.LayoutParams).setMargins(0,0,0,0)
        }
        val summaryRow=LinearLayout(this).apply{gravity=Gravity.CENTER_VERTICAL;minimumHeight=dp(56)}
        summaryRow.addView(ui.text("我的书籍",18f,UiKit.INK,true),LinearLayout.LayoutParams(0,-2,1f))
        summaryRow.addView(ui.text("${books.size} 本",26f,UiKit.TOOL));summary.addView(summaryRow)
        fun stat(icon:String,title:String,value:Int,color:Int,action:()->Unit):LinearLayout {
            return LinearLayout(this).apply {
                orientation=LinearLayout.VERTICAL;minimumHeight=dp(96);background=ui.controlBackground(UiKit.WHITE,24)
                defaultFocusHighlightEnabled=false
                setPadding(dp(18),dp(16),dp(14),dp(16));isClickable=true;isFocusable=true
                contentDescription="$title，$value";setOnClickListener{action()}
                val head=LinearLayout(this@MainActivity).apply{gravity=Gravity.CENTER_VERTICAL}
                head.addView(ImageView(this@MainActivity).apply{setImageDrawable(ui.icon(icon,Color.WHITE));background=ui.frostedSurface(color,circle=true);setPadding(dp(7),dp(7),dp(7),dp(7));importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO},LinearLayout.LayoutParams(dp(30),dp(30)))
                head.addView(ui.text(title,18f,UiKit.INK,true).apply{
                    typeface=android.graphics.Typeface.create("sans-serif-medium",android.graphics.Typeface.NORMAL)
                    includeFontPadding=false;setPadding(dp(9),0,0,0)
                })
                addView(head)
                addView(ui.text("$value",18f,UiKit.MUTED).apply{includeFontPadding=false;setPadding(dp(39),dp(6),0,0)})
            }
        }
        fun pair(left:View,right:View) {
            val line=LinearLayout(this)
            line.addView(left,LinearLayout.LayoutParams(0,-2,1f).apply{rightMargin=dp(6)})
            line.addView(right,LinearLayout.LayoutParams(0,-2,1f).apply{leftMargin=dp(6)})
            content.addView(line,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(12)})
        }
        pair(stat("book","在读",reading,0xff57aa98.toInt()){shelfFilter="在读";shelf()},stat("check-circle","读完",finished,0xff63adc4.toInt()){shelfFilter="读完";shelf()})
        pair(stat("note","笔记",totalNotes,0xff6e9fc2.toInt()){chooseBook("阅读笔记"){notes(it)}},stat("chat","讨论",totalChats,0xff8d9fca.toInt()){chooseBook("对话历史"){conversationHistory(it,"*")}})
        val preferences=ui.card(content).apply{
            setPadding(dp(16),dp(6),dp(16),dp(6))
            (layoutParams as LinearLayout.LayoutParams).setMargins(0,dp(12),0,0)
        }
        settingsEntry(preferences,"settings","设置"){navigate({profile()},{settings()})}
        addListeningBar()
    }
    private fun chooseBook(title:String,action:(String)->Unit) {
        val books=store.books()
        if(books.isEmpty()){toast("请先导入一本 EPUB");return}
        sheet(title).options(books.map{book->SheetAction(book.optString("title"),icon="book") {
            navigate({profile()},{action(book.getString("id"))})
        }}).show()
    }
    @Deprecated("Document picker compatibility") override fun onActivityResult(request: Int,result: Int,data: Intent?) {
        super.onActivityResult(request,result,data)
        if(request==14) {
            val target=voiceNote;voiceNote=null
            if(result==RESULT_OK && screen=="note" && target=="$activeBook:$activeNote") {
                val spoken=data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty()
                if(spoken.isNotBlank())noteEditor?.insert(spoken)
            }
            return
        }
        if(request==13) {
            val target=voiceConversation
            voiceConversation=null
            if(result!=RESULT_OK || screen!="chat" || target!="$activeBook:$activeConversation")return
            val spoken=data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty()
            val input=chatInput?:return
            if(spoken.isBlank() || !input.isEnabled)return
            val start=input.selectionStart.coerceAtLeast(0)
            val end=input.selectionEnd.coerceAtLeast(start)
            input.text.replace(start,end,spoken)
            input.setSelection(start+spoken.length)
            draftSaver?.invoke()
            return
        }
        if(result!=RESULT_OK)return
        val uri=data?.data?:return
        when(request){10->importEpub(uri);11->writeBackup(uri);12->inspectBackup(uri);mcpCertificateRequest->writeMcpCertificate(uri)}
    }
    private fun importEpub(uri: android.net.Uri) {
        toast("正在导入 EPUB…")
        AiTasks.chat.execute {
            val id="book:"+UUID.randomUUID().toString();val folder=store.folder(id)
            try {
                folder.mkdirs();val epub=File(folder,"original.epub")
                contentResolver.openInputStream(uri)?.use { input -> epub.outputStream().use { out ->
                    val buffer=ByteArray(8192);var total=0L
                    while(true){val n=input.read(buffer);if(n<0)break;total+=n;require(total<=120L*1024*1024) {"EPUB 文件超过 120MB"};out.write(buffer,0,n)}
                } }?:error("无法读取所选文件")
                val book=Epub.parse(epub,File(folder,"content")).put("id",id)
                store.update(id) { b -> book.keys().forEach { b.put(it,book.get(it)) } }
                AnalysisJob.schedule(this)
                runOnUiThread { if(screen=="shelf")shelf();toast("导入完成，可开始阅读") }
            } catch(e: Exception){folder.deleteRecursively();runOnUiThread {error(e)}}
        }
    }
    private val appVersion: String get() = runCatching {packageManager.getPackageInfo(packageName,0).versionName?:""}.getOrDefault("")
    private fun backupName(): String = "伴读-备份-"+java.text.SimpleDateFormat("yyyyMMdd-HHmm",java.util.Locale.getDefault()).format(java.util.Date())+".zip"
    private fun dateText(at: Long): String = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm",java.util.Locale.getDefault()).format(java.util.Date(at))
    private fun exportBackup() = startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
        addCategory(Intent.CATEGORY_OPENABLE);type="application/zip";putExtra(Intent.EXTRA_TITLE,backupName())
    },11)
    private fun pickBackup() = startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
        addCategory(Intent.CATEGORY_OPENABLE);type="*/*"
    },12)
    private fun writeBackup(uri: android.net.Uri) {
        toast("正在导出备份…")
        AiTasks.chat.execute {
            try {
                val out=contentResolver.openOutputStream(uri,"w")?:error("无法写入所选位置")
                val m=out.use {store.exportBackup(it,appVersion,System.currentTimeMillis())}
                val size=android.text.format.Formatter.formatFileSize(this,m.totalBytes)
                runOnUiThread {message("导出完成","已保存 ${m.books.size} 本书、${m.entries.size} 个文件，共 $size。\n\n备份不含 API Key 与 TTS Key；文件含你的藏书和私人笔记，请自行保管，不要分享。")}
            } catch(e: Exception){runOnUiThread {error(e)}}
        }
    }
    private fun inspectBackup(uri: android.net.Uri) {
        toast("正在检查备份…")
        AiTasks.chat.execute {
            try {
                val input=contentResolver.openInputStream(uri)?:error("无法读取所选文件")
                val m=input.use {DataBackup.inspect(it)}
                runOnUiThread {confirmRestore(uri,m)}
            } catch(e: Exception){runOnUiThread {error(e)}}
        }
    }
    private fun confirmRestore(uri: android.net.Uri,m: DataBackup.Manifest) {
        val local=store.books().map {it.getString("id")}.toSet()
        val overlap=m.books.count {it.id in local}
        val names=m.books.take(5).joinToString("\n") {"· "+it.title.ifBlank {"未命名"}}
        val more=if(m.books.size>5)"\n· 等 ${m.books.size} 本书" else ""
        val text="备份时间：${dateText(m.createdAt)}\n来源版本：${m.appVersion.ifBlank {"未知"}}\n含 ${m.books.size} 本书、${m.entries.size} 个文件\n$names$more\n\n其中 $overlap 本与本机同名，将被备份内容覆盖；本机其他书籍保留。接口与偏好按备份恢复，API Key 与 TTS Key 不在备份内，保留本机现有密钥。\n\n恢复会停止正在生成或朗读的内容。"
        confirm("恢复这份备份？",text) {doRestore(uri)}
    }
    private fun doRestore(uri: android.net.Uri) {
        toast("正在恢复，请稍候…")
        AiTasks.active.keys.toList().forEach {AiTasks.stop(it)}
        reader?.destroy();reader=null;readerBook=""
        AiTasks.chat.execute {
            try {
                val input=contentResolver.openInputStream(uri)?:error("无法读取所选文件")
                val m=input.use {store.restoreBackup(it)}
                runOnUiThread {shelf();message("恢复完成","已恢复 ${m.books.size} 本书及设置。若备份来自其他设备，请在「设置 → AI 配置」和「设置 → 语音朗读 · TTS」重新填写密钥。")}
            } catch(e: Exception){runOnUiThread {error(e)}}
        }
    }
    private fun bookActions(id: String) {
        sheet("书籍管理",store.read(id).optString("title")).options(listOf(
            *if(BookOverview.needsGeneration(store.read(id)))arrayOf(
                SheetAction("生成本书总览","阅读全文后生成一篇固定讲解","spark"){retryOverview(id)},
                SheetAction("暂停生成","保留阅读、讨论与笔记","pause"){store.update(id){it.put("analysisPaused",true).put("status","总览生成已暂停")};AiTasks.stop("$id:analysis")}
            ) else emptyArray(),
            SheetAction("删除书籍","同时移除原文、笔记与对话","delete",true){confirm("删除书籍？","删除原文、阅读位置、讲解、聊天、笔记与记忆；无法恢复。") {AiTasks.stopBook(id);if(readerBook==id){reader?.destroy();reader=null;readerBook=""};store.delete(id);searchSessions.remove(id);shelf()}}
        )).show()
    }
    fun read(id: String, jump: JSONObject?=null) {
        val b=store.read(id);if(!b.has("id")){shelf();return}
        activeBook=id;show("read",b.getString("title"))
        root.removeAllViews()
        val p=ReadingPreferences.from(store.config());root.setBackgroundColor(p.colors.backgroundInt)
        configureReadingWindow(p)
        if(readerBook!=id || reader==null){reader?.destroy();readerBook=id;reader=ReaderView(this,b) { info ->
            readLocation=info.getJSONObject("position")
            store.saveReadingPosition(id,info.getJSONObject("position"),screen=="read" && activeBook==id)
            if(screen=="read" && activeBook==id){readerChrome?.update(info);updateReaderSpeech(SpeechService.state)}
        }}
        val r=reader!!
        (r.parent as? ViewGroup)?.removeView(r)
        val chrome=ReaderChrome(this,b,r,
            onToc={readerChrome?.showControls(false);toc(id)},
            onExplain={readerChrome?.showControls(false);explainCurrentPage(id,b)},
            onNotes={readerChrome?.showControls(false);navigate({read(id)},{notes(id)})},
            onListen={
                val state=SpeechService.state
                if(state.bookId==id && state.playing)SpeechService.command(this,SpeechService.PAUSE)
                else speechUi.resumeBook(id,onResumed={segment,offset->
                    if(screen=="read" && activeBook==id)r.jump(segment,offset)
                })
            },
            onReturnToSpeech={
                val state=SpeechService.state
                if(state.bookId==id && state.segment.isNotBlank())r.jump(state.segment,state.offset)
            },
            onAppSettings={readerChrome?.showControls(false);navigate({read(id)},{settings()})},
            onReaderBack={readerChrome?.showControls(false);navigateBack()},
            onControlsChanged={if(screen=="read")configureReadingWindow(ReadingPreferences.from(store.config()))},
            onPreferencesChanged=::applyReadingPreferences)
        readerChrome=chrome;chrome.applyPreferences(p);updateReaderSpeech(SpeechService.state)
        r.onToggleControls={if(screen=="read")readerChrome?.let{it.showControls(!it.menuVisible)}}
        r.onAskSelection={capture->discussSelection(id,capture)}
        r.onListenSelection={capture->speechUi.fromSentence(id,capture)}
        root.addView(chrome,LinearLayout.LayoutParams(-1,0,1f))
        r.applyPreferences(p)
        if(jump!=null) {
            r.jump(jump.getString("segment"),jump.optInt("offset"))
        } else r.evaluateJavascript("report()",null)
    }
    private var speechVisibilityVersion=0
    private fun updateReaderSpeech(state:SpeechState) {
        val version=++speechVisibilityVersion
        if(screen!="read")return
        val chrome=readerChrome?:return
        val current=state.active && state.bookId==activeBook
        val marked=current && state.segment.isNotBlank() && state.status!="complete"
        reader?.setSpeechPosition(if(marked)state.segment else "",if(marked)state.offset else 0,if(marked)state.text.length else 0)
        chrome.updateSpeech(current && state.playing,false)
        if(!marked)return
        reader?.positionVisible(state.segment,state.offset) { visible ->
            if(version==speechVisibilityVersion && screen=="read" && readerChrome===chrome)
                chrome.updateSpeech(state.playing,!visible)
        }
    }
    private fun discussSelection(id:String,capture:JSONObject) {
        if(screen!="read" || activeBook!=id)return
        runCatching {
            val b=store.read(id)
            val scope=SelectionDiscussion.create(b,capture)
            val anchor=JSONObject(b.getJSONObject("position").toString())
            readerChrome?.showControls(false)
            val conv=engine.conversation(id,scope,true)
            navigate({read(id,anchor)},{chat(id,scope.getString("id"),conv)})
        }.onFailure{error(it as Exception)}
    }
    private fun explainCurrentPage(id:String,b:JSONObject,onScope:((JSONObject)->Unit)?=null,
        onUnavailable:()->Unit={},onPending:(()->Unit)?=null) {
        val sourceRoot=root
        reader?.capture { capture ->
            if(root!==sourceRoot || readerBook!=id || activeBook!=id)return@capture
            if(onScope==null && screen!="read")return@capture
            if(capture==null){
                if(onPending!=null)onPending() else {toast("页面尚未排版，请稍候");onUnavailable()}
                return@capture
            }
            if(capture.getJSONArray("current").length()==0){toast("此页主要为图片，没有可供第一版 AI 讲解的原文");onUnavailable();return@capture}
            val current=capture.getJSONArray("current").objects()
            val start=current.minOf { it.getString("id").removePrefix("s").toInt() }
            val end=current.maxOf { it.getString("id").removePrefix("s").toInt() }+1
            val from=capture.getJSONObject("from");val to=capture.getJSONObject("to")
            val candidates=store.read(id).getJSONObject("scopes").let { scopes -> scopes.keys().asSequence().map { scopes.getJSONObject(it) }.filter { it.optString("type")=="page" && Rules.pageOverlaps(it,capture) }.toList() }
            val fresh=capture.put("id",Rules.pageKey(from,to)).put("type","page").put("title","当前页 · ${b.getString("title")}").put("start",start).put("end",end)
            if(onScope!=null){onScope(fresh);return@capture}
            if(candidates.size>1) {
                sheet("选择本页讨论","这里有此前保留的原文范围").options(candidates.map{scope->SheetAction("继续原文讨论","${scope.getJSONObject("from").optString("segment")} 起的已保存范围","chat"){navigate({read(id)},{openScope(id,scope)})}}+SheetAction("以当前排版新建范围","使用现在这一页的原文","add"){navigate({read(id)},{openScope(id,fresh)})}).show()
            } else navigate({read(id)},{openScope(id,candidates.firstOrNull()?:fresh)})
        }
    }
    private fun changeFont(delta: Int){val size=(store.config().optInt("fontSize",20)+delta).coerceIn(14,34);store.update("config"){it.put("fontSize",size)};reader?.font(size)}
    private fun applyReadingPreferences(p:ReadingPreferences) {
        store.update("config"){p.writeTo(it)}
        if(screen=="read") {
            root.setBackgroundColor(p.colors.backgroundInt)
            readerChrome?.applyPreferences(p)
            reader?.applyPreferences(p)
            configureReadingWindow(p)
        }
    }
    private fun readingSettings(): AlertDialog = ReadingSettingsDialog(this,ReadingPreferences.from(store.config()),::applyReadingPreferences).show()
    private fun toggleReadingTheme() {
        val current=ReadingPreferences.from(store.config())
        val theme=if(current.theme=="night")store.config().optString("readerDayTheme","white").takeIf{it in setOf("paper","white","green")}?:"white" else "night"
        if(current.theme!="night")store.update("config"){it.put("readerDayTheme",current.theme)}
        applyReadingPreferences(current.copy(theme=theme))
    }
    private fun toc(id: String): AlertDialog {
        val b=store.read(id)
        val panel=ChapterSheet(this,b,b.optJSONObject("position"),if(screen=="read")ReadingPreferences.from(store.config()).colors else null,
            onRead={ch->if(screen=="read" && readerBook==id)reader?.jump("s${ch.getInt("start")}",0) else navigate({shelf()},{read(id,obj("segment" to "s${ch.getInt("start")}","offset" to 0))})},
            onSearch={searchFullText(id)},onRetry={retryOverview(id)},loadBook={store.read(id)},
            outlineView={latest->answerText(latest,BookOverview.text(latest),null,id,"book","")},
            onCurrent={if(screen!="read")navigate({shelf()},{read(id)})},
            onBookmark={added->
                val location=b.optJSONObject("position")?:obj("segment" to "s0","offset" to 0)
                store.update(id){latest->
                    val marks=latest.optJSONArray("bookmarks")?.objects().orEmpty().filterNot{
                        it.optString("segment")==location.optString("segment") && it.optInt("offset")==location.optInt("offset")
                    }
                    val saved=JSONArray();marks.forEach{saved.put(it)}
                    if(added)saved.put(JSONObject(location.toString()))
                    latest.put("bookmarks",saved)
                }
            },
            onProgress={readerChrome?.showProgress()},
            onTheme={toggleReadingTheme();toc(id)},
            onBrightness={readerChrome?.showAppearance("brightness")},onSettings={readerChrome?.showAppearance("font")})
        val dialog=panel.show()
        if(readerBook==id && reader?.ready==true){
            val starts=b.getJSONArray("chapters").objects().map{it.optInt("start")}.joinToString(",","[","]")
            reader?.evaluateJavascript("JSON.stringify({chapters:$starts.map(s=>boundaries.findIndex(b=>b.pieces.some(p=>p.id==='s'+s))),current:page})"){raw->
                runCatching{JSONObject(org.json.JSONTokener(raw).nextValue().toString())}.getOrNull()?.let{panel.setPages(it.getJSONArray("chapters"),it.optInt("current",-1))}
            }
        }
        return dialog
    }
    private fun searchFullText(id:String):AlertDialog {
        searchDialog?.dismiss()
        return FullTextSearchSheet(this,store.read(id),searchSessions.getOrPut(id){SearchSession()},ReadingPreferences.from(store.config()).colors) { hit ->
            if(screen=="read" && readerBook==id)reader?.jump(hit.segment,hit.offset)
        }.show().also{searchDialog=it}
    }
    private fun openScope(id: String, scope: JSONObject, fresh: Boolean=false){val conv=engine.conversation(id,scope,fresh);chat(id,scope.getString("id"),conv,true)}
    private fun bookScopeOf(b: JSONObject): JSONObject = obj("id" to "book","type" to "book","title" to "全书 · ${b.getString("title")}","start" to 0,"end" to b.getJSONArray("segments").length())
    private fun latestConversation(b: JSONObject, scope: String): JSONObject? = b.getJSONArray("conversations").objects().lastOrNull { it.getString("scope")==scope }
    private fun writeTime(at: Long): String = if(at<=0L)"尚未更新" else java.text.SimpleDateFormat("M月d日 HH:mm",java.util.Locale.CHINA).format(java.util.Date(at))

    /** Answers share the page's surface, including while streaming. */
    private fun assistantBlock(parent: LinearLayout, hint: String?=null): LinearLayout {
        val block=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;tag="chat-assistant-block"}
        if(hint!=null)block.addView(ui.text(hint,12f,UiKit.MUTED).apply{
            setPadding(0,0,0,dp(8));tag="assistant-hint"
        })
        parent.addView(block,LinearLayout.LayoutParams(-1,-2).apply{topMargin=ui.chatDp(28)})
        return block
    }
    /** Right-aligned user bubble; the assistant stays flat so long answers read like a page. */
    private fun userBubble(parent: LinearLayout, text: String) {
        val wrap=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.END}
        val bubble=LinearLayout(this).apply{
            orientation=LinearLayout.VERTICAL;tag="chat-user-bubble"
            background=ui.surface(UiKit.CHAT_BUBBLE,(26 * ui.chatScale).toInt())
            gravity=Gravity.CENTER_VERTICAL;minimumHeight=ui.chatDp(56)
            setPadding(ui.chatDp(19),ui.chatDp(14),ui.chatDp(19),ui.chatDp(14))
        }
        bubble.addView(ui.chatText(text).apply{
            tag="chat-user-text";includeFontPadding=false
            maxWidth=(resources.displayMetrics.widthPixels*.78).toInt()-ui.chatDp(38)
            setTextIsSelectable(true)
        })
        wrap.addView(bubble)
        parent.addView(wrap,LinearLayout.LayoutParams(-1,-2).apply{topMargin=ui.chatDp(28)})
    }
    /** Ordinary empty discussions share the centered greeting; selections retain their source guidance. */
    private fun welcome(parent: LinearLayout,id: String,scope: JSONObject,convId: String,configured: Boolean) {
        val type=scope.optString("type");val safe=scope.getString("id")
        if(type!="selection") {
            parent.addView(ChatWelcomeView(this,type){target,onUnavailable->switchWelcomeScope(id,safe,convId,target,onUnavailable)},LinearLayout.LayoutParams(-1,-2))
            return
        }
        val top=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER_HORIZONTAL;setPadding(dp(6),dp(26),dp(6),dp(2))}
        top.addView(ImageView(this).apply{
            setImageDrawable(ui.icon("spark",UiKit.GREEN));background=ui.circle(UiKit.TINT);setPadding(dp(15),dp(15),dp(15),dp(15))
            importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
        },LinearLayout.LayoutParams(dp(56),dp(56)))
        val heading=if(configured)"围绕这段原文提问" else "先连接你的模型"
        val desc=if(configured)"原文和附近上下文已带入。写下你的问题，点击发送后开始讨论。"
            else "配置自己的接口后，讲解与追问才会真正发生。书籍和讨论都留在本机，只在你发起请求时发送相关内容。"
        top.addView(ui.text(heading,21f,UiKit.INK,true).apply{gravity=Gravity.CENTER;setPadding(0,dp(18),0,dp(6))})
        top.addView(ui.text(desc,14f,UiKit.MUTED).apply{gravity=Gravity.CENTER;setLineSpacing(dp(3).toFloat(),1f)})
        if(!configured)top.addView(primary("前往接口设置","settings"){navigate({chat(id,safe,convId)},{aiSettings()})},LinearLayout.LayoutParams(-2,-2).apply{gravity=Gravity.CENTER_HORIZONTAL;topMargin=dp(16)})
        parent.addView(top,LinearLayout.LayoutParams(-1,-2))
    }
    private fun switchWelcomeScope(id:String,scopeId:String,convId:String,type:String,onUnavailable:()->Unit) {
        val b=store.read(id)
        val returnTo={chat(id,scopeId,convId)}
        when(type) {
            "book"->navigate(returnTo){openScope(id,bookScopeOf(b),true)}
            "chapter"->{
                val position=b.optJSONObject("position")?.optString("segment").orEmpty().removePrefix("s").toIntOrNull()?:0
                val chapter=b.getJSONArray("chapters").objects().lastOrNull{position>=it.optInt("start") && position<it.optInt("end")}
                if(chapter==null){toast("当前阅读位置没有章节");chat(id,scopeId,convId);return}
                val scope=JSONObject(chapter.toString()).put("id","chapter:${chapter.getString("id")}").put("type","chapter")
                navigate(returnTo){openScope(id,scope,true)}
            }
            "page"->{
                val openPage={navigate(returnTo){
                    read(id)
                    discussPageWhenReady(id,onScope={scope->openScope(id,scope,true)})
                }}
                if(readerBook==id && reader?.ready==true) {
                    explainCurrentPage(id,b,onScope={scope->
                        if(screen=="chat" && activeBook==id && activeConversation==convId)
                            navigate(returnTo){openScope(id,scope,true)}
                    },onUnavailable=onUnavailable,onPending=openPage)
                } else openPage()
            }
        }
    }
    private fun chat(id: String, scopeId: String, convId: String, auto: Boolean=false) {
        draftSaver?.invoke()
        val b=store.read(id);if(!b.has("id")){shelf();return}
        // A saved return route may point to a conversation deleted from a later screen.
        if(b.getJSONArray("conversations").objects().none{it.optString("id")==convId}){bookDiscussion(id);return}
        activeBook=id;activeScope=scopeId;activeConversation=convId
        val scope=b.getJSONObject("scopes").getJSONObject(scopeId);val conv=AiEngine.findConversation(b,convId)
        val isBook=scope.optString("type")=="book"
        val configured=Provider.configured(store.config())
        val messages=conv.getJSONArray("messages").objects()
        val busy=AiTasks.active.containsKey("$id:$convId") || generatingKeys.contains("$id:$convId")
        val fresh=messages.isEmpty()
        val centeredWelcome=fresh && !busy && scope.optString("type")!="selection"
        store.update(id){it.put("lastConversation",convId)}
        show("chat","讨论",store.config().optString("model").ifBlank{"尚未配置模型"})
        root.removeAllViews()
        root.setBackgroundColor(UiKit.CHAT_EDGE)
        if(android.os.Build.VERSION.SDK_INT>=30)window.setDecorFitsSystemWindows(false)
        window.decorView.systemUiVisibility=View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        window.statusBarColor=Color.TRANSPARENT
        window.navigationBarColor=Color.TRANSPARENT
        if(android.os.Build.VERSION.SDK_INT>=29)window.isNavigationBarContrastEnforced=false
        val top = ui.chatToolbar(
            onHistory={conversationHistory(id,"*")},
            onNew={navigate({chat(id,scopeId,convId)},{openScope(id,scope,true)})},
            onMore={anchor->chatMore(id,scopeId,convId,anchor)})
        chatScrollKey="$id:$convId"
        val scroller=ScrollView(this).apply{isVerticalScrollBarEnabled=false;isFillViewport=centeredWelcome}
        val body=LinearLayout(this).apply{
            orientation=LinearLayout.VERTICAL
            gravity=if(centeredWelcome)Gravity.CENTER_VERTICAL else Gravity.TOP
            setPadding(ui.chatDp(19),0,ui.chatDp(19),ui.chatDp(24))
        }
        scroller.addView(body)
        chatScroller=scroller
        // Follow the stream only while the reader is at the bottom; scrolling up must not be fought.
        scroller.setOnScrollChangeListener { v,_,scrollY,_,_ ->
            val child=(v as? ViewGroup)?.getChildAt(0)
            chatFollow = child==null || scrollY+v.height>=child.bottom+v.paddingBottom-2
            discussionChrome?.showJumpToBottom(!chatFollow)
        }
        val header=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
        body.addView(header);chatHeader=header
        renderChatHeader(header,b,id,scopeId,convId)
        // Every message is a child of this container, so a streaming answer is appended in place.
        val thread=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
        body.addView(thread);chatThread=thread
        messages.filter{it.optString("state")!="generating"}.forEach { m -> renderMessage(thread,b,m,id,scopeId,convId) }
        if(busy)attachLive(id,scopeId,convId)
        // A range that generates its first explanation on open must not flash suggestion capsules first.
        val autoFirst=false
        if(fresh && !busy && !autoFirst) {
            val holder=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
            body.addView(holder);chatWelcome=holder
            welcome(holder,id,scope,convId,configured)
        } else chatWelcome=null
        val composerInset = ui.chatDp(40)
        val dock=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(composerInset,dp(8),composerInset,dp(20))}
        val composerHeight = maxOf(dp(48),ui.chatDp(56))
        val composerPadding = ((composerHeight-dp(48))/2).coerceAtLeast(0)
        val box=LinearLayout(this).apply{
            orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL
            background=ui.surface(UiKit.WHITE,(28 * ui.chatScale).toInt());minimumHeight=composerHeight
            setPadding(ui.chatDp(4),composerPadding,ui.chatDp(4),composerPadding)
        }
        val input=ui.input(EditText(this)).apply {
            hint=if(scope.optString("type")=="selection")"问原文" else "问伴读";setText(conv.optString("draft"));maxLines=5;minLines=1
            inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE;isEnabled=!busy
            background=null;minimumHeight=0;minHeight=0
            setPadding(ui.chatDp(8),ui.chatDp(8),ui.chatDp(6),ui.chatDp(8));textSize=18f * ui.chatScale
            setHintTextColor(UiKit.CHAT_ACTION)
        }
        draftSaver={store.update(id){latest->
            latest.optJSONArray("conversations")?.objects()?.firstOrNull{it.optString("id")==convId}
                ?.put("draft",input.text.toString())
        }}
        val save=Runnable {draftSaver?.invoke()}
        input.addTextChangedListener(object:TextWatcher {override fun beforeTextChanged(s: CharSequence?,start: Int,count: Int,after: Int){};override fun onTextChanged(s: CharSequence?,start: Int,before: Int,count: Int){handler.removeCallbacks(save);handler.postDelayed(save,400)};override fun afterTextChanged(s: Editable?){} })
        chatInput=input
        val attachments=ui.iconButton("add","讨论选项"){}.apply {
            ui.styleIconButton(this,"add",UiKit.CHAT_INK,28,ui.chatScale)
            setOnClickListener {chatActions(this)}
        }
        box.addView(attachments,LinearLayout.LayoutParams(dp(48),dp(48)))
        box.addView(input,LinearLayout.LayoutParams(0,-2,1f))
        box.addView(ui.iconButton("mic","语音输入"){startVoiceInput(id,convId)}.apply{ui.styleIconButton(this,"mic",UiKit.CHAT_INK,26,ui.chatScale)},LinearLayout.LayoutParams(dp(48),dp(48)))
        val send=ui.iconCircle(if(busy)"stop" else "up",if(busy)"停止生成" else "发送",fill=UiKit.CHAT_SEND) {
            if(generatingKeys.contains("$id:$convId") || AiTasks.active.containsKey("$id:$convId")){AiTasks.stop("$id:$convId");toast("已请求停止")} else {
                val text=input.text.toString().trim()
                if(text.isNotBlank()) {
                    if(Provider.configured(store.config())) {
                        input.setText("");draftSaver?.invoke();generate(id,scopeId,convId,text,false)
                    } else toast("请先在设置中配置接口")
                }
            }
        }
        send.background=android.graphics.drawable.InsetDrawable(ui.controlBackground(UiKit.CHAT_SEND,circle=true,frosted=false),(dp(48)-ui.chatDp(37))/2)
        send.setImageDrawable(ui.icon(if(busy)"stop" else "up",Color.WHITE).apply{setBounds(0,0,ui.chatDp(26),ui.chatDp(26))})
        chatSend=send
        box.addView(send,LinearLayout.LayoutParams(dp(48),dp(48)))
        dock.addView(box)
        val chrome = DiscussionChrome(this, scroller, top, dock,
            onRead={draftSaver?.invoke();read(id)},
            onListen={
                val state = SpeechService.state
                if (state.playing && state.source.startsWith("answer:$id:$convId:")) {
                    SpeechService.command(this, SpeechService.PAUSE)
                } else {
                    val latest = AiEngine.findConversation(store.read(id),convId).getJSONArray("messages").objects()
                        .lastOrNull{it.optString("role")=="assistant" && it.optBoolean("complete")}
                    if (latest == null) toast("还没有可朗读的完整回答")
                    else speechUi.answer("answer:$id:$convId:${latest.optString("id")}","伴读解读",latest.optString("text"))
                }
            })
        discussionChrome = chrome
        chrome.onJumpToBottom = {
            chatFollow = true
            scroller.scrollTo(0, body.bottom + scroller.paddingBottom)
            chrome.showJumpToBottom(false)
        }
        body.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            chrome.showJumpToBottom(scroller.canScrollVertically(1))
        }
        chrome.updateSpeech(SpeechService.state.playing && SpeechService.state.source.startsWith("answer:$id:$convId:"))
        root.addView(chrome,LinearLayout.LayoutParams(-1,0,1f))
        root.requestApplyInsets()
        root.isFocusableInTouchMode=true
        root.defaultFocusHighlightEnabled=false
        root.descendantFocusability=ViewGroup.FOCUS_BEFORE_DESCENDANTS
        root.requestFocus()
        // Only a freshly opened range generates its first explanation by itself; a whole-book conversation waits for the reader, and lecture writing stays on the lecture page.
        if(autoFirst)handler.post {if(screen=="chat" && activeConversation==convId)generate(id,scopeId,convId,"",false)}
        scroller.post {
            val saved=chatPositions[chatScrollKey]
            if(saved==null && scope.optString("type")=="selection" && fresh)scroller.scrollTo(0,0)
            else if(saved==null)scroller.scrollTo(0,body.bottom+scroller.paddingBottom)
            else scroller.scrollTo(0,saved)
            chatFollow = !scroller.canScrollVertically(1)
            chrome.showJumpToBottom(!chatFollow)
        }
    }
    private fun startVoiceInput(id:String,convId:String) {
        if(chatInput?.isEnabled!=true){toast("请等待回答完成后再输入");return}
        val intent=Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL,android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE,"zh-CN")
            .putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT,"说出你的问题")
        voiceConversation="$id:$convId"
        try {startActivityForResult(intent,13)}
        catch(_:android.content.ActivityNotFoundException){voiceConversation=null;toast("请安装或启用系统语音输入服务")}
    }
    private fun overviewState(b:JSONObject)=BookOverview.text(b)+"|"+status(b)+"|"+AiTasks.active.containsKey("${b.optString("id")}:analysis")+"|"+Provider.configured(store.config())
    private fun refreshOverview() {
        val b=store.read(activeBook)
        if(!b.has("id")){shelf();return}
        val stamp=overviewState(b)
        if(overviewStamp!=stamp){updateOverview?.invoke(b);overviewStamp=stamp}
    }
    private fun retryOverview(id:String) {
        if(!Provider.configured(store.config())){navigate({lecture(id)},{aiSettings()});return}
        store.update(id){if(BookOverview.needsGeneration(it))it.put("analysisPaused",false).put("status","等待生成本书总览")}
        AnalysisJob.schedule(this);toast("已安排生成本书总览")
        if(screen=="knowledge")refreshOverview()
    }
    fun lecture(id:String) {
        val b=store.read(id);if(!b.has("id")){shelf();return}
        activeBook=id;activeScope="book";overviewStamp=overviewState(b)
        show("knowledge",b.getString("title"),"本书空间")
        toolbarActions.addView(ui.iconButton("more","书籍空间选项"){sheet("本书空间").options(listOf(
            SheetAction("AI 配置","","settings"){navigate({lecture(id)},{aiSettings()})}
        )).show()})
        updateOverview=knowledgeViews.space(root,b,BookCoverView(this,b,File(store.folder(id),"content/${b.optString("cover")}")){navigate({lecture(id)},{read(id)})},
            {navigate({lecture(id)},{read(id)})},{retryOverview(id)},{speechUi.answer("overview:$id",b.getString("title")+" · 总览",BookOverview.text(store.read(id)))},
            {text,refs->answerText(b,text,refs,id,"book","")})
        bookNavigation(id,"总览")
    }
    private fun bookNavigation(id:String,selected:String)=knowledgeViews.navigation(root,selected,{lecture(id)},{bookDiscussion(id)},{notes(id)})
    private fun bookDiscussion(id:String) {
        val b=store.read(id);if(!b.has("id")){shelf();return}
        val all=b.getJSONArray("conversations").objects()
        val latest=all.firstOrNull{it.getString("id")==b.optString("lastConversation")}?:all.lastOrNull()
        if(latest==null)openScope(id,bookScopeOf(b)) else chat(id,latest.getString("scope"),latest.getString("id"))
    }
    private fun saveMessageNote(id:String,scope:String,conv:String,message:JSONObject) {
        val noteId=UUID.randomUUID().toString()
        store.update(id){b->b.getJSONArray("notes").put(NoteContent.record(message,scope,conv,noteId,System.currentTimeMillis()))}
        generateNoteTitle(id,noteId)
        toast("已存为笔记")
    }
    private fun closeHistory() {
        val drawer = historyDrawer ?: return
        (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
            .hideSoftInputFromWindow(drawer.windowToken,0)
        (drawer.parent as? ViewGroup)?.removeView(drawer)
        historyDrawer = null
        root.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        root.descendantFocusability = historyBackgroundFocusability
        root.isFocusableInTouchMode = historyBackgroundTouchFocusable
        root.isFocusable = historyBackgroundFocusable
        if(screen=="chat")root.requestFocus()
    }
    private fun conversationHistory(id: String, scopeId: String) {
        if(historyDrawer!=null)return
        draftSaver?.invoke()
        val b=store.read(id);if(!b.has("id")){shelf();return}
        val fromChat=screen=="chat" && activeBook==id
        val sourceScope=activeScope
        val sourceConversation=activeConversation
        val returnTo:()->Unit = if(fromChat) ({chat(id,sourceScope,sourceConversation)}) else ({conversationHistory(id,scopeId)})
        val scope=if(fromChat)b.getJSONObject("scopes").optJSONObject(sourceScope)
            else if(scopeId=="*")bookScopeOf(b) else b.getJSONObject("scopes").optJSONObject(scopeId)
        val list=b.getJSONArray("conversations").objects()
            .filter{scopeId=="*" || it.optString("scope")==scopeId}.sortedByDescending{it.optLong("created")}
        if(!fromChat) {
            activeBook=id
            show("history","伴读")
            root.removeAllViews()
            root.setBackgroundColor(UiKit.CHAT_BACKGROUND)
            if(android.os.Build.VERSION.SDK_INT>=30)window.setDecorFitsSystemWindows(false)
            window.decorView.systemUiVisibility=View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            window.statusBarColor=Color.TRANSPARENT
            window.navigationBarColor=Color.TRANSPARENT
            speechFloat.render(SpeechService.state,false)
        }
        (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
            .hideSoftInputFromWindow(root.windowToken,0)
        root.requestFocus()
        val drawer=ConversationHistoryDrawer(this,list,
            onClose={closeHistory();if(!fromChat)navigateBack()},
            onNew={
                if(scope==null)toast("该范围已不存在") else {
                    closeHistory()
                    navigate(returnTo,{openScope(id,scope,true)})
                }
            },
            onOpen={conversation->
                val targetScope=conversation.optString("scope")
                if(!store.read(id).getJSONObject("scopes").has(targetScope))toast("该范围已不存在") else {
                    closeHistory()
                    navigate(returnTo,{chat(id,targetScope,conversation.getString("id"))})
                }
            })
        historyDrawer=drawer
        root.importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        historyBackgroundFocusability=root.descendantFocusability
        historyBackgroundFocusable=root.isFocusable
        historyBackgroundTouchFocusable=root.isFocusableInTouchMode
        root.clearFocus()
        root.descendantFocusability=ViewGroup.FOCUS_BLOCK_DESCENDANTS
        root.isFocusable=false
        findViewById<FrameLayout>(android.R.id.content).addView(drawer,FrameLayout.LayoutParams(-1,-1))
        drawer.requestApplyInsets()
        drawer.requestFocus()
    }
    private fun generate(id: String,scope: String,conv: String,query: String,regenerate: Boolean,retryMessageId:String?=null) {
        val key="$id:$conv"
        if(AiTasks.active.containsKey(key) || generatingKeys.contains(key)){toast("该会话正在生成");return}
        if(!Provider.configured(store.config())){toast("请先在书架配置接口");return}
        draftSaver?.invoke()
        // Started from the lecture page there is no open chat, but progress and result must still be visible there.
        val onChat=screen=="chat" && activeBook==id && activeConversation==conv
        if(!onChat){activeConversation=conv;activeScope=scope}
        val alive={ !isFinishing && !isDestroyed && (screen=="chat" || screen=="lecture") && activeBook==id && activeConversation==conv }
        generatingKeys.add(key);streamTexts[key]=""
        if(onChat) {
            // Echo the question and open the bubble at once. The page itself is never rebuilt,
            // so the input keeps its focus and the reader keeps their scroll position.
            chatWelcome?.let {
                (it.parent as? LinearLayout)?.apply{gravity=Gravity.TOP;removeView(it)}
                chatScroller?.isFillViewport=false
            };chatWelcome=null
            if(query.isNotBlank() && retryMessageId==null)chatThread?.let { userBubble(it,query) }
            attachLive(id,scope,conv)
            setGenerating(true)
        }
        AiTasks.chat.execute {
            try {engine.reply(id,scope,conv,query,regenerate,retryMessageId=retryMessageId) { text ->
                streamTexts[key]=text
                val binding=liveBinding
                if(binding?.key==key)binding.answer.update(text)
            }}
            catch(e: Exception){runOnUiThread {if(alive())toast(e.message?:"请求失败")}}
            finally {runOnUiThread {
                generatingKeys.remove(key)
                if(alive()) { if(screen=="chat")finishLive(id,scope,conv) else rerender(id,scope,conv) }
                streamTexts.remove(key)
            }}
        }
        if(!onChat)handler.postDelayed({if(screen=="lecture" && activeConversation==conv)lecture(id)},150)
    }
    private fun rerender(id: String,scope: String,conv: String) { if(screen=="lecture")lecture(id) else if(screen=="history")conversationHistory(id,scope) else chat(id,scope,conv) }

    /** What the conversation carries: the whole-book lecture chip, or the saved range explanation. */
    private fun renderChatHeader(parent: LinearLayout,b: JSONObject,id: String,scopeId: String,convId: String) {
        parent.removeAllViews()
        val scope=b.getJSONObject("scopes").getJSONObject(scopeId)
        if(scope.optString("type")=="selection")SelectionDiscussionViews(ui).add(parent,scope){segment,offset,quote->openQuote(id,segment,offset,quote,scopeId,convId)}
    }
    private fun discussionScope(id:String,scope:String,conv:String) {
        val b=store.read(id)
        val actions=mutableListOf(SheetAction("全书","从全书视角讨论","book"){navigate({chat(id,scope,conv)},{openScope(id,bookScopeOf(b))})})
        val pos=b.optJSONObject("position")?.optString("segment").orEmpty().removePrefix("s").toIntOrNull()?:0
        b.getJSONArray("chapters").objects().filter{pos>=it.optInt("start") && pos<it.optInt("end")}.lastOrNull()?.let{chapter->
            actions.add(SheetAction("当前章节",chapter.getString("title"),"book"){val next=JSONObject(chapter.toString()).put("id","chapter:${chapter.getString("id")}").put("type","chapter");navigate({chat(id,scope,conv)},{openScope(id,next)})})
        }
        actions.add(SheetAction("当前页","按当前真实排版提问","book"){navigate({chat(id,scope,conv)},{read(id)});discussPageWhenReady(id)})
        sheet("讨论范围","切换到对应范围的讨论，原讨论与草稿保留").options(actions).show()
    }
    private fun discussPageWhenReady(id:String,attempt:Int=0,onScope:((JSONObject)->Unit)?=null,sourceRoot:View=root) {
        if(screen!="read" || readerBook!=id || root!==sourceRoot)return
        val retry:()->Unit={
            if(attempt<200)handler.postDelayed({discussPageWhenReady(id,attempt+1,onScope,sourceRoot)},50)
            else toast("本页尚未排版完成，请稍后点「问伴读」")
        }
        if(reader?.ready==true){explainCurrentPage(id,store.read(id),onScope,onPending=retry);return}
        retry()
    }

    private fun renderMessage(parent: LinearLayout,b: JSONObject,m: JSONObject,id: String,scopeId: String,convId: String) {
        if(m.getString("role")=="user"){userBubble(parent,m.optString("text"));return}
        val block=assistantBlock(parent)
        block.addView(answerText(b,m.optString("text"),m.optJSONArray("citations"),id,scopeId,convId))
        messageActions(block,m,id,scopeId,convId)
    }
    private fun messageActions(block:LinearLayout,m:JSONObject,id:String,scopeId:String,convId:String) {
        if(m.has("error")) {
            val failed=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL;setPadding(0,dp(2),0,0)}
            failed.addView(ui.text("未完成 · ${m.optString("error")}",12.5f,UiKit.RED),LinearLayout.LayoutParams(0,-2,1f))
            failed.addView(ui.small("重试","reload"){generate(id,scopeId,convId,if(m.has("requestContext"))"" else "请重新回答上一个尚未完成的问题。",false,retryMessageId=if(m.has("requestContext"))m.getString("id") else null)})
            block.addView(failed)
        }
        if(m.has("noteId")) {
            block.addView(ui.text("已整理笔记：${m.optString("noteText")}",13.5f,UiKit.MUTED).apply{setPadding(0,dp(4),0,0)})
            block.addView(ui.small("查看 / 编辑笔记","note"){navigate({chat(id,scopeId,convId)},{notes(id)})})
        }
        if(m.has("actionWarning"))block.addView(ui.text(m.getString("actionWarning"),12.5f,UiKit.MUTED))
        val acts=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL;setPadding(0,ui.chatDp(18),0,0)}
        acts.addView(ui.iconButton("copy","复制"){copyText(m.optString("text"))}.apply{ui.styleIconButton(this,"copy",UiKit.CHAT_ACTION,24,ui.chatScale)})
        if(m.optBoolean("complete"))acts.addView(ui.iconButton("audio","朗读"){speechUi.answer("answer:$id:$convId:${m.optString("id")}","伴读解读",m.optString("text"))}.apply{ui.styleIconButton(this,"audio",UiKit.CHAT_ACTION,24,ui.chatScale)})
        if(m.optBoolean("complete"))acts.addView(ui.iconButton("note","存为笔记"){saveMessageNote(id,scopeId,convId,m)}.apply{ui.styleIconButton(this,"note",UiKit.CHAT_ACTION,24,ui.chatScale)})
        block.addView(acts)
    }

    /** The book's segments, indexed once and reused by every answer rendered from it. */
    private fun bookIndex(b: JSONObject): BookIndex {
        val id=b.optString("id")
        if(indexBook!=id || indexCache==null){indexCache=BookIndex(b);indexBook=id}
        return indexCache!!
    }
    /** Opens the bubble the answer streams into, without touching anything else on the page. */
    private fun attachLive(id: String,scopeId: String,convId: String) {
        val thread=chatThread?:return
        val b=store.read(id);if(!b.has("id"))return
        val block=assistantBlock(thread,"正在生成")
        val view=answerText(b,"",null,id,scopeId,convId)
        block.addView(view)
        liveBlock=block
        liveBinding?.answer?.stop()
        val live=LiveAnswer(view,bookIndex(b),resources.displayMetrics.density * ui.chatScale,{ link->openQuote(id,link.id,link.offset,link.quote,scopeId,convId) },{ followBottom() },AnswerText.Typography.CHAT)
        liveBinding=AnswerBinding("$id:$convId",live)
        live.start()
        val text=streamTexts["$id:$convId"]?.takeIf{it.isNotBlank()}?:AiEngine.findConversation(b,convId).getJSONArray("messages").objects().lastOrNull{it.optString("state")=="generating"}?.optString("text").orEmpty()
        live.update(text.ifBlank{"正在整理讲解…"})
    }
    /** The streaming bubble becomes the finished message in place, citations and actions included. */
    private fun finishLive(id: String,scopeId: String,convId: String) {
        val live=liveBinding?.takeIf{it.key=="$id:$convId"}?.answer
        val b=store.read(id)
        if(b.has("id")) {
            val last=AiEngine.findConversation(b,convId).getJSONArray("messages").objects().lastOrNull { it.optString("role")=="assistant" }
            val block=liveBlock
            if(live!=null && block!=null && last!=null) {
                live.finish(last.optString("text"),last.optJSONArray("citations"))
                block.findViewWithTag<TextView>("assistant-hint")?.visibility=View.GONE
                messageActions(block,last,id,scopeId,convId)
            }
        }
        live?.stop();if(liveBinding?.answer===live)liveBinding=null
        liveBlock=null
        setGenerating(false)
        followBottom()
    }
    /** Web-chat scrolling: keep up with the stream only while the reader is at the bottom. */
    private fun followBottom() {
        val s=chatScroller?:return
        val follow=chatFollow
        s.post { if(follow && chatFollow)s.scrollTo(0,(s.getChildAt(0)?.bottom?:0)+s.paddingBottom) }
    }
    private fun setGenerating(active: Boolean) {
        chatInput?.isEnabled=!active
        val btn=chatSend?:return
        btn.contentDescription=if(active)"停止生成" else "发送"
        btn.setImageDrawable(ui.icon(if(active)"stop" else "up",Color.WHITE).apply{setBounds(0,0,ui.chatDp(26),ui.chatDp(26))})
    }
    /** Model output is markdown with source markers, so it is rendered as styled, linked text. */
    private fun answerText(book:JSONObject,text:String,refs:JSONArray?,id:String,scope:String,conv:String):TextView {
        val renderDensity=resources.displayMetrics.density * if(screen=="chat")ui.chatScale else 1f
        val typography=if(screen=="chat")AnswerText.Typography.CHAT else AnswerText.Typography.DEFAULT
        val rendered=AnswerText.render(bookIndex(book),text,refs,false,renderDensity,typography){ link -> openQuote(id,link.id,link.offset,link.quote,scope,conv) }
        return (if(screen=="chat")ui.chatText("") else ui.text("",17f,UiKit.INK)).apply{
            overlay.add(CitationUnderline(this));setTextIsSelectable(true)
            if(screen!="chat")setLineSpacing(dp(4).toFloat(),1f)
            setText(rendered.text,TextView.BufferType.SPANNABLE);movementMethod=CitationMovementMethod()
        }
    }
    /**
     * A citation opens the quoted paragraph in place, keeping the discussion behind it.
     * Moving to the book page stays a deliberate second step from inside the dialog.
     */
    private fun openQuote(id: String,segment: String,offset: Int,quote: String,scope: String,conv: String,returnTo:(()->Unit)?=null) {
        val b=store.read(id);if(!b.has("id"))return
        val segments=b.getJSONArray("segments").objects()
        var index=segments.indexOfFirst{it.optString("id")==segment}
        if(index<0){toast("原文已变化，找不到这段引用");return}
        fun locate(text: String)=when {
            quote.isEmpty()->-1
            offset>=0 && offset<=text.length-quote.length && text.regionMatches(offset,quote,0,quote.length)->offset
            quote.length<2->-1
            else->text.indexOf(quote)
        }
        var text=segments[index].getString("text");var at=locate(text)
        // A marker may name one paragraph while the quoted sentence lives in the next one; follow the text, not the id.
        if(at<0 && quote.length>=2) {
            val found=segments.indexOfFirst{it.getString("text").contains(quote)}
            if(found>=0){index=found;text=segments[found].getString("text");at=text.indexOf(quote)}
        }
        val chapter=b.getJSONArray("chapters").objects().firstOrNull{index>=it.optInt("start") && index<it.optInt("end")}?.optString("title").orEmpty()
        val quoteSheet=sheet("原文引用",b.optString("title"))
        val panel=quoteSheet.content
        panel.addView(ui.text(listOf(if(chapter.isBlank())"原文" else chapter,"第 ${index+1} 段").joinToString(" · "),12.5f,UiKit.GREEN,true).apply{setPadding(0,0,0,0)})
        val quoted=android.text.SpannableString(text)
        if(at>=0) {
            quoted.setSpan(android.text.style.BackgroundColorSpan(0xFFD7E7DE.toInt()),at,at+quote.length,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            quoted.setSpan(android.text.style.ForegroundColorSpan(UiKit.GREEN),at,at+quote.length,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            quoted.setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD),at,at+quote.length,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val passage=ui.text("",16.5f,UiKit.INK).apply {
            setText(quoted,TextView.BufferType.SPANNABLE);setTextIsSelectable(true);setLineSpacing(dp(6).toFloat(),1f)
            setPadding(dp(15),dp(13),dp(15),dp(13));background=ui.outline(14)
        }
        val target=segments[index].getString("id")
        panel.addView(passage,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(10)})
        panel.addView(ui.text(if(at>=0)"高亮处是 AI 引用的原文。" else "这段引用已定位到此段原文。",12f,UiKit.MUTED).apply{setPadding(0,dp(10),0,0)})
        quoteSheet.action("关闭").action("去原文阅读",true){
            val sourceScroll=(0 until root.childCount).map{root.getChildAt(it)}.filterIsInstance<ScrollView>().firstOrNull()
            val sourceY=sourceScroll?.scrollY
            navigate({
                (returnTo?:{if(conv.isBlank())lecture(id) else chat(id,scope,conv)}).invoke()
                val restored=(0 until root.childCount).map{root.getChildAt(it)}.filterIsInstance<ScrollView>().firstOrNull()
                if(sourceY!=null && restored!=null) {
                    // The rebuilt page must finish measuring its long answer before scrollTo;
                    // restoring earlier clamps the saved position to zero.
                    restored.viewTreeObserver.addOnGlobalLayoutListener(object:android.view.ViewTreeObserver.OnGlobalLayoutListener {
                        override fun onGlobalLayout() {
                            restored.viewTreeObserver.removeOnGlobalLayoutListener(this)
                            restored.scrollTo(0,sourceY)
                        }
                    })
                }
            },{read(id,obj("segment" to target,"offset" to at.coerceAtLeast(0)))})
        }.show()
    }
    private fun chatActions(anchor:View) {
        if(chatAttachmentDialog?.isShowing==true)return
        draftSaver?.invoke()
        (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
            .hideSoftInputFromWindow(anchor.windowToken,0)
        chatAttachmentDialog=AppSheet(this,"添加附件",presentation=SheetPresentation.CHAT_ATTACHMENTS,anchor=anchor).options(listOf(
            SheetAction("拍照",icon="camera"){toast("当前版本暂未接入拍照附件")},
            SheetAction("照片",icon="photo"){toast("当前版本暂未接入照片附件")},
            SheetAction("文件",icon="paperclip"){toast("当前版本暂未接入文件附件")}
        )).show()
    }
    private fun chatMore(id:String,scopeId:String,convId:String,anchor:View) {
        if(chatMoreDialog?.isShowing==true)return
        draftSaver?.invoke()
        (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
            .hideSoftInputFromWindow(anchor.windowToken,0)
        val book=store.read(id)
        val scope=book.getJSONObject("scopes").getJSONObject(scopeId)
        val range=when(scope.optString("type")) {
            "book"->book.optString("title")
            "page"->scope.optInt("page",-1).takeIf{it>=0}?.let{"第 ${it+1} 页"}?:"页码未记录"
            "selection"->scope.optString("chapter").ifBlank{scope.optString("title")}
            else->scope.optString("title")
        }
        chatMoreDialog=AppSheet(this,range,presentation=SheetPresentation.CHAT_MORE,anchor=anchor).options(listOf(
            SheetAction("切换范围",icon="book"){discussionScope(id,scopeId,convId)},
            SheetAction("本书笔记",icon="note"){navigate({chat(id,scopeId,convId)},{notes(id)})},
            SheetAction("设置",icon="settings"){navigate({chat(id,scopeId,convId)},{settings()})},
            SheetAction("删除",icon="chat-delete",danger=true){
                confirm("删除当前对话？","将永久删除此对话的全部消息和草稿。") {
                    store.update(id){latest->
                        AiTasks.stop("$id:$convId")
                        val conversations=latest.optJSONArray("conversations")?:return@update
                        for(index in conversations.length()-1 downTo 0) {
                            if(conversations.optJSONObject(index)?.optString("id")==convId)conversations.remove(index)
                        }
                        if(latest.optString("lastConversation")==convId)latest.remove("lastConversation")
                    }
                    openScope(id,scope,true)
                    chatPositions.remove("$id:$convId")
                    toast("已删除对话")
                }
            }
        )).show()
    }
    private fun notes(id: String) {
        val b=store.read(id)
        if(!b.has("id")){shelf();return}
        show("notes","笔记")
        activeBook=id
        notesPage=NotesPage(this,b.getJSONArray("notes").objects(),notesStates.getOrPut(id){NotesPage.State()},bookTitle=b.optString("title"),onBack={onBackPressed()},
            onBooks={sheet("阅读笔记").options(store.books().map { book ->
                SheetAction(book.optString("title"),icon="book") {navigate({notes(id)},{notes(book.getString("id"))})}
            }).show()},
            onMore={sheet("笔记选项").options(listOf(
                SheetAction("返回阅读",icon="book"){navigate({notes(id)},{read(id)})},
                SheetAction("本书总览",icon="book"){navigate({notes(id)},{lecture(id)})},
                SheetAction("设置",icon="settings"){navigate({notes(id)},{settings()})}
            )).show()},
            onCreate={newBookNote(id)},
            onOpen={n->
                (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
                    .hideSoftInputFromWindow(root.windowToken,0)
                navigate({notes(id)},{noteDetail(id,n.getString("id"))})
            }
        )
        root.addView(notesPage,LinearLayout.LayoutParams(-1,0,1f))
        noteTitlesPending=b.getJSONArray("notes").objects().any{it.optString("titleStatus")=="generating" && NoteTitles.isGenerating(id,it.optString("id"))}
    }
    private fun noteDetail(id:String,noteId:String) {
        val b=store.read(id)
        val n=b.optJSONArray("notes")?.objects()?.firstOrNull{it.optString("id")==noteId}?:run{notes(id);return}
        show("note","笔记详情",b.optString("title"))
        activeBook=id;activeNote=noteId
        noteTitlesPending=n.optString("titleStatus")=="generating" && NoteTitles.isGenerating(id,noteId)
        val source=NoteContent.of(b,n)
        val linked=source?.let{s->AnswerText.render(bookIndex(b),s.raw,s.citations,false,resources.displayMetrics.density){link->
            openQuote(id,link.id,link.offset,link.quote,s.scope,s.conversation){noteDetail(id,noteId)}
        }}
        val initial=android.text.SpannableStringBuilder(linked?.text?:n.optString("text"))
        n.optJSONArray("formatting")?.let { styles ->
            initial.getSpans(0,initial.length,android.text.style.CharacterStyle::class.java).forEach {
                if(it !is android.text.style.ClickableSpan)initial.removeSpan(it)
            }
            initial.getSpans(0,initial.length,android.text.style.LeadingMarginSpan::class.java).forEach{initial.removeSpan(it)}
            NoteFormatting.restore(initial,styles,resources.displayMetrics.density)
        }
        val editor=NoteEditorPage(this,n,initial,
            onSave={heading,text,formatting,manualTitle->
                runCatching {
                    var found=false
                    store.update(id){book->book.optJSONArray("notes")?.objects()?.firstOrNull{it.optString("id")==noteId}?.apply {
                        found=true
                        if(optString("text")!=text) {
                            remove("titleStatus");remove("titleRequest");remove("titleError")
                        }
                        put("text",text).put("formatting",formatting).put("updated",System.currentTimeMillis())
                        put("title",heading).put("titleManual",manualTitle)
                        if(manualTitle){remove("titleStatus");remove("titleRequest");remove("titleError")}
                    }}
                    check(found){"笔记已被删除"}
                }.onFailure{toast("保存失败：${it.message}，请重试")}.isSuccess
            },
            onBack={if(noteEditor?.flush()!=false)onBackPressed()},
            onMore={noteOptions(id,noteId)},
            onShare={
                if(noteEditor?.flush()!=false) {
                    val latest=store.read(id).getJSONArray("notes").objects().first{it.optString("id")==noteId}
                    val intent=Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT,NoteTitles.title(latest)+"\n\n"+latest.optString("text"))
                    startActivity(Intent.createChooser(intent,"分享笔记"))
                }
            },
            onVoice={
                voiceNote="$id:$noteId"
                val intent=Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL,android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE,"zh-CN")
                    .putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT,"说出你的笔记")
                try{startActivityForResult(intent,14)}catch(_:android.content.ActivityNotFoundException){voiceNote=null;toast("请安装或启用系统语音输入服务")}
            },
            onTitle={noteTitleOptions(id,noteId)}
        )
        editor.requestTitle={generateNoteTitle(id,noteId)}
        noteEditor=editor
        draftSaver={editor.flush()}
        noteTitleRefresh={store.read(id).optJSONArray("notes")?.objects()?.firstOrNull{it.optString("id")==noteId}?.let{editor.refreshTitle(it)}}
        root.addView(editor,LinearLayout.LayoutParams(-1,0,1f))
        val position=notePositions["$id:$noteId"]?:0
        editor.scroller.post{editor.scroller.scrollTo(0,position)}
    }
    private fun noteTitleOptions(id:String,noteId:String) {
        if(noteEditor?.flush()==false)return
        val note=store.read(id).optJSONArray("notes")?.objects()?.firstOrNull{it.optString("id")==noteId}?:return
        val configured=Provider.configured(store.config())
        val label=when {
            !configured->"配置 AI 生成标题"
            note.optString("titleStatus") in setOf("failed","generating")->"重试生成标题"
            else->"生成笔记标题"
        }
        sheet("笔记标题").options(listOf(SheetAction(label,icon="spark"){
            if(configured) {
                store.update(id){book->book.getJSONArray("notes").objects().firstOrNull{it.optString("id")==noteId}?.remove("titleManual")}
                noteEditor?.allowGeneratedTitle()
                generateNoteTitle(id,noteId)
            } else navigate({noteDetail(id,noteId)},{aiSettings()})
        })).show()
    }
    private fun noteOptions(id:String,noteId:String) {
        if(noteEditor?.flush()==false)return
        val b=store.read(id)
        val n=b.optJSONArray("notes")?.objects()?.firstOrNull{it.optString("id")==noteId}?:return
        val actions=mutableListOf(SheetAction(if(n.optBoolean("favorite"))"取消收藏" else "收藏笔记",icon="spark"){
            store.update(id){book->book.getJSONArray("notes").objects().firstOrNull{it.optString("id")==noteId}?.put("favorite",!n.optBoolean("favorite"))}
            toast(if(n.optBoolean("favorite"))"已取消收藏" else "已收藏")
        })
        b.getJSONArray("conversations").objects().firstOrNull{it.optString("id")==n.optString("conversation")}?.let{conv->
            actions.add(SheetAction("来源讨论",icon="chat"){navigate({noteDetail(id,noteId)},{chat(id,conv.getString("scope"),conv.getString("id"))})})
        }
        n.optJSONArray("sources")?.let{sources->for(i in 0 until sources.length()) {
            val sid=sources.getString(i)
            actions.add(SheetAction("原文 ↗ 关联段落",icon="book"){navigate({noteDetail(id,noteId)},{read(id,obj("segment" to sid,"offset" to 0))})})
        }}
        actions.add(SheetAction("笔记标题",icon="spark"){noteTitleOptions(id,noteId)})
        actions.add(SheetAction("删除",icon="delete",danger=true){confirm("删除笔记？",n.optString("text")){
            draftSaver=null
            store.update(id){it.put("notes",it.getJSONArray("notes").objects().filter{a->a.optString("id")!=noteId}.json())}
            onBackPressed()
        }})
        sheet("笔记选项").options(actions).show()
    }
    private fun generateNoteTitle(id:String,noteId:String) {
        NoteTitles.generate(store,id,noteId){runOnUiThread {refreshNoteTitles(id)}}
        if(activeBook==id && screen in setOf("notes","note"))noteTitlesPending=true
    }
    private fun refreshNoteTitles(id:String) {
        if(activeBook!=id || screen !in setOf("notes","note"))return
        val saved=store.read(id).optJSONArray("notes")?.objects().orEmpty()
        noteTitlesPending=saved.any{it.optString("titleStatus")=="generating" && NoteTitles.isGenerating(id,it.optString("id"))}
        if(screen=="notes")notesPage?.refreshNotes(saved)
        if(screen=="note")noteTitleRefresh?.invoke()
    }
    private fun newBookNote(id:String) {
        val noteId = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val created = runCatching {
            store.update(id) { book ->
                book.getJSONArray("notes").put(obj(
                    "id" to noteId, "title" to "", "text" to "",
                    "sources" to JSONArray(), "scopeTitle" to "我的想法",
                    "created" to now, "updated" to now
                ))
            }
        }.onFailure { toast("新建失败：${it.message}，请重试") }.isSuccess
        if (!created) return
        notesStates.getOrPut(id) { NotesPage.State() }.apply {
            query = ""; scrollY = 0
        }
        navigate({ notes(id) }, { noteDetail(id, noteId) })
    }
    private fun memory(id: String) {
        val b=store.read(id);show("memory","书籍记忆",b.optString("title"));val c=scroll(root)
        toolbarActions.addView(ui.iconButton("reload","刷新书籍记忆"){memory(id)})
        c.addView(ui.text("伴读对这本书的理解",22f,UiKit.INK,true));c.addView(ui.text("它会随着讨论生长，改动由你确认。",14f,UiKit.MUTED))
        c.addView(ui.badge("第 ${b.optInt("memoryVersion")} 版 · ${b.optString("status")}"),LinearLayout.LayoutParams(-2,-2).apply{topMargin=dp(12);bottomMargin=dp(6)})
        val content=column(c);content.addView(ui.text("本书理解",12f,UiKit.GREEN,true));content.addView(ui.text(b.optString("memory").ifBlank {"初始记忆尚未完成。配置接口后，在书架的“更多”中继续分析。"},17f).apply{setTextIsSelectable(true)})
        val used=b.optJSONObject("lastUsage")
        val usage=if(used==null)"服务尚未返回" else listOf("输入 ${used.optLong("prompt_tokens",used.optLong("input_tokens"))}","输出 ${used.optLong("completion_tokens",used.optLong("output_tokens"))}").joinToString(" · ")+" tokens"
        c.addView(ui.text("最近一次用量 · $usage",12f,UiKit.MUTED))
        b.getJSONArray("proposals").objects().filter {it.optString("status")=="pending"}.forEach { p ->
            val proposal=column(c)
            proposal.addView(ui.text("待确认的记忆改动",20f,UiKit.INK,true));proposal.addView(ui.text("基于版本 ${p.optInt("baseVersion")} · ${p.getString("reason")}",13f,UiKit.MUTED))
            val old=ui.card(proposal,UiKit.BACKGROUND);old.addView(ui.text("原内容",12f,UiKit.MUTED,true));old.addView(ui.text(p.getString("old"),15f))
            val next=ui.card(proposal,UiKit.TINT);next.addView(ui.text("新内容",12f,UiKit.GREEN,true));next.addView(ui.text(p.getString("content"),15f))
            val stale=!Rules.canAccept(b,p)
            if(stale)proposal.addView(label("基准已过期。不能覆盖当前记忆；请回原对话要求根据最新记忆重新提出改动。",14f))
            row(proposal,primary(if(stale)"已过期" else "接受改动") {
                if(!stale)runCatching {engine.decideMemory(id,p.getString("id"),true);memory(id)}.onFailure {error(it as Exception)}
            }.apply{isEnabled=!stale},textButton("拒绝") {engine.decideMemory(id,p.getString("id"),false);memory(id)})
        }
    }
    private fun aiSettings() {
        val cfg=store.config().let {
            if(it.optString("baseUrl").isBlank() && it.optString("model").isBlank())ProviderSettings.applyPreset(it,"deepseek-flash") else it
        }
        show("aiSettings","AI 配置")
        val content=ui.settingsContent(root)
        val connection=ui.settingsFormGroup(content)
        val base=ui.settingsField(connection,"Base URL",cfg.optString("baseUrl"),"https://你的接口/v1")
        val key=ui.settingsField(connection,"API Key","",if(cfg.optString("encryptedKey").isBlank())"输入密钥" else "已保存；留空保持",password=true)
        val model=ui.settingsField(connection,"模型名称",cfg.optString("model"),"供应商提供的模型 ID")
        val context=ui.settingsFormGroup(content)
        val budget=ui.settingsField(context,"上下文预算（tokens）",cfg.optString("budget","16000")).apply {
            inputType=InputType.TYPE_CLASS_NUMBER
        }
        val usage=Switch(this).apply {
            text="显示接口用量"
            textSize=18f * ui.settingsScale
            setTextColor(UiKit.SETTINGS_INK)
            minimumHeight=maxOf(dp(48),ui.settingsDp(65.4f))
            isChecked=cfg.optBoolean("requestUsage")
            context.addView(this,LinearLayout.LayoutParams(-1,-2))
        }
        ui.settingsRow(connection,"选择 DeepSeek 模型") {
            val ids=arrayOf("deepseek-flash","deepseek-v4-pro")
            val titles=listOf("Flash · 日常伴读（推荐）","Pro · 深度解读")
            sheet("选择 DeepSeek 模型").options(ids.mapIndexed { which,modelId ->
                SheetAction(titles[which],modelId,"spark") {
                    val preset=ProviderSettings.applyPreset(cfg,ids[which])
                    base.setText(preset.getString("baseUrl"))
                    model.setText(preset.getString("model"))
                    budget.setText(preset.optString("budget",cfg.optString("budget","16000")))
                    toast("已填入，保存后生效；请填写 DeepSeek 的 API Key")
                }
            }).action("取消").show()
        }.apply {setPadding(0,paddingTop,0,paddingBottom)}
        fun save(): Boolean = try {
            val url=runCatching{java.net.URL(base.text.toString().trim().trimEnd('/'))}.getOrElse {
                base.error="请填写完整的 HTTPS 地址"
                base.requestFocus()
                throw IllegalArgumentException("请填写完整的 HTTPS 地址，例如 https://你的接口/v1")
            }
            require(url.protocol=="https" && url.userInfo==null && url.query==null && url.ref==null) {"Base URL 必须是无查询参数的 HTTPS 地址"}
            require(model.text.isNotBlank()) {"请填写模型名称"}
            val n=TokenBudget.parse(budget.text.toString().trim()).toString()
            store.update("config") { saved ->
                if(key.text.isNotBlank())saved.put("encryptedKey",KeyVault.encrypt(key.text.toString().trim()))
                saved.put("baseUrl",url.toString()).put("model",model.text.toString().trim())
                    .put("budget",n).put("requestUsage",usage.isChecked)
            }
            key.setText("")
            key.hint="已保存；留空保持"
            AnalysisJob.schedule(this)
            true
        } catch(e: Exception) {
            error(e)
            false
        }
        val actions=ui.settingsGroup(content)
        ui.settingsAction(actions,"保存设置",Action.PRIMARY) {
            if(save())toast("已保存，将用于后续回答")
        }
        val test=ui.settingsAction(actions,"保存并测试连接") {}
        test.setOnClickListener {
            if(save()) {
                test.isEnabled=false
                toast("正在测试真实接口…")
                AiTasks.chat.execute {
                    try {
                        val text=Provider(store.config(),CancelToken()).complete("请简短回复。","请回复：连接成功")
                        runOnUiThread {test.isEnabled=true;message("接口返回",text)}
                    } catch(e: Exception) {
                        runOnUiThread {test.isEnabled=true;error(e)}
                    }
                }
            }
        }
        val credentials=ui.settingsGroup(content)
        ui.settingsAction(credentials,"清除 API Key",Action.DANGER) {
            confirm("清除接口密钥？","后续 AI 请求将暂停，原文及已保存内容仍可阅读。") {
                store.update("config"){it.remove("encryptedKey")}
                key.setText("")
                key.hint="输入密钥"
                toast("已清除 API Key")
            }
        }
    }

    /** One named, focusable entry in the settings landing menu: title only, no descriptive copy. */
    private fun settingsEntry(parent: LinearLayout, iconName: String, title: String, action: ()->Unit) {
        val entry=LinearLayout(this).apply {
            orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL
            minimumHeight=dp(72);setPadding(dp(4),dp(10),dp(4),dp(10))
            isClickable=true;isFocusable=true;defaultFocusHighlightEnabled=false
            contentDescription=title
            background=ui.tap(14)
            setOnClickListener{action()}
        }
        entry.addView(ImageView(this).apply {
            setImageDrawable(ui.icon(iconName,UiKit.TOOL));background=ui.frostedSurface(UiKit.SEARCH,14,false)
            setPadding(dp(10),dp(10),dp(10),dp(10));importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
        },LinearLayout.LayoutParams(dp(42),dp(42)))
        entry.addView(ui.text(title,16f,UiKit.INK,true).apply{
            typeface=android.graphics.Typeface.create("sans-serif-medium",android.graphics.Typeface.NORMAL)
            includeFontPadding=false;setPadding(dp(14),0,dp(8),0);importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
        },LinearLayout.LayoutParams(0,-2,1f))
        entry.addView(ImageView(this).apply{setImageDrawable(ui.icon("next",UiKit.MUTED));importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO},LinearLayout.LayoutParams(dp(16),dp(20)))
        parent.addView(entry,LinearLayout.LayoutParams(-1,-2))
    }

    /** Settings starts as a menu so AI, voice, reading and backup are never mixed in one form. */
    private fun settings() {
        show("settings","设置")
        val content=ui.settingsContent(root)
        val preferences=ui.settingsGroup(content)
        ui.settingsRow(preferences,"AI 配置") {navigate({settings()},{aiSettings()})}
        ui.settingsRow(preferences,"语音朗读 · TTS") {speechUi.settings(asPage=true)}
        ui.settingsRow(preferences,"阅读外观") {ReadingSettingsDialog(this,ReadingPreferences.from(store.config()),::applyReadingPreferences).show(asPage=true)}
        val data=ui.settingsGroup(content)
        ui.settingsRow(data,"连接电脑") {navigate({settings()},{mcpSettings()})}
        ui.settingsRow(data,"数据备份") {navigate({settings()},{backupSettings()})}
    }

    private fun backupSettings() {
        show("backupSettings","数据备份")
        val content=ui.settingsContent(root)
        val data=ui.settingsGroup(content)
        ui.settingsRow(data,"导出数据"){exportBackup()}
        ui.settingsRow(data,"从备份恢复"){pickBackup()}
    }

    private fun mcpSettings() {
        show("mcpSettings","连接电脑")
        mcpSettingsPage=BanduMcpSettings(ui.settingsContent(root),ui,::requestMcpStart,::pickMcpCertificate)
    }

    private fun openMcpFromNotification() {
        if(screen!="mcpSettings")navigate({shelf()},{mcpSettings()})
        intent.action=null
    }

    private fun requestMcpStart() {
        val permission=android.Manifest.permission.POST_NOTIFICATIONS
        val prefs=getPreferences(MODE_PRIVATE)
        if(android.os.Build.VERSION.SDK_INT>=33 && checkSelfPermission(permission)!=android.content.pm.PackageManager.PERMISSION_GRANTED &&
            !prefs.getBoolean("askedMcpNotifications",false)) {
            prefs.edit().putBoolean("askedMcpNotifications",true).apply()
            requestPermissions(arrayOf(permission),mcpNotificationRequest)
        } else startMcp()
    }

    override fun onRequestPermissionsResult(requestCode: Int,permissions: Array<String>,grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode,permissions,grantResults)
        if(requestCode==mcpNotificationRequest && screen=="mcpSettings")startMcp()
    }

    private fun startMcp() {
        try { BanduMcpService.start(this) }
        catch(_:RuntimeException) { toast("无法开启连接，请返回伴读后重试。") }
    }

    private fun pickMcpCertificate() {
        if(BanduMcpService.state.certificate.isEmpty())return
        startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("application/x-pem-file").putExtra(Intent.EXTRA_TITLE,BanduMcpIdentity.CERTIFICATE_FILE),mcpCertificateRequest)
    }

    private fun writeMcpCertificate(uri: android.net.Uri) {
        AiTasks.chat.execute {
            val success=runCatching {
                val pem=BanduMcpIdentity.authority(applicationContext).certificatePem()
                checkNotNull(contentResolver.openOutputStream(uri,"wt")).use { it.write(pem.toByteArray(Charsets.UTF_8)) }
            }.isSuccess
            runOnUiThread {toast(if(success)"配对证书已保存" else "保存证书失败，请重新选择位置。")}
        }
    }
}

