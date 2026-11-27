package cn.aibandu

import android.test.ActivityInstrumentationTestCase2
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import cn.aibandu.ai.AiEngine
import cn.aibandu.ai.AiTasks
import cn.aibandu.ai.Rules
import cn.aibandu.ai.StreamDecoder
import cn.aibandu.content.Epub
import cn.aibandu.data.KeyVault
import cn.aibandu.data.Store
import cn.aibandu.data.obj
import cn.aibandu.data.objects
import cn.aibandu.reader.ReaderView
import cn.aibandu.reader.ReadingPreferences
import org.json.JSONObject
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@Suppress("DEPRECATION")
class ReaderTest: ActivityInstrumentationTestCase2<MainActivity>(MainActivity::class.java) {
    private fun js(reader:ReaderView, expression:String):String {
        val done=CountDownLatch(1);var result=""
        activity.runOnUiThread{reader.evaluateJavascript(expression){result=it;done.countDown()}}
        assertTrue("WebView JS did not respond",done.await(10,TimeUnit.SECONDS));return result
    }
    private fun withReadingBook(action:(MainActivity,ReaderView,Store)->Unit) {
        val store=Store.get(instrumentation.targetContext);val old=store.config();val id="book:immersive-test"
        store.update("config"){ReadingPreferences().writeTo(it)}
        val b=sample(id).put("analysisPaused",true)
        store.update(id){o->b.keys().forEach{o.put(it,b.get(it))}}
        val a=activity
        try {
            a.runOnUiThread{a.read(id)};instrumentation.waitForIdleSync()
            val r=findReader(a.window.decorView)!!
            for(i in 0..200){if(r.ready)break;SystemClock.sleep(100)}
            assertTrue("Reader must finish offline layout",r.ready)
            action(a,r,store)
        } finally {a.runOnUiThread{a.shelf()};instrumentation.waitForIdleSync();store.delete(id);store.update("config"){o->o.keys().asSequence().toList().forEach{o.remove(it)};old.keys().forEach{o.put(it,old.get(it))}}}
    }
    fun testTypographyReflowsAroundSameTextAndFontIsReallyLoaded() = withReadingBook { a,r,_ ->
        a.runOnUiThread{r.applyPreferences(ReadingPreferences(fontFamily="serif"))};SystemClock.sleep(900);instrumentation.waitForIdleSync()
        assertEquals("true",js(r,"document.fonts.check('20px ReaderSerif') && Array.from(document.fonts).some(f=>f.family==='ReaderSerif'&&f.status==='loaded')"))
        a.runOnUiThread{r.move(4)};SystemClock.sleep(350)
        val before=capture(r);val anchor=before.getJSONObject("from")
        a.runOnUiThread{r.applyPreferences(ReadingPreferences(fontSize=29,fontFamily="sans",lineHeight=2.1,margin=32,theme="night"))}
        SystemClock.sleep(900);instrumentation.waitForIdleSync()
        assertEquals("29px",org.json.JSONTokener(js(r,"getComputedStyle(book).fontSize")).nextValue())
        val changed=capture(r)
        assertTrue("Typography must preserve original text",Rules.pageContains(obj("from" to changed.getJSONObject("from"),"to" to changed.getJSONObject("to")),anchor))
        assertTrue(changed.getInt("pages")>before.getInt("pages"))
        assertEquals("rgb(34, 40, 49)",org.json.JSONTokener(js(r,"getComputedStyle(document.body).backgroundColor")).nextValue())
        screenshot("immersive-night")
    }
    fun testAppSettingsOpensFromReaderTopAndReturnsToSamePosition() = withReadingBook { a,r,_ ->
        val before=capture(r)
        assertFalse(findButton(a.window.decorView,"设置")!!.isShown)
        js(r,"Reader.controls()")
        instrumentation.waitForIdleSync()
        val settings=findButton(a.window.decorView,"设置")!!
        assertTrue(settings.isShown)
        val location=IntArray(2)
        a.runOnUiThread{settings.getLocationOnScreen(location)}
        assertTrue("Settings must be above the text",location[1]<r.top+ a.window.decorView.paddingTop + 64*a.resources.displayMetrics.density)
        a.runOnUiThread{settings.performClick()};instrumentation.waitForIdleSync()
        assertNotNull(findText(a.window.decorView,"AI 配置"))
        a.runOnUiThread{a.onBackPressed()};instrumentation.waitForIdleSync()
        assertSame(r,findReader(a.window.decorView))
        val after=capture(r)
        assertEquals(before.getJSONObject("from").toString(),after.getJSONObject("from").toString())
        assertFalse(findButton(a.window.decorView,"设置")!!.isShown)
        js(r,"Reader.controls()")
        instrumentation.waitForIdleSync()
        val backButton=findButton(a.window.decorView,"返回")!!
        val topBar=backButton.parent as ViewGroup
        val actions=(0 until topBar.childCount).map { topBar.getChildAt(it) }.filterIsInstance<android.widget.Button>()
        assertEquals(listOf("返回","设置"),actions.map{it.contentDescription.toString()})
        a.runOnUiThread{backButton.performClick()};instrumentation.waitForIdleSync()
        assertNull("Top back must leave the reader",findReader(a.window.decorView))
    }
    fun testImmersiveControlsOverlayWithoutMovingTextAndRestoreBars() = withReadingBook { a,r,_ ->
        assertFalse("AI toolbar should be hidden until reader is tapped",findButton(a.window.decorView,"问伴读")!!.isShown)
        assertTrue("Reader should use fullscreen",a.window.decorView.systemUiVisibility and View.SYSTEM_UI_FLAG_FULLSCREEN != 0)
        val paper=r.parent as ViewGroup
        val chrome=paper.parent as ViewGroup
        val root=chrome.parent as ViewGroup
        val density=a.resources.displayMetrics.density
        assertEquals("Reading surface must fill root",root.height-root.paddingTop-root.paddingBottom,chrome.height)
        assertEquals("Reading surface must fill root width",root.width-root.paddingLeft-root.paddingRight,chrome.width)
        assertTrue("Chapter header must stay compact",r.top<=76*density)
        assertTrue("Page footer must stay compact",paper.height-r.bottom<=64*density)
        val before=capture(r)
        js(r,"Reader.controls()")
        SystemClock.sleep(300);instrumentation.waitForIdleSync()
        assertTrue(findButton(a.window.decorView,"问伴读")!!.isShown)
        val after=capture(r)
        assertEquals("Opening controls must not reflow text",before.getJSONObject("from").toString(),after.getJSONObject("from").toString())
        assertEquals(before.getInt("pages"),after.getInt("pages"))
        val topBar=findButton(a.window.decorView,"设置")!!.parent as ViewGroup
        val bottomBar=findButton(a.window.decorView,"目录")!!.parent.parent as ViewGroup
        val topColor=(topBar.background as android.graphics.drawable.ColorDrawable).color
        val bottomColor=(bottomBar.background as android.graphics.drawable.ColorDrawable).color
        assertEquals("Top and bottom reading bars must use the same color",topColor,bottomColor)
        assertEquals(ReadingPreferences.from(Store.get(a).config()).colors.backgroundInt,topColor)
        screenshot("immersive-controls")
        a.runOnUiThread{a.onBackPressed()};instrumentation.waitForIdleSync()
        assertNotNull("Back first closes controls",findReader(a.window.decorView))
        assertFalse(findButton(a.window.decorView,"问伴读")!!.isShown)
        screenshot("immersive-reader")
        a.runOnUiThread{a.shelf()};instrumentation.waitForIdleSync()
        assertEquals(0,a.window.decorView.systemUiVisibility and View.SYSTEM_UI_FLAG_FULLSCREEN)
        assertEquals(-1f,a.window.attributes.screenBrightness)
    }
    fun testReadingToolbarUsesFiveToolsAndSeparateProgressWithoutReflow() = withReadingBook { a,r,_ ->
        val before=capture(r)
        js(r,"Reader.controls()")
        instrumentation.waitForIdleSync()
        val toolDescriptions=listOf("目录","笔记","阅读进度","屏幕亮度","阅读设置")
        toolDescriptions.plus(listOf("问伴读","朗读正文")).forEach { description ->
            val control=findButton(a.window.decorView,description)
            assertNotNull("Missing reading tool $description",control)
            assertTrue("Reading tool must be visible $description",control!!.isShown)
            assertTrue(control.width>=48*a.resources.displayMetrics.density)
        }
        val toolbar=findButton(a.window.decorView,"笔记")!!.parent as ViewGroup
        val actualTools=(0 until toolbar.childCount).map { toolbar.getChildAt(it).contentDescription?.toString() }
        assertEquals("The bottom toolbar must keep its five actions in order",toolDescriptions,actualTools)
        a.runOnUiThread{findButton(a.window.decorView,"阅读进度")!!.performClick()}
        instrumentation.waitForIdleSync()
        listOf("上一页","下一页","问伴读","朗读正文").forEach { description ->
            assertTrue("Progress must keep $description visible",findButton(a.window.decorView,description)!!.isShown)
        }
        assertTrue(findText(a.window.decorView,"阅读时长")!!.isShown)
        assertTrue(findText(a.window.decorView,"上次读到这里")!!.isShown)
        assertNull("The progress panel must omit reading details",findText(a.window.decorView,"阅读明细"))
        assertNull("The progress panel must omit automatic paging",findText(a.window.decorView,"自动翻页"))
        val after=capture(r)
        assertEquals(before.getJSONObject("from").toString(),after.getJSONObject("from").toString())
        assertEquals(before.getInt("pages"),after.getInt("pages"))
        a.runOnUiThread{r.move(1)}
        SystemClock.sleep(350)
        assertEquals(before.getInt("page")+1,capture(r).getInt("page"))
        a.runOnUiThread{findText(a.window.decorView,"上次读到这里")!!.performClick()}
        instrumentation.waitForIdleSync()
        assertEquals("Return must restore the entry position",before.getInt("page"),capture(r).getInt("page"))
        val paging=findButton(a.window.decorView,"上一页")!!.parent as ViewGroup
        val slider=(0 until paging.childCount).map { paging.getChildAt(it) }.filterIsInstance<android.widget.SeekBar>().single()
        val progressArguments=android.os.Bundle().apply {
            putFloat(android.view.accessibility.AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE,slider.max / 2f)
        }
        a.runOnUiThread {
            assertTrue("The progress slider must support accessibility seeking",slider.performAccessibilityAction(
                android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id,progressArguments))
        }
        instrumentation.waitForIdleSync()
        val midpoint=capture(r)
        assertEquals("Accessibility seeking must move the actual reader page",Math.round((before.getInt("pages")-1) / 2f),midpoint.getInt("page"))
        assertTrue("The fixture must exercise a real page change",midpoint.getInt("page")!=before.getInt("page"))
        a.runOnUiThread{findText(a.window.decorView,"上次读到这里")!!.performClick()}
        instrumentation.waitForIdleSync()
        assertEquals("Return after accessibility seeking must restore the entry position",before.getInt("page"),capture(r).getInt("page"))
        SystemClock.sleep(2300)
        screenshot("reader-progress-reference")
        a.runOnUiThread{findButton(a.window.decorView,"阅读进度")!!.performClick()}
        instrumentation.waitForIdleSync()
        assertTrue(findButton(a.window.decorView,"问伴读")!!.isShown)
        assertFalse(findButton(a.window.decorView,"上一页")!!.isShown)
    }

    fun testReadingSettingsPersistAndPaintTheWholeNightReader() = withReadingBook { a,r,store ->
        a.runOnUiThread{r.move(3)};SystemClock.sleep(350)
        val anchor=capture(r).getJSONObject("from")
        var dialog:android.app.AlertDialog?=null
        val method=MainActivity::class.java.getDeclaredMethod("readingSettings").apply{isAccessible=true}
        a.runOnUiThread{dialog=method.invoke(a) as android.app.AlertDialog};instrumentation.waitForIdleSync()
        screenshot("immersive-settings")
        a.runOnUiThread{
            findButton(dialog!!.window!!.decorView,"夜间")!!.performClick()
            findButton(dialog!!.window!!.decorView,"系统黑体")!!.performClick()
            findButton(dialog!!.window!!.decorView,"宽松")!!.performClick()
            dialog!!.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick()
        };SystemClock.sleep(1000);instrumentation.waitForIdleSync()
        val saved=ReadingPreferences.from(store.config())
        assertEquals("night",saved.theme);assertEquals("sans",saved.fontFamily);assertEquals(2.1,saved.lineHeight)
        val after=capture(r)
        assertTrue(Rules.pageContains(obj("from" to after.getJSONObject("from"),"to" to after.getJSONObject("to")),anchor))
        // Native footer and WebView both follow the selected theme.
        assertEquals("rgb(34, 40, 49)",org.json.JSONTokener(js(r,"getComputedStyle(document.body).backgroundColor")).nextValue())
        screenshot("immersive-night-reader")
        a.runOnUiThread{a.shelf();a.read("book:immersive-test")};SystemClock.sleep(700)
        assertEquals("night",ReadingPreferences.from(store.config()).theme)
        assertEquals("rgb(34, 40, 49)",org.json.JSONTokener(js(findReader(a.window.decorView)!!,"getComputedStyle(document.body).backgroundColor")).nextValue())
    }
    fun testRapidTypographyChangesKeepOriginalAnchor() = withReadingBook { a,r,_ ->
        a.runOnUiThread{r.move(8)};SystemClock.sleep(350)
        val anchor=capture(r).getJSONObject("from")
        a.runOnUiThread{
            r.applyPreferences(ReadingPreferences(fontSize=32,fontFamily="sans"))
            r.applyPreferences(ReadingPreferences(fontSize=16,fontFamily="serif",margin=32))
            r.applyPreferences(ReadingPreferences(fontSize=24,fontFamily="serif",margin=16,lineHeight=2.1))
        };SystemClock.sleep(1000)
        val after=capture(r)
        assertTrue("Rapid changes lost the reading position",Rules.pageContains(obj("from" to after.getJSONObject("from"),"to" to after.getJSONObject("to")),anchor))
        assertEquals("24px",org.json.JSONTokener(js(r,"getComputedStyle(book).fontSize")).nextValue())
    }
    fun testRapidPageCommandsKeepCommittedTarget() = withReadingBook { _,r,_ ->
        js(r,"go(0,false);for(let i=0;i<5;i++)move(1)")
        SystemClock.sleep(350)
        assertEquals("Every rapid command must advance its target",5,capture(r).getInt("page"))
        assertEquals("0",js(r,"offset()%width()"))
        js(r,"move(1);go(8,false)")
        SystemClock.sleep(350)
        assertEquals("A progress jump must cancel the old animation","true",js(r,"offset()===8*width()"))
    }
    fun testSecondFingerAndCancellationFinishOnWholePages() = withReadingBook { _,r,_ ->
        js(r,"""
            go(0,false);
            window.readerTestTouch=(type,x,count=1)=>{
                const event=new Event(type,{bubbles:true,cancelable:true});
                const point={clientX:x,clientY:100};
                Object.defineProperties(event,{
                    touches:{value:Array.from({length:count},()=>point)},
                    changedTouches:{value:[point]}
                });
                book.dispatchEvent(event);
            };
            readerTestTouch('touchstart',250);
            readerTestTouch('touchmove',180);
            readerTestTouch('touchstart',180,2);
            readerTestTouch('touchend',180,0);
        """.trimIndent())
        SystemClock.sleep(350)
        assertEquals("Second finger must not strand the drag","0",js(r,"offset()%width()"))
        js(r,"readerTestTouch('touchstart',250);readerTestTouch('touchmove',180);readerTestTouch('touchcancel',180,0)")
        SystemClock.sleep(350)
        assertEquals("Cancelled gesture must restore its starting page","0",js(r,"offset()"))
        js(r,"delete window.readerTestTouch")
    }
    fun testColorOnlyChangeDoesNotStrandAnAnimatingPage() = withReadingBook { a,r,_ ->
        a.runOnUiThread{r.move(3)};SystemClock.sleep(40)
        a.runOnUiThread{r.applyPreferences(ReadingPreferences(theme="night"))};SystemClock.sleep(350)
        assertEquals("Theme refresh must finish on a whole page","0",js(r,"offset()%width()"))
        assertEquals(3,capture(r).getInt("page"))
    }
    fun testColdCitationJumpWaitsForRealFontPagination() = withReadingBook { a,_,store ->
        val id="book:queued-jump";val b=sample(id).put("analysisPaused",true)
        store.update(id){o->b.keys().forEach{o.put(it,b.get(it))}}
        try {
            val anchor=obj("segment" to "s40","offset" to 20)
            a.runOnUiThread{a.read(id,anchor)};instrumentation.waitForIdleSync()
            val r=findReader(a.window.decorView)!!
            for(i in 0..200){if(r.ready)break;SystemClock.sleep(100)}
            val page=capture(r)
            assertTrue("A cold citation jump must not be replaced by the saved start position",Rules.pageContains(obj("from" to page.getJSONObject("from"),"to" to page.getJSONObject("to")),anchor))
        } finally {a.runOnUiThread{a.shelf()};store.delete(id)}
    }
    fun testReaderWindowChoicesPersistAndBrightnessDoesNotLeakToShelf() = withReadingBook { a,_,store ->
        fun all(v:View):List<View> = listOf(v)+if(v is ViewGroup)(0 until v.childCount).flatMap{all(v.getChildAt(it))} else emptyList()
        var dialog:android.app.AlertDialog?=null
        val method=MainActivity::class.java.getDeclaredMethod("readingSettings").apply{isAccessible=true}
        a.runOnUiThread{dialog=method.invoke(a) as android.app.AlertDialog};instrumentation.waitForIdleSync()
        val controls=all(dialog!!.window!!.decorView)
        a.runOnUiThread{
            controls.filterIsInstance<android.widget.CheckBox>().first().isChecked=false
            controls.filterIsInstance<android.widget.Switch>().first().isChecked=false
            dialog!!.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick()
        };SystemClock.sleep(600)
        assertTrue("Manual reader brightness must be applied",a.window.attributes.screenBrightness>0)
        assertEquals(0,a.window.decorView.systemUiVisibility and View.SYSTEM_UI_FLAG_FULLSCREEN)
        assertFalse(ReadingPreferences.from(store.config()).fullscreen)
        a.runOnUiThread{a.shelf()};instrumentation.waitForIdleSync()
        assertEquals("Leaving the reader must restore system brightness",-1f,a.window.attributes.screenBrightness)
        a.runOnUiThread{a.read("book:immersive-test")};SystemClock.sleep(600)
        assertTrue(a.window.attributes.screenBrightness>0)
        assertEquals(0,a.window.decorView.systemUiVisibility and View.SYSTEM_UI_FLAG_FULLSCREEN)
    }
    fun testRealTapAndLongPressHaveDifferentReaderActions() = withReadingBook { a,r,_ ->
        val location=IntArray(2);a.runOnUiThread{r.getLocationOnScreen(location)};instrumentation.waitForIdleSync()
        fun tap(x:Float,y:Float,hold:Long=60){
            val now=SystemClock.uptimeMillis()
            instrumentation.sendPointerSync(android.view.MotionEvent.obtain(now,now,android.view.MotionEvent.ACTION_DOWN,x,y,0))
            SystemClock.sleep(hold)
            instrumentation.sendPointerSync(android.view.MotionEvent.obtain(now,SystemClock.uptimeMillis(),android.view.MotionEvent.ACTION_UP,x,y,0))
            SystemClock.sleep(350);instrumentation.waitForIdleSync()
        }
        val y=location[1]+r.height*.3f
        fun drag(from:Float,to:Float) {
            val now=SystemClock.uptimeMillis()
            instrumentation.sendPointerSync(android.view.MotionEvent.obtain(now,now,android.view.MotionEvent.ACTION_DOWN,location[0]+r.width*from,y,0))
            for(i in 1..6){SystemClock.sleep(20);instrumentation.sendPointerSync(android.view.MotionEvent.obtain(now,SystemClock.uptimeMillis(),android.view.MotionEvent.ACTION_MOVE,location[0]+r.width*(from+(to-from)*i/6),y,0))}
            instrumentation.sendPointerSync(android.view.MotionEvent.obtain(now,SystemClock.uptimeMillis(),android.view.MotionEvent.ACTION_UP,location[0]+r.width*to,y,0))
            SystemClock.sleep(350)
        }
        drag(.85f,.15f)
        assertEquals("Swipe advances one whole page",1,capture(r).getInt("page"))
        assertEquals("0",js(r,"offset()%width()"))
        drag(.5f,.47f)
        assertEquals("Tiny drag snaps back",1,capture(r).getInt("page"))
        drag(.15f,.85f)
        assertEquals(0,capture(r).getInt("page"))
        tap(location[0]+r.width*.88f,y)
        assertEquals("Right tap turns one page",1,capture(r).getInt("page"))
        tap(location[0]+r.width*.12f,y)
        assertEquals("Left tap turns back",0,capture(r).getInt("page"))
        tap(location[0]+r.width*.5f,y,600)
        assertEquals("Long press must not turn pages",0,capture(r).getInt("page"))
        assertFalse("Long press must not open the menu",findButton(a.window.decorView,"问伴读")!!.isShown)
        js(r,"getSelection().removeAllRanges()")
        a.runOnUiThread{a.read("book:immersive-test")};SystemClock.sleep(350)
        tap(location[0]+r.width*.5f,location[1]+r.height*.85f)
        assertTrue("Center tap opens the menu",findButton(a.window.decorView,"问伴读")!!.isShown)
    }
    private fun readerSwipe(r:ReaderView,dxCss:Float,dyCss:Float=0f,duration:Long=240) {
        val location=IntArray(2);activity.runOnUiThread{r.getLocationOnScreen(location)};instrumentation.waitForIdleSync()
        val scale=r.width/js(r,"width()").toFloat()
        js(r,"document.addEventListener('touchstart',e=>window.swipeTrace={time:performance.now(),stamp:e.timeStamp,x:e.touches[0].clientX},{once:true});document.addEventListener('touchend',e=>Object.assign(window.swipeTrace,{elapsed:performance.now()-swipeTrace.time,eventElapsed:e.timeStamp-swipeTrace.stamp,dx:e.changedTouches[0].clientX-swipeTrace.x}),{once:true})")
        val x=location[0]+r.width*.6f;val y=location[1]+r.height*.65f
        val now=SystemClock.uptimeMillis()
        // Avoid sendPointerSync's per-event waits stretching a 40ms flick to ~150ms.
        fun inject(event:android.view.MotionEvent){event.source=android.view.InputDevice.SOURCE_TOUCHSCREEN;assertTrue(instrumentation.uiAutomation.injectInputEvent(event,false));event.recycle()}
        inject(android.view.MotionEvent.obtain(now,now,android.view.MotionEvent.ACTION_DOWN,x,y,0))
        for(i in 1..4){
            SystemClock.sleep(duration/4)
            inject(android.view.MotionEvent.obtain(now,now+duration*i/4,android.view.MotionEvent.ACTION_MOVE,x+dxCss*scale*i/4,y+dyCss*scale*i/4,0))
        }
        inject(android.view.MotionEvent.obtain(now,now+duration,android.view.MotionEvent.ACTION_UP,x+dxCss*scale,y+dyCss*scale,0))
        SystemClock.sleep(350);instrumentation.waitForIdleSync()
    }
    fun testShortSwipesAndQuickFlicksTurnExactlyOnePage() = withReadingBook { a,r,_ ->
        readerSwipe(r,-40f)
        assertEquals("A short deliberate left swipe should turn a page: "+js(r,"JSON.stringify(window.swipeTrace)"),1,capture(r).getInt("page"))
        assertEquals("0",js(r,"offset()%width()"))
        readerSwipe(r,40f)
        assertEquals(0,capture(r).getInt("page"))
        readerSwipe(r,-24f,duration=40)
        assertEquals("A quick short flick should turn a page: "+js(r,"JSON.stringify(swipeTrace)"),1,capture(r).getInt("page"))
        readerSwipe(r,24f,duration=40)
        assertEquals("A right flick should return: "+js(r,"JSON.stringify(swipeTrace)"),0,capture(r).getInt("page"))
        readerSwipe(r,40f)
        assertEquals("Cannot turn before the beginning",0,capture(r).getInt("page"))
        a.runOnUiThread{r.progress(1f)};SystemClock.sleep(350)
        val last=capture(r).getInt("page")
        val edgeBefore=js(r,"JSON.stringify({page,pages,x:offset(),w:width(),max:maxOffset(),scroll:book.scrollWidth,inner:innerWidth,visual:visualViewport.width,scale:visualViewport.scale})")
        readerSwipe(r,-40f)
        assertEquals("Last-page swipe: "+edgeBefore+" -> "+js(r,"JSON.stringify({page,pages,x:offset(),w:width(),max:maxOffset(),scroll:book.scrollWidth})"),last,capture(r).getInt("page"))
        assertEquals("0",js(r,"offset()%width()"))
    }
    fun testTinyAndVerticalReaderGesturesDoNotTurnPages() = withReadingBook { a,r,_ ->
        a.runOnUiThread{r.move(2)};SystemClock.sleep(350)
        readerSwipe(r,-12f)
        assertEquals("Slow small movement is not a page turn",2,capture(r).getInt("page"))
        readerSwipe(r,-9f,duration=40)
        assertEquals("Fast finger jitter is not a flick",2,capture(r).getInt("page"))
        readerSwipe(r,3f,70f)
        assertEquals("Vertical gestures should not turn pages",2,capture(r).getInt("page"))
        assertEquals("0",js(r,"offset()%width()"))
        assertFalse(findButton(a.window.decorView,"问伴读")!!.isShown)
    }
    private fun sample(id: String): JSONObject {
        val store=Store.get(instrumentation.targetContext);store.delete(id);val dir=store.folder(id);dir.mkdirs()
        val epub=File(dir,"test.epub")
        val entries=mapOf("META-INF/container.xml" to "<container><rootfiles><rootfile full-path='b.opf'/></rootfiles></container>",
            "b.opf" to "<package><metadata><title>分页验证书</title></metadata><manifest><item id='c' href='c.xhtml'/></manifest><spine><itemref idref='c'/></spine></package>",
            "c.xhtml" to "<html><body>"+(0..60).joinToString("") {i->"<p id='p$i'>第${i}段：真实排版用于验证前后各两页。"+"中文阅读与 English text 需要稳定的文字位置。".repeat(12)+"</p>"}+"<img src='fig.png'/></body></html>")
        ZipOutputStream(epub.outputStream()).use {z->entries.forEach{(n,t)->z.putNextEntry(ZipEntry(n));z.write(t.toByteArray());z.closeEntry()};z.putNextEntry(ZipEntry("fig.png"));z.write(android.util.Base64.decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+jCKkAAAAASUVORK5CYII=",android.util.Base64.DEFAULT));z.closeEntry()}
        return Epub.parse(epub,File(dir,"content")).put("id",id)
    }
    private fun findReader(v: View): ReaderView? { if(v is ReaderView)return v;if(v is ViewGroup)for(i in 0 until v.childCount)findReader(v.getChildAt(i))?.let{return it};return null }
    private fun findButton(v: View,text: String): android.widget.Button? {if(v is android.widget.Button && (v.text.toString().contains(text) || v.contentDescription?.toString()==text))return v;if(v is ViewGroup)for(i in 0 until v.childCount)findButton(v.getChildAt(i),text)?.let{return it};return null}
    private fun findText(v: View,text: String): android.widget.TextView? {if(v is android.widget.TextView && v.text.toString().contains(text))return v;if(v is ViewGroup)for(i in 0 until v.childCount)findText(v.getChildAt(i),text)?.let{return it};return null}
    private fun findInput(v: View): android.widget.EditText? {if(v is android.widget.EditText)return v;if(v is ViewGroup)for(i in 0 until v.childCount)findInput(v.getChildAt(i))?.let{return it};return null}
    private fun texts(v: View): List<String> {val out=mutableListOf<String>();if(v is android.widget.TextView)out.add(v.text.toString());if(v is ViewGroup)for(i in 0 until v.childCount)out.addAll(texts(v.getChildAt(i)));return out}
    private fun screenshot(name: String) {
        SystemClock.sleep(500)
        val bitmap=instrumentation.uiAutomation.takeScreenshot()
        File(instrumentation.targetContext.filesDir,"$name.png").outputStream().use {bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)}
        if(name=="reader") {
            var dark=0
            for(y in bitmap.height/4 until bitmap.height*2/3 step 6)for(x in bitmap.width/10 until bitmap.width*9/10 step 6) {
                val c=bitmap.getPixel(x,y);if(android.graphics.Color.red(c)<150 && android.graphics.Color.green(c)<150 && android.graphics.Color.blue(c)<150)dark++
            }
            assertTrue("Reader body is visually blank ($dark dark samples)",dark>30)
        }
        bitmap.recycle()
    }
    fun testImportAndThreeEntryScreensWithoutProvider() {
        val store=Store.get(instrumentation.targetContext);sample("book:import-source")
        val source=File(store.folder("book:import-source"),"test.epub")
        val before=store.books().map{it.getString("id")}.toSet()
        val a=activity
        val method=MainActivity::class.java.getDeclaredMethod("onActivityResult",Int::class.javaPrimitiveType,Int::class.javaPrimitiveType,android.content.Intent::class.java).apply {isAccessible=true}
        a.runOnUiThread {method.invoke(a,10,android.app.Activity.RESULT_OK,android.content.Intent().setData(android.net.Uri.fromFile(source)))}
        var imported: JSONObject?=null
        for(i in 0..100){imported=store.books().firstOrNull {it.getString("id") !in before};if(imported!=null)break;SystemClock.sleep(100)}
        val id=imported?.getString("id")?:throw AssertionError("Document result did not import")
        SystemClock.sleep(7500)
        a.runOnUiThread{a.shelf()};instrumentation.waitForIdleSync();screenshot("shelf")
        a.runOnUiThread{findButton(a.window.decorView,"本书空间")!!.performClick()};instrumentation.waitForIdleSync();screenshot("book-lecture")
        assertEquals("全书讲解 must open its own page, not a chat",0,store.read(id).getJSONArray("conversations").length())
        assertTrue("Book space must offer an entry to discuss",findButton(a.window.decorView,"讨论")!=null)
        a.runOnUiThread{findButton(a.window.decorView,"讨论")!!.performClick()};instrumentation.waitForIdleSync();screenshot("book-chat")
        val bookScopes=store.read(id).getJSONObject("scopes")
        assertTrue(bookScopes.has("book"));assertEquals(1,store.read(id).getJSONArray("conversations").length())
        a.runOnUiThread{a.onBackPressed();a.read(id)};instrumentation.waitForIdleSync()
        for(i in 0..100){if(findReader(a.window.decorView)?.ready==true)break;SystemClock.sleep(100)}
        val debugLatch=CountDownLatch(1)
        a.runOnUiThread{findReader(a.window.decorView)?.evaluateJavascript("JSON.stringify({x:scrollX,y:scrollY,h:innerHeight,w:innerWidth,first:document.querySelector('.source').getBoundingClientRect().toJSON(),body:document.body.innerText.slice(0,200),color:getComputedStyle(document.querySelector('.source')).color,book:document.getElementById('book').getBoundingClientRect().toJSON()})"){value->File(instrumentation.targetContext.filesDir,"reader-metrics.json").writeText(value);debugLatch.countDown()}}
        debugLatch.await(10,TimeUnit.SECONDS)
        screenshot("reader")
        a.runOnUiThread{findButton(a.window.decorView,"问伴读")!!.performClick()};instrumentation.waitForIdleSync();SystemClock.sleep(100)
        assertTrue(store.read(id).getJSONObject("scopes").keys().asSequence().any{it.startsWith("page:")});screenshot("page-chat")
        val tocMethod=MainActivity::class.java.getDeclaredMethod("toc",String::class.java).apply {isAccessible=true}
        var chapterDialog:android.app.AlertDialog?=null
        a.runOnUiThread{a.onBackPressed();chapterDialog=tocMethod.invoke(a,id) as android.app.AlertDialog};instrumentation.waitForIdleSync()
        // Chapter rows are now recycled by ListView and attach during the next layout.
        a.runOnUiThread{findButton(chapterDialog!!.window!!.decorView,"与伴读讨论")!!.performClick()};instrumentation.waitForIdleSync()
        assertTrue(store.read(id).getJSONObject("scopes").has("chapter:c0"))
        screenshot("chapter-chat")
        assertEquals(0,store.read(id).getJSONArray("notes").length());assertEquals(0,store.read(id).optInt("memoryVersion"))
        assertFalse(store.read(id).optBoolean("analysisComplete"))
        a.runOnUiThread{a.shelf()};store.delete(id);store.delete("book:import-source")
    }
    private fun capture(reader: ReaderView): JSONObject {
        // The first page report may be followed by a window-inset resize. Wait for an actual
        // settled capture, not just the earlier ready flag; a permanently blank book still fails.
        val deadline=SystemClock.uptimeMillis()+10000
        while(SystemClock.uptimeMillis()<deadline){
            var result:JSONObject?=null;val latch=CountDownLatch(1)
            activity.runOnUiThread{reader.capture{result=it;latch.countDown()}}
            assertTrue("capture timed out",latch.await(10,TimeUnit.SECONDS))
            if(result!=null)return result!!
            SystemClock.sleep(50)
        }
        throw AssertionError("No actual page after layout settled")
    }
    fun testActualPagesAndReflow() {
        val id="book:pagination-test";val b=sample(id);val store=Store.get(instrumentation.targetContext)
        store.update(id){o->b.keys().forEach{o.put(it,b.get(it))}}
        val a=activity
        a.runOnUiThread { a.read(id) }
        instrumentation.waitForIdleSync()
        var reader: ReaderView?=null
        for(i in 0..100){a.runOnUiThread{reader=findReader(a.window.decorView)};instrumentation.waitForIdleSync();if(reader?.ready==true)break;SystemClock.sleep(100)}
        val r=reader?:throw AssertionError("Reader missing")
        val first=capture(r)
        val imageLatch=CountDownLatch(1);var imagesLoaded=false
        a.runOnUiThread{r.evaluateJavascript("document.images.length>0 && Array.from(document.images).every(i=>i.complete&&i.naturalWidth>0)"){value->imagesLoaded=value=="true";imageLatch.countDown()}}
        assertTrue(imageLatch.await(10,TimeUnit.SECONDS));assertTrue("Local EPUB bitmap did not load",imagesLoaded)
        assertEquals("One page must be one visible viewport",first.getInt("viewportWidth"),first.getInt("pageWidth"))
        assertTrue(first.getInt("pages")>5)
        assertEquals(0,first.getInt("page"))
        assertEquals(3,first.getJSONArray("window").length())
        assertTrue(first.getJSONArray("current").length()>0)
        first.getJSONArray("current").objects().forEach{piece->
            val source=b.getJSONArray("segments").objects().first{it.getString("id")==piece.getString("id")}.getString("text")
            assertEquals(source.substring(piece.getInt("start"),piece.getInt("end")),piece.getString("text"))
        }
        a.runOnUiThread{r.move(3)};instrumentation.waitForIdleSync();val middle=capture(r)
        assertEquals(5,middle.getJSONArray("window").length())
        val position=middle.getJSONObject("from")
        a.runOnUiThread{r.font(30)};SystemClock.sleep(1000);instrumentation.waitForIdleSync()
        a.runOnUiThread{r.jump(position.getString("segment"),position.getInt("offset"))};instrumentation.waitForIdleSync()
        val changed=capture(r)
        assertTrue(changed.getInt("pages")>first.getInt("pages"))
        val scope=obj("from" to changed.getJSONObject("from"),"to" to changed.getJSONObject("to"))
        assertTrue("Locator lost after font reflow",Rules.pageContains(scope,position))
        a.runOnUiThread{r.move(99999)};instrumentation.waitForIdleSync();val last=capture(r)
        assertEquals(last.getInt("pages")-1,last.getInt("page"))
        assertEquals(3,last.getJSONArray("window").length())
        a.runOnUiThread {a.shelf()}
        store.delete(id)
    }
    fun testLargeChineseBookLoadsAndPaginates() {
        val id="book:large-render-test";val real=(instrumentation as android.test.InstrumentationTestRunner).arguments.getString("realBookPath")
        val b=if(real==null)sample(id) else {
            Store.get(instrumentation.targetContext).delete(id)
            Epub.parse(File(real),File(Store.get(instrumentation.targetContext).folder(id),"content")).put("id",id)
        }
        b.put("analysisPaused",true)
        val segments=org.json.JSONArray()
        for(i in 0 until 2700){val text="第${i}段："+"中文阅读验证真实书籍加载。".repeat(8);segments.put(obj("id" to "s$i","text" to text,"html" to "<p>$text</p>"))}
        if(real==null)b.put("segments",segments)
        val store=Store.get(instrumentation.targetContext)
        store.update(id){o->b.keys().forEach{o.put(it,b.get(it))}}
        val a=activity
        try {
            a.runOnUiThread{a.read(id)};instrumentation.waitForIdleSync()
            var r:ReaderView?=null
            for(i in 0..200){a.runOnUiThread{r=findReader(a.window.decorView)};instrumentation.waitForIdleSync();if(r?.ready==true)break;SystemClock.sleep(100)}
            val debugLatch=CountDownLatch(1);var debug="no JS response"
            if(r?.ready!=true){a.runOnUiThread{r?.evaluateJavascript("JSON.stringify({length:document.documentElement.outerHTML.length,report:typeof report,state:document.readyState,images:document.images.length,pending:Array.from(document.images).filter(i=>!i.complete).length})"){debug=it;debugLatch.countDown()}};debugLatch.await(5,TimeUnit.SECONDS)}
            assertTrue("Large publication stayed blank: $debug",r?.ready==true)
            val page=capture(r!!)
            assertTrue(page.getJSONArray("current").length()>0)
            assertTrue(page.getInt("pages")>50)
            screenshot("large-chinese-reader")
        } finally {a.runOnUiThread{a.shelf()};store.delete(id)}
    }
    fun testStoreIsolationAndPersistence() {
        val store=Store.get(instrumentation.targetContext)
        val first=sample("book:isolation-a");val second=sample("book:isolation-b")
        for(b in listOf(first,second))store.update(b.getString("id")){o->b.keys().forEach{o.put(it,b.get(it))}}
        store.update("book:isolation-a"){it.put("memory","第一本的理解").put("memoryVersion",1)}
        assertEquals("",store.read("book:isolation-b").optString("memory"))
        assertEquals("第一本的理解",store.read("book:isolation-a").optString("memory"))
        store.delete("book:isolation-a");assertTrue(store.read("book:isolation-b").has("id"));store.delete("book:isolation-b")
    }
    fun testLargeBookAndLateCallbackAfterDeletion() {
        val store=Store.get(instrumentation.targetContext);val b=sample("book:large-test")
        b.getJSONArray("segments").getJSONObject(0).put("text","大书正文".repeat(700000))
        store.update("book:large-test"){o->b.keys().forEach{o.put(it,b.get(it))}}
        assertEquals(2800000,store.read("book:large-test").getJSONArray("segments").getJSONObject(0).getString("text").length)
        store.update("book:large-test"){it.put("status","持久化测试")}
        assertEquals("持久化测试",store.read("book:large-test").getString("status"))
        store.delete("book:large-test")
        store.update("book:large-test"){if(it.has("id"))it.put("status","延迟网络回调")}
        store.update("book:large-test"){it.put("status","延迟分析进度")}
        assertFalse(store.read("book:large-test").has("id"))
        assertFalse(store.folder("book:large-test").exists())
    }
    private fun fixtureConfig(store: Store,action: ()->Unit) {
        val previous=store.config()
        instrumentation.targetContext.getSystemService(android.app.job.JobScheduler::class.java).cancel(1001)
        store.update("config"){it.put("baseUrl","https://fixture.invalid/v1").put("model","deterministic-test-only").put("encryptedKey",KeyVault.encrypt("test-only-key")).put("budget",1000000)}
        try {action()} finally {store.update("config"){o->o.keys().asSequence().toList().forEach{o.remove(it)};previous.keys().forEach{o.put(it,previous.get(it))}}}
    }
    fun testAiActionsAndMemoryConfirmationWithProtocolFixture() {
        val store=Store.get(instrumentation.targetContext);val id="book:protocol-test";val b=sample(id).put("analysisPaused",true).put("memory","已确认的初始记忆").put("memoryVersion",1)
        store.update(id){o->b.keys().forEach{o.put(it,b.get(it))}}
        try {fixtureConfig(store) {
            val quote=b.getJSONArray("segments").getJSONObject(0).getString("text").take(16)
            val response=obj("answer" to "协议测试夹具回答，原文写的是「$quote」，这不是真实云端模型输出。","citations" to org.json.JSONArray().put(obj("id" to "s0","quote" to quote)).put(obj("id" to "s999999","quote" to "伪造")),"note" to obj("text" to "测试整理笔记","sources" to org.json.JSONArray().put("s0")),"memoryProposal" to obj("content" to "用户接受后的记忆","reason" to "协议夹具测试改动"),"preference" to obj("verbosity" to "简短"))
            val engine=AiEngine(store){_,_,delta->val raw=response.toString();delta(raw.take(raw.length/2));delta(raw.drop(raw.length/2));raw}
            val scope=obj("id" to "chapter:test","type" to "chapter","title" to "协议测试章节","start" to 0,"end" to 2)
            val conv=engine.conversation(id,scope)
            engine.reply(id,"chapter:test",conv,"记录一下",false){}
            var saved=store.read(id)
            assertEquals(1,saved.getJSONArray("notes").length())
            assertEquals("已确认的初始记忆",saved.getString("memory"))
            val message=AiEngine.findConversation(saved,conv).getJSONArray("messages").objects().last()
            assertTrue(message.getBoolean("complete"));assertEquals(1,message.getJSONArray("citations").length())
            val a=activity
            val chatMethod=MainActivity::class.java.getDeclaredMethod("chat",String::class.java,String::class.java,String::class.java,Boolean::class.javaPrimitiveType).apply {isAccessible=true}
            a.runOnUiThread{chatMethod.invoke(a,id,"chapter:test",conv,false)};instrumentation.waitForIdleSync()
            // The answer carries the source as an inline link; there is no separate list of quotes below it.
            val body=findText(a.window.decorView,quote)
            assertNotNull("The answer must quote the original inline",body)
            assertTrue("No separate quote list may sit below the answer",findButton(a.window.decorView,"原文 ·")==null)
            val span=(body!!.text as android.text.Spanned).getSpans(0,body.text.length,android.text.style.ClickableSpan::class.java).first()
            a.runOnUiThread{findInput(a.window.decorView)!!.setText("未发送的草稿");span.onClick(body)};instrumentation.waitForIdleSync()
            // The citation previews the paragraph in place; only its button moves to the book.
            assertNull("A citation must not jump to the book by itself",findReader(a.window.decorView))
            val jump=instrumentation.uiAutomation.rootInActiveWindow.findAccessibilityNodeInfosByText("去原文阅读").firstOrNull()
            assertNotNull("A citation must preview the original paragraph",jump)
            assertTrue(jump!!.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK));instrumentation.waitForIdleSync()
            for(i in 0..100){if(findReader(a.window.decorView)?.ready==true)break;SystemClock.sleep(100)}
            val located=capture(findReader(a.window.decorView)!!)
            assertTrue(located.getJSONArray("current").objects().any{it.getString("id")=="s0"})
            a.runOnUiThread{a.onBackPressed()};instrumentation.waitForIdleSync()
            assertEquals("未发送的草稿",findInput(a.window.decorView)!!.text.toString())
            assertEquals("简短",store.config().getJSONObject("autoPreference").getString("verbosity"))
            assertEquals("Ordinary answers do not create memory proposals",0,saved.getJSONArray("proposals").length())
            engine.reply(id,"chapter:test",conv,"请再次提出改动",false){}
            assertEquals("Note actions require an explicit recording request",1,store.read(id).getJSONArray("notes").length())
            val fresh=engine.conversation(id,scope,true)
            assertTrue(fresh!=conv);assertEquals(0,AiEngine.findConversation(store.read(id),fresh).getJSONArray("messages").length())
            val cancelEngine=AiEngine(store){_,_,delta->delta("{\"answer\":\"中断");AiTasks.stop("$id:$fresh");response.toString()}
            try {cancelEngine.reply(id,"chapter:test",fresh,"中断测试",false){};fail("Cancellation must not commit actions")}catch(_:java.util.concurrent.CancellationException){}
            saved=store.read(id)
            assertEquals(1,saved.getJSONArray("notes").length())
            assertFalse(AiEngine.findConversation(saved,fresh).getJSONArray("messages").objects().last().getBoolean("complete"))
            assertEquals(1,saved.getInt("memoryVersion"))
        }} finally {store.delete(id)}
    }
    fun testAndroidNullFramesAndOptionalActions() {
        val lines=sequenceOf("data: {\"choices\":[{\"delta\":{\"content\":null,\"reasoning_content\":\"思考\"}}]}","",
            "data: {\"choices\":[{\"delta\":{\"content\":\"正文\"},\"finish_reason\":\"stop\"}]}","")
        assertEquals("正文",StreamDecoder.decode(lines))
        val parsed=Rules.parse("{\"answer\":\"正文\",\"explanationUpdate\":null,\"note\":{\"text\":null}}")
        assertEquals("",parsed.optString("explanationUpdate"))
        assertEquals("",parsed.getJSONObject("note").optString("text"))
    }
    fun testInvalidAnswerWithRetrieveNeverCommits() {
        val store=Store.get(instrumentation.targetContext);val id="book:invalid-answer-test";val b=sample(id).put("analysisPaused",true)
        store.update(id){o->b.keys().forEach{o.put(it,b.get(it))}}
        try {fixtureConfig(store) {
            for(value in listOf("123","{}","[]","\"null\"")) {
                val engine=AiEngine(store){_,_,_->"{\"answer\":$value,\"retrieve\":[\"unknown\"]}"}
                val scope=obj("id" to "book","type" to "book","title" to "全书")
                val conv=engine.conversation(id,scope,true)
                try {engine.reply(id,"book",conv,"",false){};fail("Invalid answer was accepted: $value")}catch(_:IllegalArgumentException){}
                val saved=store.read(id)
                assertFalse(AiEngine.findConversation(saved,conv).getJSONArray("messages").objects().last().optBoolean("complete"))
                assertTrue(saved.getJSONObject("scopes").getJSONObject("book").optString("explanation").isBlank())
            }
        }} finally {store.delete(id)}
    }
    fun testWholeBookReplyIncludesActualTextBeforeAnalysis() {
        val store=Store.get(instrumentation.targetContext);val id="book:whole-context-test";val b=sample(id).put("analysisPaused",true)
        store.update(id){o->b.keys().forEach{o.put(it,b.get(it))}}
        try {fixtureConfig(store) {
            val engine=AiEngine(store){_,input,_->
                val ctx=JSONObject(input);val sources=ctx.getJSONArray("sources")
                assertTrue("Whole book must send actual EPUB text",sources.length()>0)
                if(ctx.has("analysisComplete"))assertFalse(ctx.getBoolean("analysisComplete"))
                assertTrue(sources.objects().all {piece-> b.getJSONArray("segments").objects().any {it.getString("id")==piece.getString("id") && it.getString("text").contains(piece.getString("text"))} })
                val first=sources.getJSONObject(0)
                obj("answer" to "夹具讲解","citations" to org.json.JSONArray().put(obj("id" to first.getString("id"),"quote" to first.getString("text").take(8))),"explanationUpdate" to JSONObject.NULL,"note" to obj("text" to JSONObject.NULL)).toString()
            }
            val scope=obj("id" to "book","type" to "book","title" to "全书")
            val conv=engine.conversation(id,scope);engine.reply(id,"book",conv,"",false){}
            val saved=store.read(id)
            assertTrue("The book scope must not keep its own explanation: the lecture document is the book's explanation",saved.getJSONObject("scopes").getJSONObject("book").optString("explanation").isBlank())
            assertEquals("夹具讲解",AiEngine.findConversation(saved,conv).getJSONArray("messages").objects().last().getString("text"))
            assertEquals(0,saved.getJSONArray("notes").length())
            assertFalse(AiEngine.findConversation(saved,conv).getJSONArray("messages").objects().last().has("actionWarning"))
        }} finally {store.delete(id)}
    }
    /** "新开对话" must open an empty round; the previous round stays reachable from history only. */
    fun testNewWholeBookConversationStartsEmptyAndKeepsOldOneInHistory() {
        val store=Store.get(instrumentation.targetContext);val id="book:fresh-conversation-test";store.delete(id)
        val b=sample(id).put("analysisPaused",true).put("lectureDoc","已保存的全书讲解：家庭关系塑造自我认知。").put("lectureDocVersion",2)
        store.update(id){o->b.keys().forEach{o.put(it,b.get(it))}}
        try {fixtureConfig(store) {
            val engine=AiEngine(store){_,_,_->obj("answer" to "旧对话里的回答：全书围绕家庭与自我展开。").toString()}
            val scope=obj("id" to "book","type" to "book","title" to "全书 · 分页验证书","start" to 0,"end" to 1)
            val first=engine.conversation(id,scope,true)
            engine.reply(id,"book",first,"讲讲全书",false){}
            val a=activity
            val openScope=MainActivity::class.java.getDeclaredMethod("openScope",String::class.java,JSONObject::class.java,Boolean::class.javaPrimitiveType).apply{isAccessible=true}
            a.runOnUiThread{openScope.invoke(a,id,scope,true)};instrumentation.waitForIdleSync();screenshot("book-chat-fresh")
            val saved=store.read(id)
            val second=saved.getJSONArray("conversations").objects().last().getString("id")
            assertTrue("新开对话 must be a different conversation",first!=second)
            assertEquals(2,saved.getJSONArray("conversations").length())
            assertEquals(0,AiEngine.findConversation(saved,second).getJSONArray("messages").length())
            val rendered=texts(a.window.decorView)
            assertFalse("A new conversation must not carry the previous one's answer",rendered.any{it.contains("旧对话里的回答")})
            assertFalse("A whole-book chat must not pile up a saved explanation",rendered.any{it.contains("已保存讲解")})
            assertTrue("A new conversation still carries the lecture",rendered.any{it.contains("本书总览")})
        }} finally {store.delete(id)}
    }
    fun testFixedOverviewIsLoadedAndPreservedAcrossConversations() {
        val store=Store.get(instrumentation.targetContext);val id="book:lecture-memory-test"
        val b=sample(id).put("bookOverview",obj("text" to "固定总览：家庭关系塑造自我认知。","at" to 1)).put("analysisPaused",true).put("lectureDoc","已保存的全书讲义：家庭关系塑造自我认知。").put("lectureDocVersion",3)
        store.update(id){o->b.keys().forEach{o.put(it,b.get(it))}}
        try {fixtureConfig(store) {
            var sent=""
            val engine=AiEngine(store){_,input,_->
                sent=input
                obj("answer" to "第五章讲分离与个体化。","lectureUpdate" to obj("mode" to "append","content" to "第五章把全书主题收束到分离与个体化：真正的成长包含分离。","reason" to "对话深入到第五章")).toString()
            }
            val scope=obj("id" to "book","type" to "book","title" to "全书")
            val conv=engine.conversation(id,scope,true)
            engine.reply(id,"book",conv,"讲讲第五章",false){}
            assertTrue("Lecture memory must reach the book prompt",sent.contains("固定总览：家庭关系塑造自我认知。"))
            assertTrue(JSONObject(sent).has("bookOverview"))
            var saved=store.read(id)
            assertEquals("已保存的全书讲义：家庭关系塑造自我认知。",saved.getString("lectureDoc"))
            assertEquals(3,saved.getInt("lectureDocVersion"))
            assertEquals(0,saved.optInt("knowledgeVersion"))
            val next=engine.conversation(id,scope,true)
            engine.reply(id,"book",next,"继续",false){}
            assertTrue("New conversations carry saved knowledge",sent.contains("固定总览：家庭关系塑造自我认知。"))
            assertFalse("Unconfirmed response changes cannot enter knowledge",sent.contains("真正的成长包含分离"))

        }} finally {store.delete(id)}
    }
    fun testRebuiltAnalysisProposesRatherThanOverwritesConfirmedMemory() {
        val store=Store.get(instrumentation.targetContext);val id="book:rebuild-test"
        val b=sample(id).put("analysisComplete",false).put("analysisRebuild",true).put("analysisBaseVersion",2).put("analysisOldMemory","旧版已确认记忆").put("memory","旧版已确认记忆").put("memoryVersion",2)
        store.update(id){o->b.keys().forEach{o.put(it,b.get(it))}}
        try {fixtureConfig(store) {
            val engine=AiEngine(store){_,_,_->"{\"answer\":\"重读正文后的理解 s0\"}"}
            store.update(id){it.put("analysisComplete",true).put("analysisPaused",true);it.getJSONArray("chunkResults").put(obj("index" to 0,"text" to "null"))}
            engine.restartAnalysis(id)
            assertFalse(store.read(id).optBoolean("analysisComplete"));assertEquals("Old analysis cache must be retained but ignored",1,store.read(id).getJSONArray("chunkResults").length())
            engine.analyze(id)
            val saved=store.read(id)
            assertTrue(saved.optBoolean("analysisComplete"))
            assertEquals("旧版已确认记忆",saved.getString("memory"));assertEquals(2,saved.getInt("memoryVersion"))
            assertEquals(0,saved.getJSONArray("proposals").length())
            assertTrue(saved.getString("analysisCache").contains("重读正文"))
            assertEquals("旧版已确认记忆",saved.getString("memory"))

        }} finally {store.delete(id)}
    }
    fun testWholeBookDirectIncludesEveryCharacterAndInlineLinkJumps() {
        val store=Store.get(instrumentation.targetContext);val id="book:direct-inline-test";val b=sample(id).put("analysisPaused",true)
        store.update(id){o->b.keys().forEach{o.put(it,b.get(it))}}
        try {fixtureConfig(store) {
            store.update("config"){it.put("budget","1000000")}
            val first=b.getJSONArray("segments").getJSONObject(0);val quote=first.getString("text").take(16)
            val engine=AiEngine(store){_,input,_->
                val ctx=JSONObject(input)
                assertEquals("direct",ctx.getString("contentMode"))
                assertEquals(b.getJSONArray("segments").objects().joinToString(""){it.getString("text")},ctx.getJSONArray("sources").objects().joinToString(""){it.getString("text")})
                obj("answer" to "作者说[[s0|$quote]]，这是全书夹具回答。非真实AI输出。").toString()
            }
            val scope=obj("id" to "book","type" to "book","title" to "全书")
            val conv=engine.conversation(id,scope);engine.reply(id,"book",conv,"",false){}
            val a=activity
            val method=MainActivity::class.java.getDeclaredMethod("chat",String::class.java,String::class.java,String::class.java,Boolean::class.javaPrimitiveType).apply{isAccessible=true}
            a.runOnUiThread{method.invoke(a,id,"book",conv,false)};instrumentation.waitForIdleSync()
            fun texts(v:View):List<android.widget.TextView> = if(v is android.widget.TextView)listOf(v) else if(v is ViewGroup)(0 until v.childCount).flatMap{texts(v.getChildAt(it))} else emptyList()
            val linked=texts(a.window.decorView).firstOrNull{val t=it.text;t is android.text.Spanned && t.getSpans(0,t.length,android.text.style.ClickableSpan::class.java).isNotEmpty()}
                ?:throw AssertionError("Quoted original must be an inline hyperlink")
            val spans=(linked.text as android.text.Spanned).getSpans(0,linked.text.length,android.text.style.ClickableSpan::class.java)
            a.runOnUiThread{linked.requestRectangleOnScreen(android.graphics.Rect(0,0,linked.width,linked.height),true)};instrumentation.waitForIdleSync()
            screenshot("inline-citation")
            val spanned=linked.text as android.text.Spanned
            val offset=(spanned.getSpanStart(spans.first())+spanned.getSpanEnd(spans.first()))/2
            val line=linked.layout.getLineForOffset(offset);val location=IntArray(2);linked.getLocationOnScreen(location)
            val x=location[0]+linked.totalPaddingLeft+linked.layout.getPrimaryHorizontal(offset)
            val y=location[1]+linked.totalPaddingTop+(linked.layout.getLineTop(line)+linked.layout.getLineBottom(line))/2f
            val now=SystemClock.uptimeMillis()
            instrumentation.sendPointerSync(android.view.MotionEvent.obtain(now,now,android.view.MotionEvent.ACTION_DOWN,x,y,0))
            instrumentation.sendPointerSync(android.view.MotionEvent.obtain(now,now+60,android.view.MotionEvent.ACTION_UP,x,y,0))
            instrumentation.waitForIdleSync()
            // A tapped quotation previews its paragraph first; the reading page needs the dialog's own button.
            assertNull("An inline link must not jump to the book by itself",findReader(a.window.decorView))
            val jump=instrumentation.uiAutomation.rootInActiveWindow.findAccessibilityNodeInfosByText("去原文阅读").firstOrNull()
            assertNotNull("An inline link must preview the original paragraph",jump)
            assertTrue(jump!!.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK));instrumentation.waitForIdleSync()
            for(i in 0..100){if(findReader(a.window.decorView)?.ready==true)break;SystemClock.sleep(100)}
            assertTrue(capture(findReader(a.window.decorView)!!).getJSONArray("current").objects().any{it.getString("id")=="s0"})
        }} finally {store.delete(id)}
    }
    fun testWholeBookOverBudgetNeverStartsPartialOrAgentCalls() {
        val store=Store.get(instrumentation.targetContext);val id="book:full-budget-test";val b=sample(id).put("analysisPaused",true)
        store.update(id){o->b.keys().forEach{o.put(it,b.get(it))}}
        try {fixtureConfig(store) {
            store.update("config"){it.put("budget","8192")}
            var calls=0
            val engine=AiEngine(store){_,_,_->calls++;throw AssertionError("Oversize whole book must not start partial calls")}
            val scope=obj("id" to "book","type" to "book","title" to "全书");val conv=engine.conversation(id,scope)
            try{engine.reply(id,"book",conv,"解读全书",false){};fail("Expected budget error")}catch(_:IllegalArgumentException){}
            assertEquals(0,calls)
            assertFalse(AiEngine.findConversation(store.read(id),conv).getJSONArray("messages").objects().last().optBoolean("complete"))
        }} finally {store.delete(id)}
    }
    fun testFullTextDoesNotMakeExtraRetrievalCalls() {
        val store=Store.get(instrumentation.targetContext);val id="book:full-single-call-test";val b=sample(id).put("analysisPaused",true)
        store.update(id){o->b.keys().forEach{o.put(it,b.get(it))}}
        try {fixtureConfig(store) {
            var calls=0;val engine=AiEngine(store){_,_,_->calls++;"{\"retrieve\":[\"c0\"]}"}
            val scope=obj("id" to "book","type" to "book","title" to "全书");val conv=engine.conversation(id,scope)
            try{engine.reply(id,"book",conv,"解读全书",false){};fail("Expected missing final answer")}catch(_:IllegalArgumentException){}
            assertEquals("Whole text was already sent; no hidden follow-up calls",1,calls)
        }} finally {store.delete(id)}
    }
    fun testFullTextRetryKeepsOriginalRequestWithoutDuplicatingUserMessage() {
        val store=Store.get(instrumentation.targetContext);val id="book:full-retry-test";val b=sample(id).put("analysisPaused",true)
        store.update(id){o->b.keys().forEach{o.put(it,b.get(it))}}
        try {fixtureConfig(store) {
            var calls=0;val inputs=mutableListOf<String>()
            val engine=AiEngine(store){_,input,_->
                calls++;inputs.add(input)
                assertEquals("direct",JSONObject(input).getString("contentMode"))
                assertFalse(JSONObject(input).has("agentReports"))
                if(calls==1)throw java.io.IOException("夹具中断")
                "{\"answer\":\"完整正文直读成功\"}"
            }
            val scope=obj("id" to "book","type" to "book","title" to "全书");val conv=engine.conversation(id,scope)
            try{engine.reply(id,"book",conv,"解释全书",false){};fail("Expected failure")}catch(_:java.io.IOException){}
            val failed=AiEngine.findConversation(store.read(id),conv).getJSONArray("messages").objects().last().getString("id")
            engine.reply(id,"book",conv,"",false,retryMessageId=failed){}
            assertEquals(2,calls);assertEquals(inputs.first(),inputs.last())
            assertEquals(1,AiEngine.findConversation(store.read(id),conv).getJSONArray("messages").objects().count{it.getString("role")=="user"})
        }} finally {store.delete(id)}
    }
    fun testAnalysisReadsEntireBookInOneRequest() {
        val store=Store.get(instrumentation.targetContext);val id="book:analysis-test";val b=sample(id)
        store.update(id){o->b.keys().forEach{o.put(it,b.get(it))}}
        try {fixtureConfig(store) {
            var calls=0
            val engine=AiEngine(store){_,input,_->
                calls++;val ctx=JSONObject(input)
                assertEquals("direct",ctx.getString("contentMode"))
                assertEquals(b.getJSONArray("segments").objects().joinToString(""){it.getString("text")},ctx.getJSONArray("sources").objects().joinToString(""){it.getString("text")})
                "{\"answer\":\"全文一次请求建立的记忆\"}"
            }
            engine.analyze(id)
            val done=store.read(id)
            assertEquals(1,calls);assertTrue(done.getBoolean("analysisComplete"));assertEquals(0,done.getInt("memoryVersion"));assertEquals("全文一次请求建立的记忆",done.getString("analysisCache"))
            assertEquals(0,done.getJSONArray("chunkResults").length());assertTrue(done.has("directAnalysisResult"))
            engine.analyze(id);assertEquals(1,calls)
        }} finally {store.delete(id)}
    }
    fun testProcess1SeedPersistence() {
        val store=Store.get(instrumentation.targetContext);val b=sample("book:persistence-test").put("memory","跨进程持久化夹具").put("memoryVersion",2).put("analysisPaused",true)
        store.update("book:persistence-test"){o->b.keys().forEach{o.put(it,b.get(it))}}
        val engine=AiEngine(store);val scope=obj("id" to "book","type" to "book","title" to "全书持久化","start" to 0,"end" to 10)
        val conv=engine.conversation("book:persistence-test",scope)
        store.update("book:persistence-test"){o->AiEngine.findConversation(o,conv).put("draft","重启后草稿");o.put("position",obj("segment" to "s7","offset" to 12));o.getJSONArray("notes").put(obj("id" to "fixture-note","text" to "持久化笔记","sources" to org.json.JSONArray().put("s7")))}
    }
    fun testProcess2ReadPersistence() {
        val store=Store.get(instrumentation.targetContext);val b=store.read("book:persistence-test")
        assertEquals("跨进程持久化夹具",b.getString("memory"));assertEquals(2,b.getInt("memoryVersion"))
        assertEquals("s7",b.getJSONObject("position").getString("segment"));assertEquals("持久化笔记",b.getJSONArray("notes").getJSONObject(0).getString("text"))
        assertEquals("重启后草稿",b.getJSONArray("conversations").getJSONObject(0).getString("draft"))
        store.delete("book:persistence-test")
    }
}
