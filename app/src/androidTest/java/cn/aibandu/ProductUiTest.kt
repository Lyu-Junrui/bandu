package cn.aibandu

import android.app.AlertDialog
import android.os.SystemClock
import android.test.ActivityInstrumentationTestCase2
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import cn.aibandu.ai.AiTasks
import cn.aibandu.data.Store
import cn.aibandu.data.obj
import cn.aibandu.reader.ReaderView
import cn.aibandu.reader.ReadingPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

@Suppress("DEPRECATION")
class ProductUiTest:ActivityInstrumentationTestCase2<MainActivity>(MainActivity::class.java) {
    private val id="book:product-ui-test"
    private fun views(v:View):List<View> = listOf(v)+if(v is ViewGroup)(0 until v.childCount).flatMap{views(v.getChildAt(it))} else emptyList()
    private fun invoke(name:String,vararg args:Any):Any? = MainActivity::class.java.getDeclaredMethod(name,*args.map{it.javaClass}.toTypedArray()).apply{isAccessible=true}.invoke(activity,*args)
    private fun idle(){instrumentation.waitForIdleSync();SystemClock.sleep(180)}
    private fun main(action:()->Unit) {
        var failure:Throwable?=null
        instrumentation.runOnMainSync {
            try { action() } catch(error:Throwable) { failure=error }
        }
        idle()
        failure?.let{throw it}
    }
    private fun fixture(action:(MainActivity,Store)->Unit) {
        val s=Store.get(instrumentation.targetContext);val old=s.config();s.delete(id)
        val chapters=JSONArray();val segments=JSONArray()
        for(i in 0..179){chapters.put(obj("id" to "c$i","title" to "第${i+1}章 · 在书页间找到答案","start" to i,"end" to i+1,"depth" to if(i%3==0)0 else 1));val t="第${i+1}章的原文。"+"阅读让我们有机会认真理解世界，也理解自己。".repeat(20);segments.put(obj("id" to "s$i","text" to t,"html" to "<p>$t</p>"))}
        val b=obj("id" to id,"title" to "慢下来，读懂一本书","author" to "伴读编辑部","cover" to "","memory" to "作者从阅读与生活的联系出发，讨论如何把零散的信息变成自己的理解。","memoryVersion" to 2,"status" to "全书理解完成","analysisComplete" to true,"analysisPaused" to true,
            "lectureDoc" to "## 阅读是一场缓慢的对话\n一本书的价值，不只在于告诉我们什么，也在于让我们提出新的问题。\n\n## 从理解到行动\n带着问题回到原文，在日常生活中检验自己的理解。","lectureDocVersion" to 3,"lectureDocUpdated" to System.currentTimeMillis(),
            "segments" to segments,"chapters" to chapters,"locations" to JSONObject(),"scopes" to JSONObject(),"conversations" to JSONArray(),"notes" to JSONArray().put(obj("id" to "n1","scopeTitle" to "第一章 · 关于阅读","text" to "真正的理解需要停下来，与自己的经验建立联系。","sources" to JSONArray().put("s0"))),"proposals" to JSONArray(),"chunkResults" to JSONArray(),"position" to obj("segment" to "s5","offset" to 0))
        s.update(id){o->b.keys().forEach{o.put(it,b.get(it))}}
        s.update("config"){ReadingPreferences().writeTo(it);it.remove("encryptedKey")}
        try{action(activity,s)}finally{activity.runOnUiThread{activity.shelf()};idle();s.delete(id);s.update("config"){o->o.keys().asSequence().toList().forEach{o.remove(it)};old.keys().forEach{o.put(it,old.get(it))}}}
    }
    private fun shot(name:String){val bitmap=instrumentation.uiAutomation.takeScreenshot();File(instrumentation.targetContext.filesDir,"product-$name.png").outputStream().use{bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()}
    private fun click(text:String){val nodes=instrumentation.uiAutomation.rootInActiveWindow.findAccessibilityNodeInfosByText(text);assertTrue("Missing action: $text",nodes.isNotEmpty());val target=nodes.firstOrNull{it.isClickable};assertNotNull("Action is not accessible: $text",target);assertTrue(target!!.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK));idle()}
    private fun replaceInput(text:String){val root=instrumentation.uiAutomation.rootInActiveWindow
        fun find(n:android.view.accessibility.AccessibilityNodeInfo):android.view.accessibility.AccessibilityNodeInfo? {if(n.className=="android.widget.EditText" && n.contentDescription=="笔记内容")return n;for(i in 0 until n.childCount){val child=n.getChild(i)?:continue;val found=find(child);if(found!=null)return found};return null}
        val field=find(root)!!;assertTrue(field.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_SET_TEXT,android.os.Bundle().apply{putCharSequence(android.view.accessibility.AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,text)}));idle()
    }
    fun testNoteEditorRejectsEmptyContentWithoutLosingDraft()=fixture{a,s->
        a.runOnUiThread{invoke("notes",id)};idle();shot("notes")
        main { views(a.window.decorView).first { it.tag == "note-row:n1" }.performClick() }
        main { views(a.window.decorView).filterIsInstance<EditText>().single{it.tag=="note-body"}.requestFocus() }
        replaceInput("");click("完成")
        assertTrue("Invalid edits stay open and explain how to fix them",instrumentation.uiAutomation.rootInActiveWindow.findAccessibilityNodeInfosByText("笔记内容不能为空").isNotEmpty())
        val revised="把理解写成自己的话。".repeat(80)
        replaceInput(revised)
        assertTrue("Correcting content clears the stale validation error",instrumentation.uiAutomation.rootInActiveWindow.findAccessibilityNodeInfosByText("笔记内容不能为空").isEmpty())
        shot("note-editor");click("完成")
        assertEquals(revised,s.read(id).getJSONArray("notes").getJSONObject(0).getString("text"))
    }
    fun testDirectorySearchKeepsChapterIdentityAndCancelDoesNotMovePosition()=fixture{a,s->
        var d:AlertDialog?=null
        a.runOnUiThread{d=invoke("toc",id) as AlertDialog};idle()
        val search=views(d!!.window!!.decorView).filterIsInstance<EditText>().firstOrNull()
        assertNotNull("Long directories need chapter search",search)
        a.runOnUiThread{search!!.setText("第153章")};idle()
        assertTrue(views(d!!.window!!.decorView).filterIsInstance<TextView>().any{it.text.toString().contains("第153章")})
        assertFalse(views(d!!.window!!.decorView).filterIsInstance<TextView>().any{it.text.toString()=="第1章 · 在书页间找到答案"})
        shot("directory-search")
        a.runOnUiThread{search!!.setText("不存在的章节")};idle()
        assertTrue("Empty results should explain what happened",views(d!!.window!!.decorView).filterIsInstance<TextView>().any{it.text.toString().contains("没有找到")})
        a.runOnUiThread{d!!.cancel()};idle()
        assertEquals("s5",s.read(id).getJSONObject("position").getString("segment"))
        a.runOnUiThread{d=invoke("toc",id) as AlertDialog};idle()
        a.runOnUiThread{views(d!!.window!!.decorView).filterIsInstance<EditText>().first().setText("第153章")};idle()
        a.runOnUiThread{views(d!!.window!!.decorView).filterIsInstance<Button>().first{it.text=="与伴读讨论"}.performClick()};idle()
        val scope=s.read(id).getJSONObject("scopes").getJSONObject("chapter:c152")
        assertEquals("Filtering must not change chapter identity",152,scope.getInt("start"))
        assertTrue("Opening chapter conversation must not request AI",AiTasks.active.isEmpty())
    }
    fun testBookMenuExplainsActionsAndCancelKeepsBook()=fixture{a,s->
        a.runOnUiThread{invoke("bookActions",id)};idle()
        val root=instrumentation.uiAutomation.rootInActiveWindow
        assertTrue("Destructive choices must explain their effects",root.findAccessibilityNodeInfosByText("同时移除原文、笔记与对话").isNotEmpty())
        shot("book-more")
        val delete=root.findAccessibilityNodeInfosByText("删除书籍").first();assertTrue(delete.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK));idle()
        assertTrue("Delete still needs a separate confirmation",s.read(id).has("id"))
        val cancel=instrumentation.uiAutomation.rootInActiveWindow.findAccessibilityNodeInfosByText("取消").first();assertTrue(cancel.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK));idle()
        assertTrue(s.read(id).has("id"))
    }
    fun testNightDirectoryUsesReadingPaletteAndShowsCurrentChapter()=fixture{a,s->
        s.update("config"){ReadingPreferences(theme="night").writeTo(it)}
        var d:AlertDialog?=null
        a.runOnUiThread{a.read(id)};idle()
        a.runOnUiThread{d=invoke("toc",id) as AlertDialog};idle()
        val current=views(d!!.window!!.decorView).filterIsInstance<TextView>().firstOrNull{it.text=="正在阅读"}
        assertNotNull("Current chapter must be recognizable",current)
        assertEquals("Night labels must remain readable",ReadingPreferences(theme="night").colors.inkInt,current!!.currentTextColor)
        shot("night-directory")
        a.runOnUiThread{d!!.dismiss()}
    }
    fun testOverviewHasNoVersionRestoreOrRegeneration()=fixture{a,s->
        s.update(id){it.put("bookOverview",obj("text" to "固定总览正文","at" to 1000L))}
        a.runOnUiThread{a.lecture(id);invoke("bookActions",id)};idle()
        val root=instrumentation.uiAutomation.rootInActiveWindow
        assertTrue(root.findAccessibilityNodeInfosByText("重新分析全书").isEmpty())
        assertTrue(root.findAccessibilityNodeInfosByText("生成本书总览").isEmpty())
        click("关闭")
        assertTrue(views(a.window.decorView).filterIsInstance<TextView>().any{it.text.toString()=="固定总览正文"})
    }

    fun testDirectoryRemainsUsableWithKeyboardInFullscreenReading()=fixture{a,_->
        val automation=instrumentation.uiAutomation
        automation.serviceInfo=automation.serviceInfo.apply{flags=flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS}
        var dialog:AlertDialog?=null
        a.runOnUiThread{a.read(id)};idle()
        val reader=views(a.window.decorView).filterIsInstance<ReaderView>().first()
        for(i in 0..100){if(reader.ready)break;SystemClock.sleep(100)}
        a.runOnUiThread{dialog=invoke("toc",id) as AlertDialog};idle()
        val input=views(dialog!!.window!!.decorView).filterIsInstance<EditText>().first()
        a.runOnUiThread{input.requestFocus();(a.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).showSoftInput(input,android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)}
        SystemClock.sleep(1000);idle()
        a.runOnUiThread{input.setText("第153章")};idle();shot("directory-keyboard")
        val frame=android.graphics.Rect();dialog!!.window!!.decorView.getWindowVisibleDisplayFrame(frame)
        val keyboard=automation.windows.firstOrNull{it.type==android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD}
        assertNotNull("This check requires a real visible IME",keyboard)
        val imeBounds=android.graphics.Rect();keyboard!!.getBoundsInScreen(imeBounds)
        val target=views(dialog!!.window!!.decorView).filterIsInstance<Button>().first{it.text=="回到当前章节"}
        val location=IntArray(2);target.getLocationOnScreen(location)
        val bounds=android.graphics.Rect(location[0],location[1],location[0]+target.width,location[1]+target.height)
        File(instrumentation.targetContext.filesDir,"ime-metrics.txt").writeText("footer=$bounds height=${target.height} keyboard=$imeBounds frame=$frame\n"+views(dialog!!.window!!.decorView).joinToString("\n"){"${it.javaClass.simpleName} ${it.width}x${it.height} ${(it as? TextView)?.text}"})
        assertTrue("Directory footer must stay tappable above the keyboard: footer=$bounds height=${target.height} keyboard=$imeBounds",target.height>=(48*a.resources.displayMetrics.density).toInt() && bounds.bottom<=imeBounds.top)
        val chapter=views(dialog!!.window!!.decorView).filterIsInstance<Button>().firstOrNull{it.text.toString().contains("第153章")}
        assertNotNull("A matching chapter remains visible while searching",chapter)
        assertTrue(chapter!!.getGlobalVisibleRect(android.graphics.Rect()))
        a.runOnUiThread{dialog!!.dismiss()}
    }
    fun testNoteEditorActionsStayAboveRealKeyboard()=fixture{a,s->
        val automation=instrumentation.uiAutomation
        automation.serviceInfo=automation.serviceInfo.apply{flags=flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS}
        a.runOnUiThread{invoke("notes",id)};idle()
        main { views(a.window.decorView).first { it.tag == "note-row:n1" }.performClick() }
        main { views(a.window.decorView).filterIsInstance<EditText>().single{it.tag=="note-body"}.requestFocus() }
        click("笔记内容");SystemClock.sleep(800)
        val keyboard=automation.windows.firstOrNull{it.type==android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD}
        assertNotNull("Editor check requires a real visible keyboard",keyboard)
        val ime=android.graphics.Rect();keyboard!!.getBoundsInScreen(ime)
        val save=automation.rootInActiveWindow.findAccessibilityNodeInfosByText("完成").first()
        val bounds=android.graphics.Rect();save.getBoundsInScreen(bounds)
        assertTrue("Save must remain reachable above IME",bounds.height()>=(48*a.resources.displayMetrics.density).toInt() && bounds.bottom<=ime.top)
        shot("note-keyboard");replaceInput("在键盘打开时保存这则笔记。");shot("note-keyboard-edited")
        assertTrue("Editor exposes the new draft",automation.rootInActiveWindow.findAccessibilityNodeInfosByText("在键盘打开时保存这则笔记。").isNotEmpty())
        // Use a real screen tap: accessibility clicks can target an obscured or stale node.
        val pressed=automation.rootInActiveWindow.findAccessibilityNodeInfosByText("完成").first{it.className=="android.widget.Button" && it.text=="完成"};pressed.getBoundsInScreen(bounds)
        val now=SystemClock.uptimeMillis()
        instrumentation.sendPointerSync(android.view.MotionEvent.obtain(now,now,android.view.MotionEvent.ACTION_DOWN,bounds.centerX().toFloat(),bounds.centerY().toFloat(),0))
        instrumentation.sendPointerSync(android.view.MotionEvent.obtain(now,now+60,android.view.MotionEvent.ACTION_UP,bounds.centerX().toFloat(),bounds.centerY().toFloat(),0));idle()
        shot("note-after-save")
        assertEquals("在键盘打开时保存这则笔记。",s.read(id).getJSONArray("notes").getJSONObject(0).getString("text"))
    }
    fun testEveryPageRendersAndMenusKeepTheirScope()=fixture{a,s->
        a.runOnUiThread{a.shelf()};idle();shot("shelf")
        a.runOnUiThread{invoke("notes",id)};idle();shot("notes")
        s.update(id){it.getJSONArray("proposals").put(obj("id" to "p1","status" to "pending","baseVersion" to 2,"reason" to "从讨论中补充新的理解","old" to "阅读帮助积累知识。","content" to "阅读把新的知识与原有经验连接起来。"))}
        a.runOnUiThread{invoke("memory",id)};idle();shot("memory")
        a.runOnUiThread{a.lecture(id)};idle();shot("lecture")
        a.runOnUiThread{views(a.window.decorView).filterIsInstance<Button>().first{it.text=="讨论"}.performClick()};idle();shot("chat-start")
        main{views(a.window.decorView).filterIsInstance<Button>().first{it.contentDescription=="讨论选项"}.performClick()};shot("chat-more")
        assertTrue("Book menu should name the actual scope",instrumentation.uiAutomation.rootInActiveWindow.findAccessibilityNodeInfosByText("本书总览").isNotEmpty())
        assertTrue("Whole-book chats must not offer stale range history",instrumentation.uiAutomation.rootInActiveWindow.findAccessibilityNodeInfosByText("讲解历史 / 恢复").isEmpty())
        click("关闭")
        main{views(a.window.decorView).filterIsInstance<Button>().first{it.contentDescription=="本书讨论历史"}.performClick()};shot("history")
        a.runOnUiThread{invoke("aiSettings")};idle();shot("settings")
        a.runOnUiThread{views(a.window.decorView).filterIsInstance<Button>().first{it.text=="选择 DeepSeek 模型"}.performClick()};idle();shot("model-picker");click("取消")
        val fields=views(a.window.decorView).filterIsInstance<EditText>()
        a.runOnUiThread{fields.first{it.contentDescription=="Base URL"}.setText("invalid");views(a.window.decorView).filterIsInstance<Button>().first{it.text=="保存设置"}.performClick()};idle();shot("error")
        assertTrue("Invalid addresses need an actionable explanation",instrumentation.uiAutomation.rootInActiveWindow.findAccessibilityNodeInfosByText("HTTPS 地址").isNotEmpty())
        click("知道了")
        a.runOnUiThread{a.read(id)};idle()
        a.runOnUiThread{invoke("toc",id)};idle();shot("directory");click("关闭")
        a.runOnUiThread{invoke("readingSettings")};idle();shot("reading-settings");click("完成")
        main{views(a.window.decorView).filterIsInstance<ReaderView>().first().onToggleControls();views(a.window.decorView).filterIsInstance<Button>().first{it.contentDescription=="阅读工具"}.performClick()};shot("reader-more");click("关闭")
    }
}
