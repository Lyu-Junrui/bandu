package cn.aibandu.discussion

import android.os.SystemClock
import android.test.ActivityInstrumentationTestCase2
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import cn.aibandu.MainActivity
import cn.aibandu.ai.AiEngine
import cn.aibandu.ai.AiTasks
import cn.aibandu.ai.BookOverview
import cn.aibandu.content.Epub
import cn.aibandu.data.Store
import cn.aibandu.data.json
import cn.aibandu.data.obj
import cn.aibandu.data.objects
import cn.aibandu.reader.ReaderView
import cn.aibandu.reader.ReadingPreferences
import org.json.JSONObject
import org.json.JSONTokener
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@Suppress("DEPRECATION")
class SelectionDiscussionDeviceTest:ActivityInstrumentationTestCase2<MainActivity>(MainActivity::class.java) {
    private val id="book:selection-device-test"
    private lateinit var store:Store
    private lateinit var savedConfig:String
    private lateinit var reader:ReaderView
    private fun main(block:()->Unit){var failure:Throwable?=null;activity.runOnUiThread{try{block()}catch(t:Throwable){failure=t}};instrumentation.waitForIdleSync();failure?.let{throw it}}
    private fun views(v:View):List<View> = listOf(v)+(if(v is ViewGroup)(0 until v.childCount).flatMap{views(v.getChildAt(it))}else emptyList())
    private fun js(code:String):String {
        val latch=CountDownLatch(1);var result=""
        main{reader.evaluateJavascript(code){result=it;latch.countDown()}}
        assertTrue(latch.await(10,TimeUnit.SECONDS));return result
    }
    private fun json(code:String)=JSONObject(JSONTokener(js("JSON.stringify($code)")).nextValue().toString())
    override fun setUp() {
        super.setUp();val a=activity;store=Store.get(instrumentation.targetContext);savedConfig=store.config().toString();store.delete(id)
        val info=instrumentation.uiAutomation.serviceInfo
        info.flags=info.flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or android.accessibilityservice.AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
        instrumentation.uiAutomation.serviceInfo=info
        // Pin reading preferences so geometry never depends on whatever an interrupted run left behind.
        store.update("config"){ReadingPreferences().writeTo(it);it.put("baseUrl","https://fixture.invalid").put("model","fixture").put("encryptedKey","fixture").put("budget",64000)}
        val dir=store.folder(id);dir.mkdirs();val file=File(dir,"test.epub")
        val entries=mapOf("META-INF/container.xml" to "<container><rootfiles><rootfile full-path='b.opf'/></rootfiles></container>",
            "b.opf" to "<package><metadata><title>选段测试</title></metadata><manifest><item id='c' href='c.xhtml'/></manifest><spine><itemref idref='c'/></spine></package>",
            "c.xhtml" to "<html><body><p>第一段是附近上下文。</p><p>理解<strong>原因</strong>与<em>承担责任</em>可以同时存在。同一句。同一句。</p><p>甲😀乙是后一段。</p>"+(0..20).joinToString(""){"<p>更多内容用于翻页验证。${"正文内容。".repeat(15)}</p>"}+"</body></html>")
        ZipOutputStream(file.outputStream()).use{z->entries.forEach{(k,v)->z.putNextEntry(ZipEntry(k));z.write(v.toByteArray());z.closeEntry()}}
        val b=Epub.parse(file,File(dir,"content")).put("id",id).put("analysisPaused",true)
        BookOverview.save(b,"固定总览");store.update(id){o->b.keys().forEach{o.put(it,b.get(it))}}
        main{a.read(id)};reader=views(a.window.decorView).filterIsInstance<ReaderView>().first()
        for(i in 0..200){if(reader.ready)break;SystemClock.sleep(50)};assertTrue(reader.ready)
    }
    override fun tearDown() {
        try{AiTasks.stopBook(id);main{activity.shelf()};store.delete(id);val old=JSONObject(savedConfig);store.update("config"){c->c.keys().asSequence().toList().forEach{c.remove(it)};old.keys().forEach{c.put(it,old.get(it))}}}finally{super.tearDown()}
    }
    private fun selectStyled()=json("(()=>{const nodes=segments.get('s1'),end=nodes.find(n=>n.textContent.includes('可以'));getSelection().setBaseAndExtent(nodes[0].firstChild,0,end.firstChild,2);return captureSelection();})()")
    private fun open(capture:JSONObject) {
        val m=MainActivity::class.java.getDeclaredMethod("discussSelection",String::class.java,JSONObject::class.java).apply{isAccessible=true}
        main{m.invoke(activity,id,capture)}
    }
    fun testStyledSelectionMapsVerbatimAndEmptySelectionDoesNotReuseIt() {
        val selected=SelectionDiscussion.create(store.read(id),selectStyled())
        assertEquals("理解原因与承担责任可以",selected.getString("quote"))
        assertEquals(0,selected.getJSONObject("from").getInt("offset"))
        assertEquals(11,selected.getJSONObject("to").getInt("offset"))
        assertEquals("null",js("getSelection().removeAllRanges();captureSelection()"))
    }
    fun testOpeningWaitsForQuestionAndRestoresDraftAndReadingPosition() {
        val position=store.read(id).getJSONObject("position").toString();open(selectStyled())
        val b=store.read(id);val c=b.getJSONArray("conversations").getJSONObject(0)
        assertEquals(0,c.getJSONArray("messages").length());assertFalse(AiTasks.active.containsKey("$id:${c.getString("id")}"))
        val texts=views(activity.window.decorView).filterIsInstance<TextView>()
        assertTrue(texts.any{it.text.toString().contains("理解原因与承担责任可以")})
        val input=texts.filterIsInstance<EditText>().first();assertEquals("",input.text.toString());assertEquals("问原文",input.hint.toString())
        main{input.setText("为什么可以同时存在？");activity.onBackPressed()}
        assertEquals(position,store.read(id).getJSONObject("position").toString())
        assertEquals("为什么可以同时存在？",store.read(id).getJSONArray("conversations").getJSONObject(0).getString("draft"))
        val chat=MainActivity::class.java.getDeclaredMethod("chat",String::class.java,String::class.java,String::class.java,Boolean::class.javaPrimitiveType).apply{isAccessible=true}
        main{chat.invoke(activity,id,c.getString("scope"),c.getString("id"),false)}
        assertEquals("为什么可以同时存在？",views(activity.window.decorView).filterIsInstance<EditText>().first().text.toString())
    }
    fun testRequestCarriesExactSelectionSeparateFromQuestionAndKeepsInlineLinks() {
        open(selectStyled());val conversation=store.read(id).getJSONArray("conversations").getJSONObject(0);var request:JSONObject?=null
        val engine=AiEngine(store){_,payload,delta->request=JSONObject(payload);val response=obj("answer" to "[[s1|理解原因]]可以帮助理解。","citations" to listOf(obj("id" to "s1","quote" to "理解原因")).json()).toString();delta(response);response}
        MainActivity::class.java.getDeclaredField("engine").apply{isAccessible=true;set(activity,engine)}
        main{views(activity.window.decorView).filterIsInstance<EditText>().first().setText("为什么？");views(activity.window.decorView).first{it.contentDescription=="发送"}.performClick()}
        val conv=conversation.getString("id")
        for(i in 0..200){if(AiEngine.findConversation(store.read(id),conv).getJSONArray("messages").objects().lastOrNull()?.optBoolean("complete")==true && !AiTasks.active.containsKey("$id:$conv"))break;SystemClock.sleep(50)}
        assertNotNull(request)
        assertEquals("为什么？",request!!.getString("request"))
        assertEquals("理解原因与承担责任可以",request!!.getJSONObject("scope").getString("selectedQuote"))
        val sources=request!!.getJSONArray("sources").objects();assertTrue(sources.any{it.getString("id")=="s1" && it.getString("text")=="理解原因与承担责任可以同时存在。同一句。同一句。"})
        val answer=AiEngine.findConversation(store.read(id),conv).getJSONArray("messages").objects().last()
        assertTrue(answer.optBoolean("complete"));assertEquals(1,answer.getJSONArray("citations").length())
    }
    fun testCrossParagraphAndRepeatedSentenceUseExactDomOffsets() {
        val capture=json("(()=>{const a=segments.get('s1').slice(-1)[0].firstChild,b=segments.get('s2')[0].firstChild,r=document.createRange();r.setStart(a,a.length-4);r.setEnd(b,3);getSelection().removeAllRanges();getSelection().addRange(r);return captureSelection();})()")
        val s=SelectionDiscussion.create(store.read(id),capture)
        assertEquals("同一句。\n甲😀",s.getString("quote"))
        assertEquals(20,s.getJSONObject("from").getInt("offset"))
        assertEquals(3,s.getJSONObject("to").getInt("offset"))
    }
    fun testInsufficientBudgetNeverSendsTruncatedParagraphs() {
        val scope=SelectionDiscussion.create(store.read(id),selectStyled());val engine=AiEngine(store){_,_,_->fail("Oversized selection must fail before transport");""}
        val conv=engine.conversation(id,scope,true)
        store.update("config"){it.put("budget",8192).put("manualPreference","很长的偏好".repeat(2000))}
        // A large, valid question leaves no space for the mandatory original paragraph.
        try{engine.reply(id,scope.getString("id"),conv,"很长的问题。".repeat(2000),false){};fail("Expected budget failure")}catch(expected:IllegalArgumentException){assertTrue(expected.message.orEmpty().contains("预算"))}
        val answer=AiEngine.findConversation(store.read(id),conv).getJSONArray("messages").objects().last()
        assertFalse(answer.optBoolean("complete"));assertTrue(answer.getString("error").contains("预算"))
    }
    private fun longPress(segment:String="s1"):android.view.ActionMode {
        val point=json("(()=>{const n=segments.get('$segment')[0].firstChild,r=document.createRange();r.setStart(n,0);r.setEnd(n,1);const b=r.getBoundingClientRect();return {x:(b.left+b.right)/2,y:(b.top+b.bottom)/2,width:innerWidth};})()")
        val location=IntArray(2);main{reader.getLocationOnScreen(location)}
        val scale=reader.width/point.getDouble("width");val x=(location[0]+point.getDouble("x")*scale).toFloat();val y=(location[1]+point.getDouble("y")*scale).toFloat()
        val down=SystemClock.uptimeMillis()
        instrumentation.sendPointerSync(android.view.MotionEvent.obtain(down,down,android.view.MotionEvent.ACTION_DOWN,x,y,0));SystemClock.sleep(850)
        instrumentation.sendPointerSync(android.view.MotionEvent.obtain(down,SystemClock.uptimeMillis(),android.view.MotionEvent.ACTION_UP,x,y,0))
        var mode:android.view.ActionMode?=null
        for(i in 0..80){mode=ReaderView::class.java.getDeclaredField("selectionMode").apply{isAccessible=true}.get(reader) as? android.view.ActionMode;if(mode!=null)break;SystemClock.sleep(50)}
        assertNotNull("Long press must open native selection mode",mode)
        assertNotNull("Long press must offer companion selection menu",waitMenu("问伴读"))
        return mode!!
    }
    private fun shot(name:String) {
        SystemClock.sleep(250)
        val image=instrumentation.uiAutomation.takeScreenshot();File(instrumentation.targetContext.filesDir,"$name.png").outputStream().use{image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};image.recycle()
    }
    fun testRealLongPressMenuOpensWithoutGenerating() {
        val mode=longPress()
        val ask=waitMenu("问伴读")
        assertNotNull("Long press must offer companion selection menu",ask)
        assertEquals("System action menu must be suppressed",0,mode.menu.size())
        shot("selection-menu")
        val expected=SelectionDiscussion.create(store.read(id),json("captureSelection()")).getString("quote")
        assertTrue(ask!!.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK))
        ask.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)
        for(i in 0..100){if(store.read(id).getJSONArray("conversations").length()>0)break;SystemClock.sleep(50)}
        instrumentation.waitForIdleSync()
        val b=store.read(id);assertEquals(1,b.getJSONArray("conversations").length())
        val c=b.getJSONArray("conversations").getJSONObject(0)
        assertEquals(0,c.getJSONArray("messages").length())
        assertEquals(expected,b.getJSONObject("scopes").getJSONObject(c.getString("scope")).getString("quote"))
        SystemClock.sleep(400)
        val screenshot=instrumentation.uiAutomation.takeScreenshot();File(instrumentation.targetContext.filesDir,"selection-discussion.png").outputStream().use{screenshot.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};screenshot.recycle()
    }
    fun testSelectedSentenceActionUsesCurrentSelection() {
        var selected:JSONObject?=null
        main{reader.onListenSelection={selected=it}}
        longPress()
        val expected=json("captureSelection()")
        val listen=waitMenu("从本句听")
        assertNotNull("Selection menu must offer sentence playback",listen)
        assertTrue(listen!!.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK))
        for(i in 0..80){if(selected!=null)break;SystemClock.sleep(50)}
        assertNotNull("Selection was not delivered",selected)
        assertEquals(expected.toString(),selected!!.toString())
        assertEquals(0,store.read(id).getJSONArray("conversations").length())
    }
    private fun waitMenu(label:String):android.view.accessibility.AccessibilityNodeInfo? {
        for(i in 0..60){
            val roots=instrumentation.uiAutomation.windows.mapNotNull{it.root}
            val node=roots.flatMap{it.findAccessibilityNodeInfosByText(label)}.firstOrNull{it.text?.toString()==label && it.isVisibleToUser && it.isClickable && it.viewIdResourceName=="cn.aibandu:id/selection_action"}
            if(node!=null)return node
            SystemClock.sleep(50)
        }
        return null
    }
    private fun assertNoMenu() {
        SystemClock.sleep(350)
        assertTrue(instrumentation.uiAutomation.windows.mapNotNull{it.root}.flatMap{it.findAccessibilityNodeInfosByViewId("cn.aibandu:id/selection_action")}.none{it.isVisibleToUser})
    }
    private fun clickMenu(label:String,physical:Boolean=false) {
        val n=waitMenu(label)
        if(n==null)shot("selection-menu-missing")
        assertNotNull("Missing $label",n)
        if(physical){
            val r=android.graphics.Rect();n!!.getBoundsInScreen(r);val now=SystemClock.uptimeMillis()
            instrumentation.sendPointerSync(android.view.MotionEvent.obtain(now,now,0,r.centerX().toFloat(),r.centerY().toFloat(),0))
            instrumentation.sendPointerSync(android.view.MotionEvent.obtain(now,now+80,1,r.centerX().toFloat(),r.centerY().toFloat(),0))
        } else assertTrue(n!!.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK))
        SystemClock.sleep(300);instrumentation.waitForIdleSync()
    }
    fun testCopyUsesCurrentSelectionAndClosesMenu() {
        longPress()
        val selected=JSONTokener(js("getSelection().toString()")).nextValue().toString()
        assertTrue("Native initial selection must belong to the fixture word",selected in listOf("理","解","理解"))
        // Copy must use the selection that exists at click time, so read it right before the tap.
        val reference=JSONTokener(js("getSelection().toString()")).nextValue().toString()
        clickMenu("复制",true)
        main {
            val clipboard=activity.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            assertEquals("Menu tap must copy the selection it was opened for",reference,clipboard.primaryClip!!.getItemAt(0).text.toString())
        }
        assertEquals("true",js("getSelection().isCollapsed"));assertNoMenu()
        assertEquals(0,store.read(id).getJSONArray("conversations").length())
    }
    fun testDraggingNativeHandleUpdatesSelectionAndCopy() {
        longPress()
        val initial=JSONTokener(js("getSelection().toString()")).nextValue().toString()
        // Prefer the next characters on the same line: at 320dp a wrapped line would put 原因 elsewhere.
        val point=json("(()=>{const s=getSelection(),g=s.getRangeAt(0),r=g.getClientRects()[0];let t=null,text='';const n=g.endContainer;if(n.nodeType===3&&g.endOffset+2<=n.length){const q=document.createRange();q.setStart(n,g.endOffset);q.setEnd(n,g.endOffset+2);const b=q.getBoundingClientRect();if(b.width>0&&Math.abs(b.top-r.top)<2){t=b;text=n.data.slice(g.endOffset,g.endOffset+2);}}if(!t){const e=segments.get('s1').find(x=>x.textContent==='原因');t=e.getBoundingClientRect();text='原因';}return {x:r.right+5,y:r.bottom+10,tx:t.right+5,ty:t.bottom+10,width:innerWidth,text:text};})()")
        val target=point.getString("text")
        val loc=IntArray(2);main{reader.getLocationOnScreen(loc)};val scale=reader.width/point.getDouble("width")
        fun x(k:String)=(loc[0]+point.getDouble(k)*scale).toFloat()
        fun y(k:String)=(loc[1]+point.getDouble(k)*scale).toFloat()
        val down=SystemClock.uptimeMillis()
        instrumentation.sendPointerSync(android.view.MotionEvent.obtain(down,down,0,x("x"),y("y"),0))
        for(i in 1..15){SystemClock.sleep(30);val f=i/15f;instrumentation.sendPointerSync(android.view.MotionEvent.obtain(down,SystemClock.uptimeMillis(),2,x("x")+(x("tx")-x("x"))*f,y("y")+(y("ty")-y("y"))*f,0))}
        instrumentation.sendPointerSync(android.view.MotionEvent.obtain(down,SystemClock.uptimeMillis(),1,x("tx"),y("ty"),0));SystemClock.sleep(350)
        val quote=json("captureSelection()").getJSONArray("pieces").objects().joinToString(""){it.getString("text")}
        assertTrue("Actual handle drag must extend original selection: $initial + $target -> $quote",quote.length>initial.length && quote.startsWith(initial) && quote.contains(target))
        shot("selection-menu-drag");clickMenu("复制")
        main{val c=activity.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager;assertEquals(quote,c.primaryClip!!.getItemAt(0).text.toString())}
    }
    fun testViewportResizeClearsSelectionAndMenu() {
        longPress();val oldHeight=reader.height
        main{reader.layoutParams=(reader.layoutParams as android.widget.LinearLayout.LayoutParams).apply{height=oldHeight/2;weight=0f}}
        SystemClock.sleep(300);assertTrue("Fixture must actually resize WebView",reader.height<oldHeight)
        SystemClock.sleep(700);assertNoMenu();assertEquals("true",js("getSelection().isCollapsed"))
    }
    fun testTopMultilineSelectionMenuAvoidsEndHandle() {
        longPress("s0")
        val point=json("(()=>{const r=getSelection().getRangeAt(0).getClientRects()[0],n=segments.get('s1').find(n=>n.textContent.includes('可以')),t=document.createRange();t.setStart(n.firstChild,n.firstChild.length-1);t.setEnd(n.firstChild,n.firstChild.length);const e=t.getBoundingClientRect();return {x:r.right+5,y:r.bottom+10,tx:e.right+5,ty:e.bottom+10,width:innerWidth};})()")
        val loc=IntArray(2);main{reader.getLocationOnScreen(loc)};val scale=reader.width/point.getDouble("width")
        val sx=(loc[0]+point.getDouble("x")*scale).toFloat();val sy=(loc[1]+point.getDouble("y")*scale).toFloat()
        val ex=(loc[0]+point.getDouble("tx")*scale).toFloat();val ey=(loc[1]+point.getDouble("ty")*scale).toFloat()
        val down=SystemClock.uptimeMillis();instrumentation.sendPointerSync(android.view.MotionEvent.obtain(down,down,0,sx,sy,0))
        for(i in 1..15){SystemClock.sleep(25);val f=i/15f;instrumentation.sendPointerSync(android.view.MotionEvent.obtain(down,SystemClock.uptimeMillis(),2,sx+(ex-sx)*f,sy+(ey-sy)*f,0))}
        instrumentation.sendPointerSync(android.view.MotionEvent.obtain(down,SystemClock.uptimeMillis(),1,ex,ey,0));SystemClock.sleep(400)
        val bound=json("(()=>{const r=getSelection().getRangeAt(0).getBoundingClientRect();return {top:r.top,bottom:r.bottom,height:r.height};})()")
        assertTrue("Fixture needs multiple lines",bound.getDouble("height")>80)
        val button=waitMenu("复制");assertNotNull(button);val menu=android.graphics.Rect();button!!.getBoundsInScreen(menu)
        val bottom=loc[1]+bound.getDouble("bottom")*scale;val top=loc[1]+bound.getDouble("top")*scale
        assertTrue("Menu must avoid full multiline selection: $menu / $top..$bottom",menu.top>=bottom+12*scale || menu.bottom<=top)
        shot("selection-menu-multiline")
    }
    fun testSelectAllThenAskKeepsWholeBookAndDoesNotGenerate() {
        longPress();clickMenu("全选")
        val captured=json("captureSelection()")
        assertEquals(24,captured.getJSONArray("pieces").objects().map{it.getString("id")}.distinct().size)
        clickMenu("问伴读")
        val b=store.read(id);val conv=b.getJSONArray("conversations").getJSONObject(0)
        val quote=b.getJSONObject("scopes").getJSONObject(conv.getString("scope")).getString("quote")
        assertTrue(quote.startsWith("第一段是附近上下文。"));assertTrue(quote.contains("甲😀乙是后一段。"))
        assertEquals(0,conv.getJSONArray("messages").length());assertNoMenu()
    }
    fun testBackClearsSelectionBeforeLeavingReader() {
        longPress();instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        assertNoMenu();assertEquals("true",js("getSelection().isCollapsed"))
        assertTrue(reader.isAttachedToWindow)
    }
    fun testTapOutsideSelectionDismissesWithoutTurningPage() {
        longPress();val before=json("capture()").getInt("page")
        val loc=IntArray(2);main{reader.getLocationOnScreen(loc)}
        val x=loc[0]+reader.width-10f;val y=loc[1]+reader.height-15f
        val now=SystemClock.uptimeMillis();instrumentation.sendPointerSync(android.view.MotionEvent.obtain(now,now,0,x,y,0));instrumentation.sendPointerSync(android.view.MotionEvent.obtain(now,now+80,1,x,y,0))
        assertNoMenu();assertEquals(before,json("capture()").getInt("page"));assertEquals("true",js("getSelection().isCollapsed"))
    }
    fun testReflowAndLeavingReaderDismissMenu() {
        longPress();main{reader.applyPreferences(ReadingPreferences(fontSize=22))};assertNoMenu()
        for(i in 0..100){if(reader.ready)break;SystemClock.sleep(50)}
        longPress();main{activity.shelf()};assertNoMenu();assertFalse(reader.isAttachedToWindow)
    }
    fun testNightAndEdgeMenusStayInsideReaderAndHaveTouchTargets() {
        main{reader.applyPreferences(ReadingPreferences(theme="night"))};longPress("s0")
        val frame=android.graphics.Rect();main{reader.getGlobalVisibleRect(frame)}
        listOf("复制","问伴读","全选").forEach{label->
            val n=waitMenu(label);assertNotNull(n);val rect=android.graphics.Rect();n!!.getBoundsInScreen(rect)
            assertTrue("$label must stay within reader: $rect / $frame",frame.contains(rect))
            assertTrue("$label must have 48dp touch height",rect.height()>=48*activity.resources.displayMetrics.density-1)
        }
        shot("selection-menu-night")
    }
    fun testCollapsedAndStaleSelectionCannotCreateDiscussion() {
        longPress();val old=js("selectionVersion")
        selectStyled()
        assertEquals("null",js("selectionAction('问伴读',$old)"))
        js("getSelection().removeAllRanges()");assertNoMenu()
        assertEquals(0,store.read(id).getJSONArray("conversations").length())
    }
    fun testSourceCanExpandWhenShortQuoteOverflowsNarrowCard() {
        val capture=json("(()=>{const n=segments.get('s3')[0].firstChild,r=document.createRange();r.setStart(n,0);r.setEnd(n,70);getSelection().removeAllRanges();getSelection().addRange(r);return captureSelection();})()")
        val text=SelectionDiscussion.create(store.read(id),capture).getString("quote");open(capture)
        val body=views(activity.window.decorView).filterIsInstance<TextView>().first{it.text.toString()==text}
        main{val card=body.parent as View;card.layoutParams=card.layoutParams.apply{width=(200*activity.resources.displayMetrics.density).toInt()}}
        SystemClock.sleep(200);instrumentation.waitForIdleSync()
        assertTrue("Fixture must actually overflow; lines=${body.lineCount}",body.lineCount>4 || body.layout.getEllipsisCount(body.layout.lineCount-1)>0)
        val toggle=views(activity.window.decorView).filterIsInstance<android.widget.Button>().firstOrNull{it.text=="展开原文" && it.visibility==View.VISIBLE}
        assertNotNull("Any ellipsized original must offer expansion",toggle)
        main{toggle!!.performClick()}
        assertEquals(Int.MAX_VALUE,body.maxLines)
        assertEquals(text,body.text.toString())
    }
    fun testLongAsciiOverviewDoesNotBlockSmallValidSelection() {
        store.update(id){it.getJSONObject("bookOverview").put("text","overview ".repeat(1500))}
        store.update("config"){it.put("budget",16000)}
        var sent=false
        val engine=AiEngine(store){_,payload,_->sent=true;assertEquals("为什么？",JSONObject(payload).getString("request"));"{\"answer\":\"回答\"}"}
        val scope=SelectionDiscussion.create(store.read(id),selectStyled());val conv=engine.conversation(id,scope,true)
        engine.reply(id,scope.getString("id"),conv,"为什么？",false){}
        assertTrue("Valid request must reach transport",sent)
    }
    fun testExpandedSourceStaysExpandedWhenAnswerCompletes() {
        val text=store.read(id).getJSONArray("segments").getJSONObject(3).getString("text")
        open(obj("pieces" to listOf(obj("id" to "s3","start" to 0,"end" to text.length,"text" to text)).json()))
        val body=views(activity.window.decorView).filterIsInstance<TextView>().first{it.text.toString()==text}
        main{views(activity.window.decorView).filterIsInstance<android.widget.Button>().first{it.text=="展开原文"}.performClick()}
        MainActivity::class.java.getDeclaredField("engine").apply{isAccessible=true;set(activity,AiEngine(store){_,_,_->"{\"answer\":\"回答\"}"})}
        main{views(activity.window.decorView).filterIsInstance<EditText>().first().setText("问题");views(activity.window.decorView).first{it.contentDescription=="发送"}.performClick()}
        for(i in 0..100){SystemClock.sleep(50);instrumentation.waitForIdleSync();if(views(activity.window.decorView).any{it.contentDescription=="发送"})break}
        assertTrue("Answer completion must retain expanded source view",views(activity.window.decorView).contains(body))
        assertEquals(Int.MAX_VALUE,body.maxLines)
    }
    fun testSingleCharacterSourceLinkKeepsItsExactJumpOffset() {
        js("window.probeJump=null;const originalJump=jump;jump=(id,at,h)=>{window.probeJump={id:id,at:at};originalJump(id,at,h);}")
        val text=store.read(id).getJSONArray("segments").getJSONObject(3).getString("text").substring(70,71)
        open(obj("pieces" to listOf(obj("id" to "s3","start" to 70,"end" to 71,"text" to text)).json()))
        val body=views(activity.window.decorView).filterIsInstance<TextView>().first{it.text.toString()==text}
        main{val s=body.text as android.text.Spanned;s.getSpans(0,s.length,android.text.style.ClickableSpan::class.java).first().onClick(body)}
        var node:android.view.accessibility.AccessibilityNodeInfo?=null
        for(i in 0..80){node=instrumentation.uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText("去原文阅读")?.firstOrNull{it.isClickable};if(node!=null)break;SystemClock.sleep(50)}
        assertNotNull(node);assertTrue(node!!.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK));instrumentation.waitForIdleSync();SystemClock.sleep(200)
        assertEquals(70,json("window.probeJump").getInt("at"))
    }
    fun testKeyboardKeepsQuestionAndSendVisible() {
        open(selectStyled())
        val input=views(activity.window.decorView).filterIsInstance<EditText>().first()
        main{input.requestFocus();input.setText("为什么这样说？");(activity.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).showSoftInput(input,android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)}
        val visible=android.graphics.Rect()
        for(i in 0..50){main{activity.window.decorView.getWindowVisibleDisplayFrame(visible)};if(visible.bottom<activity.window.decorView.height-100)break;SystemClock.sleep(50)}
        assertTrue("Real keyboard must be visible",visible.bottom<activity.window.decorView.height-100)
        val send=views(activity.window.decorView).first{it.contentDescription=="发送"};val point=IntArray(2)
        main{send.getLocationOnScreen(point)}
        assertTrue("Send must remain above keyboard",point[1]+send.height<=visible.bottom)
        assertTrue(input.hasFocus());assertEquals("为什么这样说？",input.text.toString())
        val screenshot=instrumentation.uiAutomation.takeScreenshot();File(instrumentation.targetContext.filesDir,"selection-keyboard.png").outputStream().use{screenshot.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};screenshot.recycle()
        main{(activity.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).hideSoftInputFromWindow(input.windowToken,0)}
    }
}
