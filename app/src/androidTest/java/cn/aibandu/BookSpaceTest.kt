package cn.aibandu

import android.test.ActivityInstrumentationTestCase2
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

@Suppress("DEPRECATION")
class BookSpaceTest:ActivityInstrumentationTestCase2<MainActivity>(MainActivity::class.java) {
    private val id="book:knowledge-device-test"
    private lateinit var s:Store
    private var config=""
    private fun texts(v:View):List<TextView> = if(v is TextView)listOf(v) else if(v is ViewGroup)(0 until v.childCount).flatMap{texts(v.getChildAt(it))} else emptyList()
    private fun button(name:String)=texts(activity.window.decorView).filterIsInstance<Button>().first{it.text.toString()==name}
    private fun action(name:String)=texts(activity.window.decorView).first{it.contentDescription==name}
    private fun openNote(noteId:String) {
        main { texts(activity.window.decorView).first { it.tag == "note-row:$noteId" }.performClick() }
    }
    private fun main(block:()->Unit){activity.runOnUiThread(block);instrumentation.waitForIdleSync()}
    private fun chat(scope:String="book",conv:String="c1",auto:Boolean=false){val m=MainActivity::class.java.getDeclaredMethod("chat",String::class.java,String::class.java,String::class.java,Boolean::class.javaPrimitiveType).apply{isAccessible=true};main{m.invoke(activity,id,scope,conv,auto)}}
    private fun waitText(text:String){for(i in 0..100){instrumentation.waitForIdleSync();if(texts(activity.window.decorView).any{it.text.toString()==text})return;SystemClock.sleep(50)};fail("Missing: $text")}
    override fun setUp(){super.setUp();val a=activity;s=Store.get(instrumentation.targetContext);config=s.config().toString();s.delete(id)
        s.update("config"){it.put("baseUrl","https://fixture.invalid").put("model","fixture").put("encryptedKey","fixture").put("budget",64000)}
        val scope=obj("id" to "book","type" to "book","title" to "全书 · 测试书","start" to 0,"end" to 1)
        val chapter=obj("id" to "chapter:c0","type" to "chapter","title" to "第一章","start" to 0,"end" to 1)
        val b=obj("id" to id,"title" to "知识空间测试书","author" to "测试作者","cover" to "","memory" to "旧版独立记忆","memoryVersion" to 1,"lectureDoc" to "旧版全书讲解","lectureDocVersion" to 2,
            "analysisComplete" to true,"analysisPaused" to true,"status" to "全书理解完成","position" to obj("segment" to "s0","offset" to 3),"segments" to JSONArray().put(obj("id" to "s0","text" to "理解与责任并不冲突。","html" to "<p>理解与责任并不冲突。</p>")),
            "chapters" to JSONArray().put(obj("id" to "c0","title" to "第一章","start" to 0,"end" to 1)),"locations" to JSONObject(),"scopes" to obj("book" to scope,"chapter:c0" to chapter),
            "conversations" to JSONArray().put(obj("id" to "c1","scope" to "book","created" to 1,"draft" to "尚未发送的草稿","messages" to JSONArray().put(obj("id" to "u1","role" to "user","text" to "理解与责任冲突吗？","complete" to true)).put(obj("id" to "a1","role" to "assistant","text" to "[[s0|理解与责任并不冲突]]。","complete" to true,"state" to "complete","citations" to JSONArray().put(obj("id" to "s0","quote" to "理解与责任并不冲突"))))))
                .put(obj("id" to "c2","scope" to "chapter:c0","created" to 2,"draft" to "","messages" to JSONArray())),"notes" to JSONArray().put(obj("id" to "n1","text" to "我的个人想法","sources" to JSONArray(),"scopeTitle" to "第一章")),"proposals" to JSONArray(),"chunkResults" to JSONArray())
        BookKnowledge.ensure(b);s.update(id){o->b.keys().forEach{o.put(it,b.get(it))}};main{a.shelf()}
    }
    override fun tearDown(){try{AiTasks.stopBook(id);main{activity.shelf()};s.delete(id);s.update("config"){c->c.keys().asSequence().toList().forEach{c.remove(it)};val old=JSONObject(config);old.keys().forEach{c.put(it,old.get(it))}}}finally{super.tearDown()}}
    private fun result()=obj("changes" to JSONArray().put(obj("target" to "","section" to "concepts","title" to "责任","text" to "理解原因与承担责任可以同时存在。","kind" to "interpretation","sources" to JSONArray().put("s0")))).toString()
    private fun pageScroll():android.widget.ScrollView {
        fun find(v:View):android.widget.ScrollView? {
            if(v is android.widget.ScrollView)return v
            if(v is ViewGroup)for(i in 0 until v.childCount)find(v.getChildAt(i))?.let{return it}
            return null
        }
        return find(activity.window.decorView)!!
    }
    private fun quoteAction(name:String) {
        for(i in 0..60) {
            val node=instrumentation.uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText(name)?.firstOrNull{
                it.isClickable && (it.text?.toString()==name || it.contentDescription?.toString()==name ||
                    it.contentDescription?.toString()?.startsWith("$name，")==true)
            }
            if(node!=null){assertTrue(node.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK));instrumentation.waitForIdleSync();return}
            SystemClock.sleep(50)
        }
        fail("Missing quote action: $name")
    }
    private fun checkCitationReturn(page:String) {
        val raw=("这段解读用于阅读位置回归测试。\n\n").repeat(20)+"[[s0|理解与责任并不冲突]]。\n\n"+("后续解读继续展开。\n\n").repeat(40)
        s.update(id){b->
            val m=b.getJSONArray("conversations").getJSONObject(0).getJSONArray("messages").getJSONObject(1).put("text",raw)
            b.put("bookOverview",obj("text" to raw,"at" to 1))
            b.put("notes",JSONArray().put(NoteContent.record(m,"book","c1","return-note",1)))
        }
        when(page){"overview"->main{activity.lecture(id)};"chat"->chat();else->main{MainActivity::class.java.getDeclaredMethod("notes",String::class.java).apply{isAccessible=true}.invoke(activity,id)}}
        if(page=="notes")openNote("return-note")
        SystemClock.sleep(250);instrumentation.waitForIdleSync()
        main{pageScroll().scrollTo(0,700)}
        val before=pageScroll().scrollY;assertEquals(700,before)
        fun openLink(){
            val body=texts(activity.window.decorView).first{
                it.text.toString().contains("这段解读用于阅读位置回归测试") &&
                    it.text is android.text.Spanned &&
                    (it.tag=="note-body" || it.movementMethod is android.text.method.LinkMovementMethod)
            }
            val spans=body.text as android.text.Spanned
            main{spans.getSpans(0,spans.length,android.text.style.ClickableSpan::class.java).single().onClick(body)}
        }
        openLink();quoteAction("关闭")
        assertEquals("Closing quote keeps $page position",before,pageScroll().scrollY)
        repeat(2) {
            openLink();quoteAction("去原文阅读")
            SystemClock.sleep(300);main{activity.onBackPressed()}
            SystemClock.sleep(300);instrumentation.waitForIdleSync()
            assertEquals("Returning from source keeps $page position",before,pageScroll().scrollY)
        }
    }
    fun testOverviewCitationReturnsToPreviousScrollPosition()=checkCitationReturn("overview")
    fun testOverviewProgressAndCompletionKeepThePageAttached() {
        AiTasks.active["$id:analysis"]=CancelToken()
        try {
            s.update(id){it.put("analysisPaused",false)}
            main{activity.lecture(id)}
            val original=pageScroll()
            val refresh=MainActivity::class.java.getDeclaredField("refresh").apply{isAccessible=true}.get(activity) as Runnable
            for(status in listOf("正在阅读全文，生成本书总览","总览生成失败，可重试：测试中断")) {
                if(status.startsWith("总览生成失败"))AiTasks.active.remove("$id:analysis")
                s.update(id){it.put("status",status)}
                main{refresh.run()}
                assertSame("Progress must update without replacing the page",original,pageScroll())
                assertTrue(texts(original).any{it.text.toString()==status})
                assertEquals(if(status.startsWith("总览生成失败"))View.VISIBLE else View.GONE,button("生成总览").visibility)
            }
            s.update(id){it.put("bookOverview",obj("text" to "总览完成后的正文。","at" to 1))}
            main{refresh.run()}
            assertSame("Completion must keep the existing scroll container",original,pageScroll())
            assertTrue(texts(original).any{it.text.toString()=="总览完成后的正文。"})
        } finally {AiTasks.active.remove("$id:analysis")}
    }
    fun testStreamingCompletionKeepsTheAnswerViewAndTypography()=checkStreamingCompletion("success")
    fun testStreamingFailureKeepsTheAnswerAndShowsRetry()=checkStreamingCompletion("failure")
    fun testStreamingCancellationKeepsTheAnswerAndShowsRetry()=checkStreamingCompletion("cancel")
    private fun checkStreamingCompletion(outcome:String) {
        val release=java.util.concurrent.CountDownLatch(1)
        val started=java.util.concurrent.CountDownLatch(1)
        val answer="连续显示的回答正文。"
        val engine=AiEngine(s){_,_,delta->
            delta("{\"answer\":\"$answer\"}");started.countDown()
            check(release.await(10,java.util.concurrent.TimeUnit.SECONDS))
            if(outcome=="failure")throw IllegalStateException("测试网络中断")
            if(outcome=="cancel"){AiTasks.stop("$id:c1");throw java.util.concurrent.CancellationException("测试停止")}
            obj("answer" to answer).toString()
        }
        main{MainActivity::class.java.getDeclaredField("engine").apply{isAccessible=true}.set(activity,engine)}
        chat()
        val generate=MainActivity::class.java.getDeclaredMethod("generate",String::class.java,String::class.java,String::class.java,String::class.java,Boolean::class.javaPrimitiveType,String::class.java).apply{isAccessible=true}
        try {
            main{generate.invoke(activity,id,"book","c1","讲解",false,null)}
            assertTrue(started.await(5,java.util.concurrent.TimeUnit.SECONDS))
            waitText(answer+"▍")
            val view=texts(activity.window.decorView).first{it.text.toString()==answer+"▍"}
            val size=view.textSize
            release.countDown()
            waitText(answer)
            val finished=texts(activity.window.decorView).first{it.text.toString()==answer}
            assertSame("Finishing must retain the streamed answer",view,finished)
            assertEquals(size,finished.textSize,0.01f)
            assertTrue(texts(finished.parent as View).any{it.contentDescription=="复制"})
            assertTrue(texts(finished.parent as View).filter{it.text.toString()=="正在生成"}.all{it.visibility==View.GONE})
            if(outcome!="success") {
                assertTrue(texts(finished.parent as View).any{it.text.toString()=="重试"})
                assertFalse(texts(finished.parent as View).any{it.contentDescription=="存为笔记"})
                assertTrue(texts(finished.parent as View).any{it.text.toString().contains(if(outcome=="cancel")"已停止" else "测试网络中断")})
            }
        } finally {release.countDown();for(i in 0..100){if(!AiTasks.active.containsKey("$id:c1"))break;SystemClock.sleep(20)}}
    }
    fun testDiscussionCitationReturnsToPreviousScrollPosition()=checkCitationReturn("chat")
    fun testNoteCitationReturnsToPreviousScrollPosition()=checkCitationReturn("notes")
    private fun fakeEngine() {val field=MainActivity::class.java.getDeclaredField("engine").apply{isAccessible=true};field.set(activity,AiEngine(s){_,_,_->result()})}
    private fun generateForTest(scope:String,conv:String,query:String) {
        MainActivity::class.java.getDeclaredMethod("generate",String::class.java,String::class.java,String::class.java,String::class.java,Boolean::class.javaPrimitiveType,String::class.java).apply{isAccessible=true}
            .invoke(activity,id,scope,conv,query,false,null)
    }
    fun testRetrievalDraftIsNotShownBeforeTheFinalAnswer() {
        val book=s.read(id)
        book.getJSONArray("segments").put(obj("id" to "s1","text" to "补充章节的完整原文。","html" to "<p>补充章节的完整原文。</p>"))
        s.delete(id);s.update(id){o->book.keys().forEach{o.put(it,book.get(it))}}
        val frames=mutableListOf<String>();var calls=0
        AiEngine(s){_,input,delta->
            calls++
            val raw=if(calls==1)obj("answer" to "补查之前的临时草稿","retrieve" to JSONArray().put("s1")).toString() else {
                assertTrue(JSONObject(input).getJSONArray("sources").objects().any{it.optString("id")=="s1"})
                "{\"retrieve\":[],\"answer\":\"最终回答持续展开。\"}"
            }
            raw.chunked(7).forEach(delta)
            raw
        }.reply(id,"chapter:c0","c2","解释",false){frames.add(it)}
        assertEquals(2,calls)
        assertFalse("Retrieval drafts must never replace visible answer text",frames.any{it.contains("临时") || it.contains("补查之前")})
        assertTrue("The final answer should still stream",frames.any{it.startsWith("最终") && it!="最终回答持续展开。"})
        assertEquals("最终回答持续展开。",frames.last())
    }
    fun testAlreadyProvidedSourceDoesNotGenerateTheSameAnswerThreeTimes() {
        var calls=0
        AiEngine(s){_,_,delta->calls++;obj("retrieve" to JSONArray().put("s0"),"answer" to "只需生成一次的回答。").toString().also(delta)}
            .reply(id,"chapter:c0","c2","解释",false){}
        assertEquals("A source already sent in full must not trigger another generation",1,calls)
    }
    fun testRetrievalOnlyForProvidedSourceGetsOneExplicitFinalPass() {
        var calls=0
        AiEngine(s){_,input,_->
            calls++
            if(calls==1)obj("retrieve" to JSONArray().put("s0")).toString() else {
                assertTrue("The follow-up must explicitly forbid more retrieval",JSONObject(input).getBoolean("retrievalComplete"))
                "{\"retrieve\":[],\"answer\":\"根据已有原文直接回答。\"}"
            }
        }.reply(id,"chapter:c0","c2","解释",false){}
        assertEquals("One lookup decision and one final answer, without repeated lookup",2,calls)
        assertEquals("根据已有原文直接回答。",AiEngine.findConversation(s.read(id),"c2").getJSONArray("messages").objects().last().getString("text"))
    }
    fun testLastRetrievalRoundExplicitlyRequestsTheFinalAnswer() {
        val book=s.read(id)
        for(i in 1..2)book.getJSONArray("segments").put(obj("id" to "s$i","text" to "第${i}段额外原文。","html" to "<p>额外原文</p>"))
        s.delete(id);s.update(id){o->book.keys().forEach{o.put(it,book.get(it))}}
        var calls=0
        AiEngine(s){_,input,_->
            calls++
            if(calls<3)obj("retrieve" to JSONArray().put("s$calls")).toString() else {
                assertTrue(JSONObject(input).getBoolean("retrievalComplete"))
                "{\"retrieve\":[],\"answer\":\"补查结束后只显示这一份回答。\"}"
            }
        }.reply(id,"chapter:c0","c2","解释",false){}
        assertEquals(3,calls)
    }
    fun testLegacyAnswerFieldOrderStillCompletesWithoutFlashingDrafts() {
        val frames=mutableListOf<String>()
        AiEngine(s){_,_,delta->
            "{\"answer\":\"兼容旧顺序的最终回答。\",\"retrieve\":[]}".also{it.chunked(5).forEach(delta)}
        }.reply(id,"chapter:c0","c2","解释",false){frames.add(it)}
        assertEquals(listOf("兼容旧顺序的最终回答。"),frames)
    }
    fun testPreviousConversationCannotOverwriteOrStopTheCurrentStream() {
        val releaseA=java.util.concurrent.CountDownLatch(1)
        val releaseB=java.util.concurrent.CountDownLatch(1)
        val advanceB=java.util.concurrent.CountDownLatch(1)
        val engine=AiEngine(s){_,input,delta->
            val a=JSONObject(input).getString("request")=="甲问题"
            val text=if(a)"甲任务" else "乙任务"
            delta("{\"retrieve\":[],\"answer\":\"$text")
            if(!a){check(advanceB.await(15,java.util.concurrent.TimeUnit.SECONDS));delta("继续")}
            check((if(a)releaseA else releaseB).await(15,java.util.concurrent.TimeUnit.SECONDS))
            delta("结束\"}")
            obj("retrieve" to JSONArray(),"answer" to text+(if(a)"" else "继续")+"结束").toString()
        }
        main{MainActivity::class.java.getDeclaredField("engine").apply{isAccessible=true}.set(activity,engine)}
        try {
            chat();main{generateForTest("book","c1","甲问题")};waitText("甲任务▍")
            chat("chapter:c0","c2");main{generateForTest("chapter:c0","c2","乙问题")};waitText("乙任务▍")
            releaseA.countDown()
            for(i in 0..100){if(!AiTasks.active.containsKey("$id:c1"))break;SystemClock.sleep(20)}
            SystemClock.sleep(100);instrumentation.waitForIdleSync()
            assertTrue("The other conversation must not replace this answer",texts(activity.window.decorView).any{it.text.toString()=="乙任务▍"})
            advanceB.countDown();waitText("乙任务继续▍")
            releaseB.countDown();waitText("乙任务继续结束")
        } finally {releaseA.countDown();advanceB.countDown();releaseB.countDown();for(i in 0..100){if(!AiTasks.active.containsKey("$id:c1") && !AiTasks.active.containsKey("$id:c2"))break;SystemClock.sleep(20)}}
    }
    fun testRapidSubmissionIsReservedBeforeTheWorkerStarts() {
        val pool=AiTasks.chat as java.util.concurrent.ThreadPoolExecutor
        val factory=pool.threadFactory
        val keepAlive=pool.getKeepAliveTime(java.util.concurrent.TimeUnit.MILLISECONDS)
        val release=java.util.concurrent.CountDownLatch(1)
        var calls=0
        try {
            pool.setKeepAliveTime(1,java.util.concurrent.TimeUnit.MILLISECONDS)
            for(i in 0..100){if(pool.poolSize==0)break;SystemClock.sleep(10)}
            assertEquals("Test requires no existing workers",0,pool.poolSize)
            pool.threadFactory=java.util.concurrent.ThreadFactory{r->factory.newThread{release.await();r.run()}}
            val engine=AiEngine(s){_,_,_->calls++;obj("answer" to "单次提交完成。").toString()}
            main{MainActivity::class.java.getDeclaredField("engine").apply{isAccessible=true}.set(activity,engine)}
            chat()
            main{generateForTest("book","c1","快速连续点击");generateForTest("book","c1","快速连续点击")}
            assertEquals("A second click must not append another question before task registration",1,texts(activity.window.decorView).count{it.text.toString()=="快速连续点击"})
            release.countDown();waitText("单次提交完成。")
            assertEquals(1,calls)
        } finally {
            pool.threadFactory=factory;pool.setKeepAliveTime(keepAlive,java.util.concurrent.TimeUnit.MILLISECONDS);release.countDown()
            SystemClock.sleep(200);instrumentation.waitForIdleSync()
        }
    }
    private fun shot(name:String){if(name in listOf("preview","home","knowledge"))SystemClock.sleep(3500);val image=instrumentation.uiAutomation.takeScreenshot();File(instrumentation.targetContext.filesDir,"book-space-$name.png").outputStream().use{image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};image.recycle()}
    fun testFixedOverviewReplacesKnowledgeManagement() {
        s.update(id){it.put("bookOverview",obj("text" to "这是一篇固定的全书总览。","at" to 1))}
        main{activity.lecture(id)}
        assertTrue(texts(activity.window.decorView).any{it.text.toString()=="本书总览"})
        assertTrue(texts(activity.window.decorView).any{it.text.toString().contains("这是一篇固定的全书总览。")})
        assertFalse(texts(activity.window.decorView).any{it.text.toString() in listOf("全书脉络","关键概念","更新记录","旧版资料","本书知识")})
        shot("overview")
        chat();assertFalse(texts(activity.window.decorView).any{it.text.toString()=="整理"})
    }
    fun testOldCompletedBookGeneratesOnlyOnceAndChatUsesOverview() {
        s.update(id){it.put("analysisPaused",false)}
        val old=s.read(id);var calls=0
        val engine=AiEngine(s){sys,input,_->
            calls++;assertTrue(JSONObject(input).getJSONArray("sources").length()>0)
            assertFalse(sys.contains("点击页面上方「整理」"))
            obj("answer" to "总览：结构、内容与核心观点。").toString()
        }
        engine.analyze(id)
        val saved=s.read(id);assertEquals("总览：结构、内容与核心观点。",saved.getJSONObject("bookOverview").getString("text"))
        assertEquals(old.getJSONArray("notes").toString(),saved.getJSONArray("notes").toString())
        engine.analyze(id);assertEquals(1,calls)
        AiEngine(s){sys,input,_->
            val ctx=JSONObject(input);assertEquals("总览：结构、内容与核心观点。",ctx.getString("bookOverview"));assertFalse(ctx.has("bookKnowledge"));assertFalse(sys.contains("点击页面上方「整理」"))
            obj("answer" to "正常讨论").toString()
        }.reply(id,"book","c1","聊聊",false){}
        assertEquals(saved.getJSONObject("bookOverview").toString(),s.read(id).getJSONObject("bookOverview").toString())
    }
    fun testFailedOverviewCanRetryWithoutTouchingLegacyContent() {
        s.update(id){it.put("analysisPaused",false)}
        AiEngine(s){_,_,_->throw IllegalStateException("测试网络中断")}.analyze(id)
        assertFalse(s.read(id).has("bookOverview"))
        assertTrue(s.read(id).optString("status").contains("测试网络中断"))
        AiEngine(s){_,_,_->obj("answer" to "重试成功的总览").toString()}.analyze(id)
        assertEquals("重试成功的总览",s.read(id).getJSONObject("bookOverview").getString("text"))
        assertEquals("旧版全书讲解",s.read(id).getString("lectureDoc"))
    }
    fun testMissingConfigurationWaitsAndCancellationAllowsRetry() {
        s.update(id){it.put("analysisPaused",false)}
        s.update("config"){it.remove("encryptedKey")}
        var calls=0
        AiEngine(s){_,_,_->calls++;error("Unexpected transport")}.analyze(id)
        assertEquals(0,calls);assertFalse(s.read(id).has("bookOverview"))
        assertEquals("等待接口配置",s.read(id).getString("status"))
        main{activity.lecture(id)};assertTrue(texts(activity.window.decorView).any{it.text.toString()=="配置 AI 接口"})
        s.update("config"){it.put("encryptedKey","fixture")}
        AiEngine(s){_,_,_->AiTasks.stop("$id:analysis");obj("answer" to "被取消的内容").toString()}.analyze(id)
        assertFalse(s.read(id).has("bookOverview"))
        AiEngine(s){_,_,_->obj("answer" to "取消后重试成功").toString()}.analyze(id)
        waitText("本书总览");waitText("取消后重试成功")
    }
    fun testLateResultCannotOverwriteFirstSavedOverview() {
        s.update(id){it.put("analysisPaused",false)}
        val engine=AiEngine(s){_,_,_->
            s.update(id){it.put("bookOverview",obj("text" to "首先保存的总览","at" to 1))}
            obj("answer" to "迟到的结果").toString()
        }
        engine.analyze(id)
        assertEquals("首先保存的总览",s.read(id).getJSONObject("bookOverview").getString("text"))
    }
    fun testCancellationWhileWaitingForStoreLockDoesNotSaveOverview() {
        s.update(id){it.put("analysisPaused",false)}
        val ready=java.util.concurrent.CountDownLatch(1)
        val release=java.util.concurrent.CountDownLatch(1)
        val engine=AiEngine(s){_,_,_->ready.countDown();check(release.await(5,java.util.concurrent.TimeUnit.SECONDS));obj("answer" to "不应保存的结果").toString()}
        val worker=Thread{engine.analyze(id)}
        worker.start();assertTrue(ready.await(5,java.util.concurrent.TimeUnit.SECONDS))
        synchronized(s) {
            release.countDown()
            for(i in 0..100){if(worker.state==Thread.State.BLOCKED)break;SystemClock.sleep(10)}
            assertEquals(Thread.State.BLOCKED,worker.state)
            AiTasks.stop("$id:analysis")
        }
        worker.join(5000);assertFalse(worker.isAlive)
        assertFalse("Cancelled commit must not lock an overview",s.read(id).has("bookOverview"))
    }
    fun testOrdinaryAnswerCannotSilentlyWriteKnowledgeOrLegacyMemory(){
        val engine=AiEngine(s){_,_,_->obj("answer" to "正常回答","lectureUpdate" to obj("mode" to "replace","content" to "未经确认的新知识"),"memoryProposal" to obj("content" to "隐式记忆","reason" to "自动整理"),"explanationUpdate" to "不应另存的讲解").toString()}
        engine.reply(id,"book","c1","继续讨论",false){}
        val b=s.read(id);assertEquals("旧版全书讲解",b.getString("lectureDoc"));assertEquals(0,b.optInt("knowledgeVersion"));assertEquals(0,b.getJSONArray("proposals").length())
    }
    fun testOpeningChapterDoesNotAutomaticallyRequestAnAnswer(){chat("chapter:c0","c2",true);assertEquals(0,AiEngine.findConversation(s.read(id),"c2").getJSONArray("messages").length());assertFalse(AiTasks.active.containsKey("$id:c2"));assertFalse(texts(activity.window.decorView).any{it.text.toString()=="已保存讲解"})}

    fun testFailedOrganizeKeepsKnowledgeAndDraft(){
        val engine=AiEngine(s){_,_,_->throw IllegalStateException("测试网络失败")};val old=BookKnowledge.entries(s.read(id)).toString()
        try{engine.organize(id,"c1");fail("Expected failure")}catch(_:IllegalStateException){}
        assertEquals(old,BookKnowledge.entries(s.read(id)).toString());assertEquals("尚未发送的草稿",AiEngine.findConversation(s.read(id),"c1").getString("draft"))
    }


    fun testDiscussionOptionsKeepsImmediateDraft(){
        chat();main{val input=texts(activity.window.decorView).filterIsInstance<EditText>().first();input.setText("刚输入还没防抖保存的内容");action("讨论选项").performClick()}
        instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK);instrumentation.waitForIdleSync()
        assertEquals("刚输入还没防抖保存的内容",texts(activity.window.decorView).filterIsInstance<EditText>().first().text.toString())
    }
    fun testSavedAnswerBecomesReadableNoteAndKeepsItsDiscussion(){
        chat();main{action("存为笔记").performClick()}
        val note=s.read(id).getJSONArray("notes").objects().last();assertEquals("理解与责任并不冲突。",note.getString("text"));assertEquals("c1",note.getString("conversation"));assertEquals("s0",note.getJSONArray("sources").getString(0))
        main{action("更多").performClick()};quoteAction("本书笔记");openNote(note.getString("id"))
        // The note keeps the answer's inline source link instead of a list of loose references.
        val body=texts(activity.window.decorView).single{it.tag=="note-body"}
        assertEquals("理解与责任并不冲突。",body.text.toString())
        val spans=(body.text as android.text.Spanned).getSpans(0,body.text.length,android.text.style.ClickableSpan::class.java)
        assertEquals(1,spans.size)
        assertTrue(body is EditText && body.keyListener!=null)
        assertFalse(texts(activity.window.decorView).any{it.text.toString().contains("关联段落")})
        SystemClock.sleep(600);shot("note-link")
        main{action("更多笔记操作").performClick()};quoteAction("来源讨论")
        assertEquals("c1",s.read(id).optString("lastConversation"))
        assertTrue(texts(activity.window.decorView).any{it.text.toString()=="理解与责任冲突吗？"})
        main{activity.onBackPressed()}
        assertEquals("理解与责任并不冲突。",texts(activity.window.decorView).single{it.tag=="note-body"}.text.toString())
    }

    fun testEditedNoteKeepsItsParagraphsAsTheWayBack(){
        chat();main{action("存为笔记").performClick()}
        s.update(id){b->b.getJSONArray("notes").objects().last().put("text","我自己改过的笔记")}
        main{action("更多").performClick()};quoteAction("本书笔记")
        openNote(s.read(id).getJSONArray("notes").objects().last().getString("id"))
        assertTrue(texts(activity.window.decorView).any{it.text.toString()=="我自己改过的笔记"})
        main{action("更多笔记操作").performClick()};quoteAction("原文 ↗ 关联段落")
        assertEquals("s0",s.read(id).getJSONObject("position").optString("segment"))
        main{activity.onBackPressed()}
        assertEquals("我自己改过的笔记",texts(activity.window.decorView).single{it.tag=="note-body"}.text.toString())
    }

    fun testNoteSavedBeforeMarkersStillLinksItsAnswer(){
        s.update(id){b->b.getJSONArray("notes").put(obj("id" to "legacy","text" to "理解与责任并不冲突。","sources" to JSONArray().put("s0"),"scopeTitle" to "讨论摘记","conversation" to "c1","message" to "a1","created" to 5,"updated" to 5))}
        chat();main{action("更多").performClick()};quoteAction("本书笔记")
        openNote("legacy")
        val body=texts(activity.window.decorView).single{it.tag=="note-body"}
        assertEquals("理解与责任并不冲突。",body.text.toString())
        assertEquals(1,(body.text as android.text.Spanned).getSpans(0,body.text.length,android.text.style.ClickableSpan::class.java).size)
        assertFalse(texts(activity.window.decorView).any{it.text.toString().contains("关联段落")})
        main {
            val x=body.layout.getPrimaryHorizontal(2)+body.totalPaddingLeft
            val y=(body.layout.getLineTop(0)+body.layout.getLineBottom(0))/2f+body.totalPaddingTop
            val now=SystemClock.uptimeMillis()
            body.dispatchTouchEvent(android.view.MotionEvent.obtain(now,now,android.view.MotionEvent.ACTION_DOWN,x,y,0))
            body.dispatchTouchEvent(android.view.MotionEvent.obtain(now,now+60,android.view.MotionEvent.ACTION_UP,x,y,0))
        }
        quoteAction("关闭")
        assertEquals("理解与责任并不冲突。",body.text.toString())
    }

    fun testCancelledOrganizeDoesNotWriteKnowledge(){
        val engine=AiEngine(s){_,_,_->AiTasks.stop("$id:organize");result()}
        try{engine.organize(id,"c1");fail("Expected cancellation")}catch(_:java.util.concurrent.CancellationException){}
        assertEquals(0,s.read(id).optInt("knowledgeVersion"));assertFalse(s.read(id).has("knowledgeDraft"));assertEquals("尚未发送的草稿",AiEngine.findConversation(s.read(id),"c1").getString("draft"))
    }
    fun testSwitchingToCurrentPageWaitsForReaderPagination(){
        chat();main{action("更多").performClick()};quoteAction("切换范围")
        var target:android.view.accessibility.AccessibilityNodeInfo?=null
        for(i in 0..50){target=instrumentation.uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText("当前页")?.firstOrNull{it.isClickable};if(target!=null)break;SystemClock.sleep(50)}
        assertNotNull(target);assertTrue(target!!.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK))
        for(i in 0..120){instrumentation.waitForIdleSync();if(s.read(id).getJSONObject("scopes").keys().asSequence().any{it.startsWith("page:")})return;SystemClock.sleep(50)}
        fail("Selecting current page should wait for real pagination and enter a page discussion")
    }

    fun testBookSpaceReusesExistingStyleAndCrossScopeHistory(){
        s.update(id){b->AiEngine.findConversation(b,"c2").getJSONArray("messages").put(obj("role" to "user","text" to "章节问题"))}
        main{activity.lecture(id)};assertTrue(texts(activity.window.decorView).any{it.text.toString()=="本书总览"});assertTrue(texts(activity.window.decorView).any{it.text.toString()=="总览"});shot("home")
        chat()
        val method=MainActivity::class.java.getDeclaredMethod("conversationHistory",String::class.java,String::class.java).apply{isAccessible=true}
        main{method.invoke(activity,id,"*")}
        var drawer:View=texts(activity.window.decorView).single{it.text.toString()=="伴读"}
        while(drawer !is ConversationHistoryDrawer)drawer=drawer.parent as View
        assertTrue(texts(drawer).any{it.text.toString()=="理解与责任冲突吗？"})
        val chapterConversation=texts(drawer).single{it.text.toString()=="章节问题"}
        assertEquals(2,s.read(id).getJSONArray("conversations").length())
        main{chapterConversation.performClick()}
        val saved=s.read(id)
        assertEquals("c2",saved.optString("lastConversation"))
        assertEquals("chapter:c0",AiEngine.findConversation(saved,"c2").getString("scope"))
        assertEquals("尚未发送的草稿",AiEngine.findConversation(saved,"c1").getString("draft"))
    }
}

