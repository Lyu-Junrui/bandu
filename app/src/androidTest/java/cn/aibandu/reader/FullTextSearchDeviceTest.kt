package cn.aibandu.reader

import android.app.AlertDialog
import android.os.SystemClock
import android.test.ActivityInstrumentationTestCase2
import android.view.View
import android.view.ViewGroup
import android.widget.*
import cn.aibandu.MainActivity
import cn.aibandu.data.Store
import cn.aibandu.data.obj
import cn.aibandu.data.objects
import org.json.JSONArray
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@Suppress("DEPRECATION")
class FullTextSearchDeviceTest:ActivityInstrumentationTestCase2<MainActivity>(MainActivity::class.java) {
    private val id="book:full-text-search-test"
    private var dialog:AlertDialog?=null
    private fun views(v:View):List<View> = listOf(v)+if(v is ViewGroup)(0 until v.childCount).flatMap{views(v.getChildAt(it))}else emptyList()
    private fun ui(action:()->Unit){var error:Throwable?=null;instrumentation.runOnMainSync{try{action()}catch(t:Throwable){error=t}};instrumentation.waitForIdleSync();error?.let{throw it}}
    private fun waitFor(message:String,test:()->Boolean){for(i in 0..100){instrumentation.waitForIdleSync();if(test())return;SystemClock.sleep(100)};fail(message)}
    private fun nodes()=views(dialog!!.window!!.decorView)
    private fun invoke(name:String)=MainActivity::class.java.getDeclaredMethod(name,String::class.java).apply{isAccessible=true}.invoke(activity,id)
    private fun open(){ui{dialog=invoke("searchFullText") as AlertDialog}}
    private fun input(text:String){ui{nodes().filterIsInstance<EditText>().single().setText(text)}}
    private fun count(text:String){waitFor("Missing result count $text"){nodes().filterIsInstance<TextView>().any{it.text.toString()==text}}}
    private fun shot(name:String){SystemClock.sleep(250);instrumentation.waitForIdleSync();val bitmap=instrumentation.uiAutomation.takeScreenshot();File(instrumentation.targetContext.filesDir,"search-$name.png").outputStream().use{bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()}
    private fun capture():org.json.JSONObject {
        val latch=CountDownLatch(1);var raw=""
        ui{views(activity.window.decorView).filterIsInstance<ReaderView>().single().evaluateJavascript("JSON.stringify(capture())"){raw=it;latch.countDown()}}
        assertTrue(latch.await(10,TimeUnit.SECONDS));return org.json.JSONObject(org.json.JSONTokener(raw).nextValue().toString())
    }
    private fun fixture(action:(MainActivity,Store)->Unit) {
        val a=activity;val s=Store.get(a);val old=s.config();s.delete(id)
        @Suppress("UNCHECKED_CAST")
        val sessions=MainActivity::class.java.getDeclaredField("searchSessions").apply{isAccessible=true}.get(null) as MutableMap<String,SearchSession>
        ui{sessions.remove(id);sessions.remove("book:full-text-search-other")}
        val paragraphs=JSONArray()
        paragraphs.put(obj("id" to "s0","text" to "😀起点。第一个关键词。"+"中间正文，".repeat(400)+"第二个关键词。"))
        for(i in 1..249)paragraphs.put(obj("id" to "s$i","text" to "第${i}段包含关键词。另有 DeepSeek 正文。"+"这是用于分页定位的正文。".repeat(25)))
        val b=obj("id" to id,"title" to "全文搜索验证书","author" to "测试","segments" to paragraphs,"chapters" to JSONArray().put(obj("id" to "c0","title" to "起点章节","start" to 0,"end" to 1,"depth" to 0)).put(obj("id" to "c1","title" to "后续章节","start" to 1,"end" to 250,"depth" to 0)),"position" to obj("segment" to "s0","offset" to 0),"locations" to org.json.JSONObject(),"scopes" to org.json.JSONObject(),"conversations" to JSONArray(),"notes" to JSONArray(),"analysisPaused" to true,"analysisComplete" to true,"status" to "就绪","bookOverview" to obj("text" to "验证总览"))
        s.update(id){o->b.keys().forEach{o.put(it,b.get(it))}}
        try {
            ui{a.read(id)}
            waitFor("Reader not ready"){views(a.window.decorView).filterIsInstance<ReaderView>().single().ready}
            action(a,s)
        } finally {
            ui{dialog?.dismiss();if(!a.isDestroyed)a.shelf()};s.delete(id)
            s.update("config"){o->o.keys().asSequence().toList().forEach{o.remove(it)};old.keys().forEach{o.put(it,old.get(it))}}
        }
    }
    fun testActivityDestructionClosesSearch()=fixture{a,_->
        open();input("关键词");count("找到 251 处 · 已显示 100 处")
        ui{a.finish()};waitFor("Activity did not finish"){a.isDestroyed}
        assertFalse("Activity destruction must dismiss the sheet and release its search worker",dialog!!.isShowing)
    }
    fun testMenuOpensIndependentSearchAndCancelKeepsPosition()=fixture{a,s->
        val before=s.read(id).getJSONObject("position").toString()
        ui{views(a.window.decorView).filterIsInstance<ReaderChrome>().single().showControls(true);views(a.window.decorView).filterIsInstance<Button>().first{it.contentDescription=="阅读工具"}.performClick()}
        waitFor("More menu did not become accessible"){instrumentation.uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText("搜索全文")?.isNotEmpty()==true}
        val action=instrumentation.uiAutomation.rootInActiveWindow.findAccessibilityNodeInfosByText("搜索全文").firstOrNull()
        assertNotNull("More menu needs full-text entry",action)
        action!!.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)
        waitFor("Search did not open from menu"){instrumentation.uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText("输入关键词，查找本书正文")?.isNotEmpty()==true}
        assertTrue(instrumentation.uiAutomation.rootInActiveWindow.findAccessibilityNodeInfosByText("输入关键词，查找本书正文").isNotEmpty())
        val close=instrumentation.uiAutomation.rootInActiveWindow.findAccessibilityNodeInfosByText("关闭").first()
        close.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK);instrumentation.waitForIdleSync()
        assertEquals(before,s.read(id).getJSONObject("position").toString())
    }
    fun testResultsHighlightChapterAndLoadAllHits()=fixture{_,_->
        open();input("关键词");count("找到 251 处 · 已显示 100 处")
        assertTrue(nodes().filterIsInstance<TextView>().any{it.text.toString()=="起点章节"})
        val snippet=nodes().filterIsInstance<TextView>().first{it.text.toString().contains("第一个关键词")}.text as android.text.Spanned
        assertTrue(snippet.getSpans(0,snippet.length,android.text.style.ForegroundColorSpan::class.java).isNotEmpty())
        val more=nodes().filterIsInstance<Button>().first{it.text=="加载更多"}
        val visible=android.graphics.Rect();assertTrue(more.getGlobalVisibleRect(visible))
        assertEquals("Load more must fit completely on screen",more.height,visible.height())
        shot("results")
        ui{nodes().filterIsInstance<Button>().first{it.text=="加载更多"}.performClick()};count("找到 251 处 · 已显示 200 处")
        ui{nodes().filterIsInstance<Button>().first{it.text=="加载更多"}.performClick()};count("找到 251 处")
        assertEquals(251,nodes().filterIsInstance<ListView>().single().adapter.count)
    }
    fun testRapidChangesEmptyAndCaseInsensitiveSearch()=fixture{_,_->
        open();input("关键词");input("不存在的词");count("没有找到相关正文")
        input(" deepseek ");count("找到 249 处 · 已显示 100 处")
        input(" ");count("输入关键词，查找本书正文")
        ui{dialog!!.dismiss()};SystemClock.sleep(400);open();count("输入关键词，查找本书正文")
    }
    fun testReopenRestoresQueryLoadedResultsAndScroll()=fixture{_,_->
        open();input("关键词");count("找到 251 处 · 已显示 100 处")
        ui{nodes().filterIsInstance<Button>().first{it.text=="加载更多"}.performClick();nodes().filterIsInstance<ListView>().single().setSelection(130)}
        instrumentation.waitForIdleSync();val at=nodes().filterIsInstance<ListView>().single().firstVisiblePosition
        ui{dialog!!.dismiss()};open();count("找到 251 处 · 已显示 200 处")
        assertEquals("关键词",nodes().filterIsInstance<EditText>().single().text.toString())
        assertEquals(at,nodes().filterIsInstance<ListView>().single().firstVisiblePosition)
        shot("restored")
    }
    fun testSecondOccurrenceInSameParagraphJumpsToLaterPage()=fixture{a,s->
        open();input("关键词");count("找到 251 处 · 已显示 100 处")
        ui{val list=nodes().filterIsInstance<ListView>().single();list.performItemClick(list.getChildAt(1),1,1)}
        waitFor("Result did not close search"){!dialog!!.isShowing}
        waitFor("Second occurrence must land much later in its paragraph"){s.read(id).getJSONObject("position").optInt("offset")>1000}
        assertEquals("s0",s.read(id).getJSONObject("position").getString("segment"))
        shot("jump")
        // The next chapter also resolves through the real reader, not a callback double.
        open();ui{val list=nodes().filterIsInstance<ListView>().single();list.performItemClick(list.getChildAt(2),2,2)}
        waitFor("Chapter result did not navigate"){capture().getJSONArray("current").objects().any{it.getString("id")=="s1" && it.getInt("start")<=6 && it.getInt("end")>=9}}
        assertTrue(views(a.window.decorView).filterIsInstance<ReaderView>().single().ready)
    }
    fun testNightPaletteAndRealKeyboardKeepResultsVisible()=fixture{a,s->
        s.update("config"){ReadingPreferences(theme="night").writeTo(it)}
        open();input("关键词");count("找到 251 处 · 已显示 100 处")
        val field=nodes().filterIsInstance<EditText>().single()
        assertEquals(ReadingPreferences(theme="night").colors.inkInt,field.currentTextColor)
        ui{field.requestFocus();(a.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).showSoftInput(field,android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)}
        val automation=instrumentation.uiAutomation
        automation.serviceInfo=automation.serviceInfo.apply{flags=flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS}
        waitFor("Expected a real visible keyboard"){automation.windows.any{it.type==android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD}}
        SystemClock.sleep(450);instrumentation.waitForIdleSync()
        val bounds=android.graphics.Rect();automation.windows.first{it.type==android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD}.getBoundsInScreen(bounds)
        val result=nodes().filterIsInstance<ListView>().single().getChildAt(0)
        assertNotNull(result);val visible=android.graphics.Rect();assertTrue(result.getGlobalVisibleRect(visible));assertTrue(visible.top<bounds.top)
        val inputBounds=android.graphics.Rect();assertTrue(field.getGlobalVisibleRect(inputBounds));assertTrue(inputBounds.bottom<=bounds.top)
        shot("keyboard-night")
    }
    fun testSwitchingBooksKeepsIndependentQuery()=fixture{a,s->
        val other="book:full-text-search-other"
        val b=org.json.JSONObject(s.read(id).toString()).put("id",other).put("title","另一书")
        s.update(other){o->b.keys().forEach{o.put(it,b.get(it))}}
        try {
            open();input("DeepSeek");count("找到 249 处 · 已显示 100 处");ui{dialog!!.dismiss();a.read(other)}
            ui{dialog=MainActivity::class.java.getDeclaredMethod("searchFullText",String::class.java).apply{isAccessible=true}.invoke(a,other) as AlertDialog}
            assertEquals("",nodes().filterIsInstance<EditText>().single().text.toString())
            input("第1段");count("找到 1 处");ui{dialog!!.dismiss();a.read(id)}
            open();assertEquals("DeepSeek",nodes().filterIsInstance<EditText>().single().text.toString())
        }finally{ui{dialog?.dismiss()};s.delete(other)}
    }
}
