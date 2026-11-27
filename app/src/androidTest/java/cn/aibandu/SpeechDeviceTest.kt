package cn.aibandu

import android.app.AlertDialog
import android.os.SystemClock
import android.test.ActivityInstrumentationTestCase2
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@Suppress("DEPRECATION")
class SpeechDeviceTest:ActivityInstrumentationTestCase2<MainActivity>(MainActivity::class.java) {
    private val id="book:tts-device-test"
    private lateinit var old:JSONObject
    private var dialog:AlertDialog?=null
    private fun nodes(v:View):List<View> = listOf(v)+if(v is ViewGroup)(0 until v.childCount).flatMap{nodes(v.getChildAt(it))}else emptyList()
    private fun main(f:()->Unit){var error:Throwable?=null;instrumentation.runOnMainSync{try{f()}catch(t:Throwable){error=t}};instrumentation.waitForIdleSync();error?.let{throw it}}
    private fun js(reader:ReaderView,code:String):String {
        val latch=CountDownLatch(1)
        var result=""
        main{reader.evaluateJavascript(code){result=it;latch.countDown()}}
        assertTrue("Reader JavaScript did not respond",latch.await(10,TimeUnit.SECONDS))
        return result
    }
    private fun json(reader:ReaderView,code:String)=JSONObject(JSONTokener(js(reader,"JSON.stringify($code)")).nextValue().toString())
    private fun markerVisible(reader:ReaderView)=js(reader,"(()=>{const marker=document.getElementById('speech-marker');return !!marker && marker.children.length>0;})()")=="true"
    private fun waitFor(message:String,f:()->Boolean){for(i in 0..100){instrumentation.waitForIdleSync();if(f())return;SystemClock.sleep(80)};fail(message+"; state="+SpeechService.state)}
    override fun setUp(){super.setUp();val s=Store.get(activity);old=s.config();if(SpeechSettings.from(old).customUrl.startsWith("https://localhost:"))old.remove("tts");s.delete(id)
        val b=obj("id" to id,"title" to "语音验证书","segments" to JSONArray().put(obj("id" to "s0","text" to "第一段正文，用来验证朗读。".repeat(30))).put(obj("id" to "s1","text" to "第二段正文。")),"chapters" to JSONArray().put(obj("id" to "c0","title" to "第一章","start" to 0,"end" to 2,"depth" to 0)),"locations" to JSONObject(),"position" to obj("segment" to "s0","offset" to 3),"conversations" to JSONArray(),"notes" to JSONArray(),"scopes" to JSONObject(),"analysisComplete" to true,"analysisPaused" to true,"status" to "就绪","bookOverview" to obj("text" to "**总览**内容。"))
        s.update(id){o->b.keys().forEach{o.put(it,b.get(it))}};main{activity.shelf()}
    }
    override fun tearDown(){try{main{SpeechService.command(activity,SpeechService.STOP);dialog?.dismiss();activity.shelf()};SystemClock.sleep(150);Store.get(activity).delete(id);Store.get(activity).update("config"){o->o.keys().asSequence().toList().forEach{o.remove(it)};old.keys().forEach{o.put(it,old.get(it))}}}finally{super.tearDown()}}
    fun testTtsServiceIsRegisteredForMediaPlayback() {
        val info=activity.packageManager.getServiceInfo(android.content.ComponentName(activity,"cn.aibandu.SpeechService"),0)
        assertFalse(info.exported)
        if(android.os.Build.VERSION.SDK_INT>=29)assertEquals(android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,info.foregroundServiceType)
    }
    fun testOverviewHasReadAloudEntry() {
        main{activity.lecture(id)}
        assertTrue("总览应可直接朗读",nodes(activity.window.decorView).filterIsInstance<Button>().any{it.text.toString()=="朗读总览"})
    }
    fun testContinuingSpeechKeepsPreviouslyVisibleBook()=fixture{_->
        val otherId="book:tts-return-target";val store=Store.get(activity)
        val other=JSONObject(store.read(id).toString()).put("id",otherId).put("title","返回目标总览")
        store.update(otherId){o->other.keys().forEach{o.put(it,other.get(it))}}
        try {
            main{activity.lecture(otherId);SpeechService.startBook(activity,id,"正在朗读的书",obj("segment" to "s0","offset" to 0))}
            waitFor("Book speech did not start"){SpeechService.state.status=="playing"}
            main{nodes(activity.window.decorView).filterIsInstance<Button>().single{it.contentDescription=="断点续听" && it.text.toString()!="听"}.performClick()}
            assertTrue("Return must restore the book visible before the spoken original",nodes(activity.window.decorView).filterIsInstance<TextView>().any{it.text.toString()=="返回目标总览"})
        }finally{main{activity.shelf()};store.delete(otherId)}
    }
    private fun fixture(test:(SpeechHttpsFixture)->Unit) {
        SpeechHttpsFixture(instrumentation.context).use{f->
            Store.get(activity).update("config"){it.put("tts",SpeechSettings(customUrl=f.endpoint,encryptedKey=KeyVault.encrypt("fixture-key")).toJson())}
            try{test(f)}finally{main{SpeechService.command(activity,SpeechService.STOP)};waitFor("Service failed to stop"){!SpeechService.state.active}}
        }
    }
    private fun start(text:String="first chunk.\nsecond chunk.\nlast chunk.") {main{SpeechService.startAnswer(activity,"fixture-answer","Fixture",text)}}
    fun testCloudPlaybackPauseResumeAndNoKeyOnAudioDownload()=fixture{f->
        start();waitFor("Cloud audio not playing: ${SpeechService.state}"){SpeechService.state.status=="playing"}
        assertTrue(f.calls.first().authorization=="Bearer fixture-key")
        assertTrue(f.calls.filter{it.path=="/audio.wav"}.all{it.authorization.isEmpty()})
        main{SpeechService.command(activity,SpeechService.PAUSE)};assertEquals("paused",SpeechService.state.status)
        SystemClock.sleep(450);assertEquals(0,SpeechService.state.index)
        main{SpeechService.command(activity,SpeechService.PLAY)};waitFor("Resume failed"){SpeechService.state.status=="playing"}
        main{SpeechService.command(activity,SpeechService.NEXT)};waitFor("Next chunk failed"){SpeechService.state.index==1 && SpeechService.state.status=="playing"}
        main{SpeechService.command(activity,SpeechService.PREVIOUS)};waitFor("Previous chunk failed"){SpeechService.state.index==0 && SpeechService.state.status=="playing"}
    }
    fun testPauseWhileLoadingNeverAutoplaysAndCanResume()=fixture{f->
        f.delay=700;start();waitFor("Request not started"){f.calls.isNotEmpty()}
        main{SpeechService.command(activity,SpeechService.PAUSE)}
        SystemClock.sleep(1300);assertEquals("paused",SpeechService.state.status)
        main{SpeechService.command(activity,SpeechService.PLAY)};waitFor("Paused download cannot resume"){SpeechService.state.status=="playing"}
    }
    fun testStopCancelsLateAudioAndClearsCache()=fixture{f->
        f.delay=700;start();waitFor("Request not started"){f.calls.isNotEmpty()}
        main{SpeechService.command(activity,SpeechService.STOP)};SystemClock.sleep(1300)
        assertFalse(SpeechService.state.active)
        assertEquals(0,java.io.File(activity.cacheDir,"speech").listFiles().orEmpty().size)
    }
    fun testReplacementIgnoresOldCallbacks()=fixture{f->
        f.delay=600;start("old text.");waitFor("Old request not started"){f.calls.isNotEmpty()}
        main{SpeechService.startAnswer(activity,"replacement","Replacement","new text.")}
        waitFor("Replacement audio not playing"){SpeechService.state.source=="replacement" && SpeechService.state.status=="playing"}
        assertEquals("new text.",SpeechService.state.text)
    }
    fun testCloudErrorIsVisibleAndRetryWorks()=fixture{f->
        f.reject=true;start();waitFor("HTTP error not shown"){SpeechService.state.status=="error"}
        assertTrue(SpeechService.state.error.contains("401"));assertFalse(SpeechService.state.error.contains("fixture-key"))
        f.reject=false;main{SpeechService.command(activity,SpeechService.PLAY)};waitFor("Retry did not play"){SpeechService.state.status=="playing"}
    }
    fun testSynthesisDeadlineStopsContinuouslyDrippingResponse()=fixture{f->
        f.dripDelay=50
        val file=java.io.File(activity.cacheDir,"speech-deadline.mp3");val started=SystemClock.elapsedRealtime()
        try{
            AliyunSpeech.synthesize(SpeechSettings.from(Store.get(activity).config()),"short.",file,CancelToken(),timeoutMs=300)
            fail("A slow but non-stalled response bypassed the total deadline")
        }catch(e:IllegalArgumentException){assertTrue(e.message.orEmpty().contains("超时"))}finally{file.delete()}
        assertTrue("Deadline should interrupt without waiting for per-read timeout",SystemClock.elapsedRealtime()-started<3000)
    }
    fun testLoadingWakeLockIsReleasedOnPauseAndStop()=fixture{f->
        f.delay=2000;start();waitFor("Request never started"){f.calls.isNotEmpty()}
        assertTrue("Loading speech needs a bounded CPU wake lock",shell("dumpsys power").contains("cn.aibandu:synthesis"))
        main{SpeechService.command(activity,SpeechService.PAUSE)}
        assertFalse("Pause must release synthesis wake lock",shell("dumpsys power").contains("cn.aibandu:synthesis"))
        main{SpeechService.command(activity,SpeechService.PLAY)}
        assertTrue("Resuming a download must restore CPU wake lock",shell("dumpsys power").contains("cn.aibandu:synthesis"))
        main{SpeechService.command(activity,SpeechService.STOP)}
        assertFalse(shell("dumpsys power").contains("cn.aibandu:synthesis"))
    }
    fun testCompletedAudioCanReplay()=fixture{_->
        start("short sample.");waitFor("Playback never completed"){SpeechService.state.status=="complete"}
        main{SpeechService.command(activity,SpeechService.PLAY)}
        waitFor("Completed audio could not replay"){SpeechService.state.status=="playing" && SpeechService.state.index==0}
    }
    fun testSettingsFailureCanRetryAfterCorrectingConfiguration()=fixture{f->
        Store.get(activity).update("config"){it.put("tts",SpeechSettings(workspace="invalid/path",encryptedKey=KeyVault.encrypt("fixture-key")).toJson())}
        start();waitFor("Invalid settings not rejected"){SpeechService.state.status=="error"}
        Store.get(activity).update("config"){it.put("tts",SpeechSettings(customUrl=f.endpoint,encryptedKey=KeyVault.encrypt("fixture-key")).toJson())}
        main{SpeechService.command(activity,SpeechService.PLAY)}
        waitFor("Retry after settings correction failed"){SpeechService.state.status=="playing"}
    }
    fun testTwoImmediateStartsOnlyPlayLatest()=fixture{_->
        main{SpeechService.startAnswer(activity,"first","First","first.");SpeechService.startAnswer(activity,"last","Last","last.")}
        waitFor("Rapid starts lost the newest request"){SpeechService.state.source=="last" && SpeechService.state.status=="playing"}
        assertEquals("last.",SpeechService.state.text)
    }
    fun testStopThenImmediateRestartRetainsLatestSession()=fixture{_->
        start();waitFor("Initial playback failed"){SpeechService.state.status=="playing"}
        main{SpeechService.command(activity,SpeechService.STOP);SpeechService.startAnswer(activity,"after-stop","After stop","new audio.")}
        waitFor("Stop swallowed the next playback request"){SpeechService.state.source=="after-stop" && SpeechService.state.status=="playing"}
    }
    fun testStopBeforeServiceStartsRevokesPendingPlayback()=fixture{f->
        main{SpeechService.startAnswer(activity,"cancel-before-start","Cancelled","never speak.");SpeechService.command(activity,SpeechService.STOP)}
        SystemClock.sleep(1000)
        assertFalse("Stopping must revoke queued starts",SpeechService.state.active)
        assertTrue("A cancelled start must not send text",f.calls.isEmpty())
    }
    fun testLateSystemInitializationCannotDuplicateCloudRequest()=fixture{f->
        val previous=shell("settings get secure tts_default_synth")
        try {
            shell("settings put secure tts_default_synth cn.aibandu.test")
            Store.get(activity).update("config"){it.put("tts",SpeechSettings(engine="system").toJson())}
            start("old system text.")
            waitFor("System initialization never began"){
                val field=SpeechService::class.java.getDeclaredField("instance").apply{isAccessible=true};val service=field.get(null)
                service!=null && SpeechService::class.java.getDeclaredField("system").apply{isAccessible=true}.get(service)!=null
            }
            f.delay=700
            Store.get(activity).update("config"){it.put("tts",SpeechSettings(customUrl=f.endpoint,encryptedKey=KeyVault.encrypt("fixture-key")).toJson())}
            main{SpeechService.startAnswer(activity,"new-cloud","New cloud","only once.")}
            waitFor("Cloud replacement did not play"){SpeechService.state.source=="new-cloud" && SpeechService.state.status=="playing"}
            SystemClock.sleep(1000)
            assertEquals("Old system initialization duplicated cloud synthesis",1,f.calls.count{it.path=="/synthesis"})
        }finally{if(previous=="null")shell("settings delete secure tts_default_synth")else if(previous.matches(Regex("[A-Za-z0-9_.]+")))shell("settings put secure tts_default_synth $previous")}
    }
    fun testBackgroundAndNotificationControls()=fixture{_->
        start();waitFor("Not playing"){SpeechService.state.status=="playing"}
        val notifications=activity.getSystemService(android.app.NotificationManager::class.java).activeNotifications
        val n=notifications.single{it.id==310}.notification
        assertNotNull(n.extras.getParcelable<android.os.Parcelable>(android.app.Notification.EXTRA_MEDIA_SESSION))
        n.actions[1].actionIntent.send();waitFor("Notification pause failed"){SpeechService.state.status=="paused"}
        main{activity.finish()};waitFor("Activity did not finish"){activity.isDestroyed}
        assertTrue(SpeechService.state.active)
        val paused=instrumentation.targetContext.getSystemService(android.app.NotificationManager::class.java).activeNotifications.single{it.id==310}.notification
        paused.actions[1].actionIntent.send();waitFor("Background resume failed"){SpeechService.state.status=="playing"}
        paused.actions[3].actionIntent.send();waitFor("Notification stop failed"){!SpeechService.state.active}
    }
    fun testVoiceSettingsPreserveChatKeyAndSupportSystemEngine() {
        val s=Store.get(activity);s.update("config"){it.put("encryptedKey","original-chat-key");it.put("tts",SpeechSettings(workspace="original-space",encryptedKey=KeyVault.encrypt("old-tts-key")).toJson())}
        main{dialog=SpeechUi(activity,s,{null}){_,_,_->}.settings()}
        val views=nodes(dialog!!.window!!.decorView)
        val key=views.filterIsInstance<EditText>().single{it.contentDescription=="TTS API Key"}
        assertEquals("",key.text.toString())
        main{views.filterIsInstance<android.widget.RadioButton>().single{it.text=="系统 TTS"}.performClick();views.filterIsInstance<Button>().single{it.text=="保存"}.performClick()}
        val config=s.config();assertEquals("original-chat-key",config.optString("encryptedKey"))
        assertEquals("system",SpeechSettings.from(config).engine)
        assertEquals("old-tts-key",KeyVault.decrypt(SpeechSettings.from(config).encryptedKey))
    }
    fun testVoiceSettingsKeyboardKeepsSaveAccessible() {
        val store=Store.get(activity);store.update("config"){it.remove("tts")}
        main{dialog=SpeechUi(activity,store,{null}){_,_,_->}.settings()}
        val views=nodes(dialog!!.window!!.decorView)
        main{
            views.filterIsInstance<EditText>().single{it.contentDescription=="百炼业务空间 ID"}.setText("test-space")
            val key=views.filterIsInstance<EditText>().single{it.contentDescription=="TTS API Key"};key.setText("fixture-only-key");key.requestFocus()
            activity.getSystemService(android.view.inputmethod.InputMethodManager::class.java).showSoftInput(key,android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
        }
        waitFor("Keyboard did not open"){
            val rect=android.graphics.Rect();dialog!!.window!!.decorView.getWindowVisibleDisplayFrame(rect)
            rect.height()<activity.resources.displayMetrics.heightPixels*0.8
        }
        val save=views.filterIsInstance<Button>().single{it.text=="保存"};val visible=android.graphics.Rect()
        assertTrue(save.getGlobalVisibleRect(visible));assertEquals("Save clipped by keyboard",save.height,visible.height())
        val screenshot=instrumentation.uiAutomation.takeScreenshot();java.io.File(activity.filesDir,"tts-settings.png").outputStream().use{screenshot.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};screenshot.recycle()
        main{save.performClick()}
        assertEquals("fixture-only-key",KeyVault.decrypt(SpeechSettings.from(store.config()).encryptedKey))
        assertEquals("test-space",SpeechSettings.from(store.config()).workspace)
    }
    fun testReaderMenuStartsFromVisiblePositionAndKeepsReadingState()=fixture{_->
        main{activity.read(id)};waitFor("Reader not ready"){nodes(activity.window.decorView).filterIsInstance<ReaderView>().single().ready}
        val before=Store.get(activity).read(id).getJSONObject("position").toString()
        main{nodes(activity.window.decorView).filterIsInstance<ReaderChrome>().single().showControls(true);nodes(activity.window.decorView).filterIsInstance<Button>().single{it.contentDescription=="阅读工具"}.performClick()}
        waitFor("Read aloud menu entry missing"){instrumentation.uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText("朗读正文")?.isNotEmpty()==true}
        val item=instrumentation.uiAutomation.rootInActiveWindow.findAccessibilityNodeInfosByText("朗读正文").first{it.isClickable};item.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)
        waitFor("Book did not start"){SpeechService.state.status=="playing"}
        assertEquals("s0",SpeechService.state.segment)
        assertEquals(JSONObject(before).optInt("offset"),SpeechService.state.offset)
        assertEquals(before,Store.get(activity).read(id).getJSONObject("position").toString())
        assertTrue(instrumentation.uiAutomation.rootInActiveWindow.findAccessibilityNodeInfosByText("朗读播放").none{it.text?.toString()=="朗读播放"})
        assertTrue(nodes(activity.window.decorView).any{it.contentDescription=="暂停朗读"})
    }
    private fun shell(command:String):String=instrumentation.uiAutomation.executeShellCommand(command).use{android.os.ParcelFileDescriptor.AutoCloseInputStream(it).bufferedReader().readText().trim()}
    fun testSystemEnginePauseAndSwitchRejectsOldUtterance() {
        val previous=shell("settings get secure tts_default_synth")
        try {
            shell("settings put secure tts_default_synth cn.aibandu.test")
            Store.get(activity).update("config"){it.put("tts",SpeechSettings(engine="system").toJson())}
            start("第一段系统朗读。\n第二段系统朗读。")
            waitFor("System engine did not play: ${SpeechService.state.error}"){SpeechService.state.status=="playing"}
            main{SpeechService.command(activity,SpeechService.PAUSE)};SystemClock.sleep(3300)
            assertEquals("paused",SpeechService.state.status);assertEquals(0,SpeechService.state.index)
            main{SpeechService.command(activity,SpeechService.PLAY)};waitFor("System engine could not resume"){SpeechService.state.status=="playing"}
            main{SpeechService.command(activity,SpeechService.NEXT)};waitFor("System next did not play"){SpeechService.state.index==1 && SpeechService.state.status=="playing"}
            assertEquals("第二段系统朗读。",SpeechService.state.text)
        }finally{main{SpeechService.command(activity,SpeechService.STOP)};if(previous=="null")shell("settings delete secure tts_default_synth")else if(previous.matches(Regex("[A-Za-z0-9_.]+")))shell("settings put secure tts_default_synth $previous")}
    }
    fun testReaderBottomNotesOpensBookNotes() {
        main{activity.read(id)}
        waitFor("Reader not ready"){nodes(activity.window.decorView).filterIsInstance<ReaderView>().single().ready}
        val chrome=nodes(activity.window.decorView).filterIsInstance<ReaderChrome>().single()
        main{chrome.showControls(true)}
        val notes=nodes(chrome).filterIsInstance<Button>().single{it.contentDescription=="笔记"}
        val topButtons=nodes(notes.parent as View).filterIsInstance<Button>()
        assertEquals("Bottom toolbar has five actions",5,topButtons.size)
        assertEquals("Notes must be the second action",notes,topButtons[1])
        main{notes.performClick()}
        assertTrue("Notes page must open",nodes(activity.window.decorView).none{it is ReaderChrome})
        main{activity.onBackPressed()}
        assertTrue("Back must restore reader",nodes(activity.window.decorView).any{it is ReaderChrome})
    }
    fun testReaderListenReturnsToBreakpointAndOffersReturnAfterPaging()=fixture{_->
        Store.get(activity).update(id){
            it.getJSONArray("segments").getJSONObject(0).put("text","第一段正文，用来验证朗读。".repeat(200))
            it.put("speechPosition",obj("segment" to "s1","offset" to 0))
        }
        main{activity.read(id)}
        waitFor("Reader not ready"){nodes(activity.window.decorView).filterIsInstance<ReaderView>().single().ready}
        val reader=nodes(activity.window.decorView).filterIsInstance<ReaderView>().single()
        val chrome=nodes(activity.window.decorView).filterIsInstance<ReaderChrome>().single()
        main{
            chrome.showControls(true)
            nodes(chrome).filterIsInstance<Button>().single{it.contentDescription=="朗读正文"}.performClick()
        }
        waitFor("Saved speech did not start"){SpeechService.state.segment=="s1" && SpeechService.state.playing}
        waitFor("Pause button missing"){nodes(chrome).any{it.contentDescription=="暂停朗读"}}
        main{nodes(chrome).single{it.contentDescription=="暂停朗读"}.performClick()}
        assertEquals("paused",SpeechService.state.status)
        assertFalse("Reader must hide old speech float",labelVisible())
        var visible=false
        main{reader.positionVisible("s1",0){visible=it}}
        waitFor("Listen must locate saved breakpoint"){visible}
        main{chrome.showControls(false);reader.jump("s0",0)}
        waitFor("Return button missing after paging away"){
            nodes(chrome).any{it.contentDescription=="返回播放位置" && it.visibility==View.VISIBLE}
        }
        main{nodes(chrome).single{it.contentDescription=="返回播放位置"}.performClick()}
        waitFor("Return button did not disappear"){
            nodes(chrome).single{it.contentDescription=="返回播放位置"}.visibility==View.GONE
        }
        visible=false
        main{reader.positionVisible("s1",0){visible=it}}
        waitFor("Return must locate current playback"){visible}
        main{chrome.showControls(true);nodes(chrome).single{it.contentDescription=="朗读正文"}.performClick()}
        waitFor("Listen did not resume"){SpeechService.state.playing}
    }
    fun testSpeechMarkerSurvivesPagingAndTracksPlaybackUntilStop()=fixture{_->
        Store.get(activity).update(id){
            it.getJSONArray("segments").getJSONObject(0).put("text","第一段正文，用来验证朗读。".repeat(200))
        }
        main{activity.read(id)}
        val reader=nodes(activity.window.decorView).filterIsInstance<ReaderView>().single()
        waitFor("Reader not ready"){reader.ready}
        main{SpeechService.startBook(activity,id,"播放标记验证",obj("segment" to "s0","offset" to 0))}
        waitFor("Book playback did not start"){SpeechService.state.status=="playing"}
        main{SpeechService.command(activity,SpeechService.PAUSE)}
        val first=SpeechService.state
        waitFor("Paused playback marker missing"){markerVisible(reader)}
        val position=json(reader,"speechPosition")
        assertEquals(first.segment,position.getString("segment"))
        assertEquals(first.offset,position.getInt("offset"))
        assertEquals(first.text.length,position.getInt("length"))
        val initialPage=json(reader,"capture()").getInt("page")
        main{reader.move(9999)}
        waitFor("Playback marker must leave the viewport after paging away"){
            json(reader,"capture()").getInt("page")>initialPage && !markerVisible(reader)
        }
        val chrome=nodes(activity.window.decorView).filterIsInstance<ReaderChrome>().single()
        waitFor("Return to playback button missing"){
            nodes(chrome).any{it.contentDescription=="返回播放位置" && it.visibility==View.VISIBLE}
        }
        main{nodes(chrome).single{it.contentDescription=="返回播放位置"}.performClick()}
        waitFor("Playback marker did not return"){markerVisible(reader)}
        SystemClock.sleep(2400)
        assertTrue("Playback marker must outlive the temporary jump highlight",markerVisible(reader))
        assertEquals(first.offset,json(reader,"speechPosition").getInt("offset"))
        val screenshot=instrumentation.uiAutomation.takeScreenshot()
        java.io.File(activity.filesDir,"speech-marker.png").outputStream().use{
            screenshot.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)
        }
        screenshot.recycle()
        val pageBeforeNext=json(reader,"capture()").getInt("page")
        main{SpeechService.command(activity,SpeechService.NEXT)}
        waitFor("Next audio chunk did not play"){SpeechService.state.index==first.index+1 && SpeechService.state.status=="playing"}
        main{SpeechService.command(activity,SpeechService.PAUSE)}
        val next=SpeechService.state
        assertTrue("Next chunk must move within this paragraph",next.offset>first.offset)
        waitFor("Playback marker did not follow the next chunk"){
            json(reader,"speechPosition").getInt("offset")==next.offset
        }
        assertEquals("Updating a marker must preserve the page",pageBeforeNext,json(reader,"capture()").getInt("page"))
        assertEquals(next.text.length,json(reader,"speechPosition").getInt("length"))
        main{reader.jump(next.segment,next.offset)}
        waitFor("New playback range is not marked"){markerVisible(reader)}
        main{SpeechService.command(activity,SpeechService.STOP)}
        waitFor("Stopped speech must clear the marker"){
            js(reader,"speechPosition===null && (!document.getElementById('speech-marker') || document.getElementById('speech-marker').children.length===0)")=="true"
        }
    }

    fun testSpeechMarkerKeepsTextAndSelectionAcrossColdLoadAndNightReflow() {
        lateinit var reader:ReaderView
        main{
            reader=ReaderView(activity,Store.get(activity).read(id)){}
            activity.setContentView(reader)
            reader.setSpeechPosition("s0",5,30)
        }
        try {
            waitFor("Cold reader did not finish layout"){reader.ready}
            waitFor("Cold-load playback marker missing"){markerVisible(reader)}
            assertEquals(5,json(reader,"speechPosition").getInt("offset"))
            val before=json(reader,"capture()")
            val source=js(reader,"JSON.stringify(sourceNodes.map(el=>[el.dataset.seg,el.dataset.start,el.textContent,el.childNodes.length]))")
            val selected=js(reader,"(()=>{const n=segments.get('s0')[0].firstChild;getSelection().setBaseAndExtent(n,1,n,8);return getSelection().toString();})()")
            main{reader.setSpeechPosition("s0",12,18)}
            waitFor("Marker did not update beside the selection"){
                json(reader,"speechPosition").getInt("offset")==12
            }
            assertEquals("Playback marking must preserve the selection",selected,js(reader,"getSelection().toString()"))
            assertEquals("Playback marking must preserve pagination",before.getInt("pages"),json(reader,"capture()").getInt("pages"))
            assertEquals("Playback marking must preserve the current page",before.getInt("page"),json(reader,"capture()").getInt("page"))
            assertEquals("Playback marking must preserve original source nodes",source,
                js(reader,"JSON.stringify(sourceNodes.map(el=>[el.dataset.seg,el.dataset.start,el.textContent,el.childNodes.length]))"))
            main{reader.applyPreferences(ReadingPreferences(theme="night",fontSize=25))}
            waitFor("Night reflow did not finish"){reader.ready}
            waitFor("Night reflow lost the playback marker"){markerVisible(reader)}
            assertEquals(12,json(reader,"speechPosition").getInt("offset"))
            assertEquals(18,json(reader,"speechPosition").getInt("length"))
            assertEquals("rgb(34, 40, 49)",JSONTokener(js(reader,"getComputedStyle(document.body).backgroundColor")).nextValue())
            assertEquals("Reflow must preserve original source nodes",source,
                js(reader,"JSON.stringify(sourceNodes.map(el=>[el.dataset.seg,el.dataset.start,el.textContent,el.childNodes.length]))"))
            main{reader.setSpeechPosition("",0,0)}
            waitFor("Clearing the reader marker did not clear its rectangles"){
                js(reader,"speechPosition===null && (!document.getElementById('speech-marker') || document.getElementById('speech-marker').children.length===0)")=="true"
            }
        } finally {
            main{activity.shelf();reader.destroy()}
        }
    }

    fun testAnswerStartsDirectlyAndResumesFromButton()=fixture{_->
        val speech=SpeechUi(activity,Store.get(activity),{null}){_,_,_->}
        try {
            main{speech.answer("direct-answer","回答","直接朗读回答。")}
            waitFor("Answer did not start"){SpeechService.state.status=="playing"}
            assertTrue(nodes(activity.window.decorView).any{it.contentDescription=="暂停朗读"})
            assertTrue(instrumentation.uiAutomation.rootInActiveWindow.findAccessibilityNodeInfosByText("朗读播放").none{it.text?.toString()=="朗读播放"})
            main{SpeechService.command(activity,SpeechService.PAUSE);speech.answer("direct-answer","回答","直接朗读回答。")}
            waitFor("Answer button did not resume"){SpeechService.state.status=="playing"}
        }finally{main{speech.close()}}
    }
    fun testExplicitBookPlaybackUsesNewReadingPosition()=fixture{_->
        val speech=SpeechUi(activity,Store.get(activity),{null}){_,_,_->}
        try {
            main{speech.book(id,"Test",obj("segment" to "s0","offset" to 0))}
            waitFor("Initial book playback failed"){SpeechService.state.status=="playing"}
            main{SpeechService.command(activity,SpeechService.PAUSE)}
            main{speech.book(id,"Test",obj("segment" to "s1","offset" to 0))}
            waitFor("Explicit current-position playback reused an older position"){SpeechService.state.segment=="s1" && SpeechService.state.status=="playing"}
        }finally{main{speech.close()}}
    }
    fun testNightVoiceSettingsHaveDarkInputSurfaces() {
        val colors=ReadingPreferences(theme="night").colors
        main{dialog=SpeechUi(activity,Store.get(activity),{colors}){_,_,_->}.settings()}
        val fields=nodes(dialog!!.window!!.decorView).filterIsInstance<EditText>()
        assertTrue(fields.isNotEmpty())
        fields.forEach{field->
            val fill=(field.background as android.graphics.drawable.GradientDrawable).color!!.defaultColor
            assertEquals("Night input must use dark surface",colors.surfaceInt,fill)
            assertEquals(colors.inkInt,field.currentTextColor)
        }
    }
    private fun labelVisible()=nodes(activity.window.decorView).any{it.contentDescription=="拖动朗读控制条"}
    fun testFloatingLabelAppearsWhileSpeakingAndHidesOnStop()=fixture{_->
        assertFalse("Label must be absent before playback",labelVisible())
        start();waitFor("Not playing"){SpeechService.state.status=="playing"}
        waitFor("Floating label did not appear"){labelVisible()}
        assertTrue("Toggle must be reachable",nodes(activity.window.decorView).any{it.contentDescription=="暂停朗读"})
        main{SpeechService.command(activity,SpeechService.STOP)}
        waitFor("Floating label did not hide"){!labelVisible()}
    }
    fun testFloatingLabelTogglesPlayback()=fixture{_->
        start();waitFor("Not playing"){SpeechService.state.status=="playing"}
        main{nodes(activity.window.decorView).single{it.contentDescription=="暂停朗读"}.performClick()}
        assertEquals("paused",SpeechService.state.status)
        main{nodes(activity.window.decorView).single{it.contentDescription=="继续朗读"}.performClick()}
        waitFor("Floating label could not resume"){SpeechService.state.status=="playing"}
    }
    fun testFloatingLabelRateAppliesLiveWithoutStopping()=fixture{f->
        start();waitFor("Not playing"){SpeechService.state.status=="playing"}
        val before=f.calls.count{it.path=="/synthesis"}
        main{SpeechService.setRate(activity,1.5f)}
        waitFor("Rate was not applied to the live session"){SpeechService.state.rate==1.5f && SpeechService.state.status=="playing"}
        assertEquals(1.5f,SpeechSettings.from(Store.get(activity).config()).rate,0.0001f)
        assertTrue("Old-rate audio must be replaced",f.calls.count{it.path=="/synthesis"}>before)
        assertTrue(SpeechService.state.active)
    }
    fun testFloatingLabelSurvivesPageRebuild()=fixture{_->
        start();waitFor("Not playing"){SpeechService.state.status=="playing"}
        waitFor("Floating label did not appear"){labelVisible()}
        main{activity.shelf()}
        assertTrue("Label must survive show()",labelVisible())
        assertTrue(SpeechService.state.active)
    }
    fun testFloatingListenResumesWithoutOpeningPage()=fixture{_->
        main{activity.read(id)}
        start();waitFor("Not playing"){SpeechService.state.status=="playing"}
        main{SpeechService.command(activity,SpeechService.PAUSE)}
        main{nodes(activity.window.decorView).filterIsInstance<Button>().single{it.text.toString()=="听" && it.contentDescription=="断点续听"}.performClick()}
        waitFor("Listen did not resume"){SpeechService.state.status=="playing"}
        assertTrue(nodes(activity.window.decorView).any{it is ReaderView})
    }
    fun testBookResumeRestoresSavedSpeechPositionAfterStop()=fixture{_->
        val speech=SpeechUi(activity,Store.get(activity),{null}){_,_,_->}
        main{speech.book(id,"Test",obj("segment" to "s1","offset" to 0))}
        waitFor("Not playing"){SpeechService.state.segment=="s1" && SpeechService.state.status=="playing"}
        assertEquals("s1",Store.get(activity).read(id).getJSONObject("speechPosition").getString("segment"))
        main{SpeechService.command(activity,SpeechService.STOP)}
        main{speech.resumeBook(id)}
        waitFor("Saved breakpoint was not restored"){SpeechService.state.segment=="s1" && SpeechService.state.status=="playing"}
    }
    fun testReaderListenKeepsPausedBookPosition()=fixture{_->
        main{activity.read(id)}
        waitFor("Reader not ready"){nodes(activity.window.decorView).filterIsInstance<ReaderView>().single().ready}
        main{SpeechService.startBook(activity,id,"Test",obj("segment" to "s1","offset" to 0))}
        waitFor("Not playing"){SpeechService.state.segment=="s1" && SpeechService.state.status=="playing"}
        main{
            SpeechService.command(activity,SpeechService.PAUSE)
            nodes(activity.window.decorView).filterIsInstance<ReaderChrome>().single().showControls(true)
            nodes(activity.window.decorView).filterIsInstance<Button>().single{it.contentDescription=="朗读正文"}.performClick()
        }
        waitFor("Reader listen restarted at reading position"){SpeechService.state.segment=="s1" && SpeechService.state.status=="playing"}
    }
    fun testFromSentenceStartsAtSentenceBeginningAndContinues()=fixture{_->
        Store.get(activity).update(id){it.getJSONArray("segments").getJSONObject(0).put("text","第一句。第二句继续。第三句。")}
        val speech=SpeechUi(activity,Store.get(activity),{null}){_,_,_->}
        main{speech.fromSentence(id,obj("pieces" to JSONArray().put(obj("id" to "s0","start" to 6,"end" to 8))))}
        waitFor("Sentence did not start"){SpeechService.state.status=="playing"}
        assertEquals(4,SpeechService.state.offset)
        assertTrue(SpeechService.state.text.startsWith("第二句继续。"))
        assertTrue(SpeechService.state.text.contains("第三句。"))
    }
}
