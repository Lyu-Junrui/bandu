package cn.aibandu

import android.test.ActivityInstrumentationTestCase2
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import cn.aibandu.ai.AiEngine
import cn.aibandu.ai.AiTasks
import cn.aibandu.ai.Provider
import cn.aibandu.data.Store
import cn.aibandu.data.obj
import cn.aibandu.discussion.ConversationHistoryDrawer
import cn.aibandu.discussion.DiscussionChrome
import cn.aibandu.reader.ReaderChrome
import cn.aibandu.reader.ReaderView
import cn.aibandu.reader.ReadingPreferences
import cn.aibandu.ui.UiKit
import org.json.JSONArray
import org.json.JSONObject
import android.os.SystemClock
import java.io.File

@Suppress("DEPRECATION")
class UiTest: ActivityInstrumentationTestCase2<MainActivity>(MainActivity::class.java) {
    private fun buttons(view: View): List<Button> = if(view is Button)listOf(view) else if(view is ViewGroup)(0 until view.childCount).flatMap{buttons(view.getChildAt(it))} else emptyList()
    private fun allViews(view: View): List<View> = listOf(view)+if(view is ViewGroup)(0 until view.childCount).flatMap{allViews(view.getChildAt(it))} else emptyList()
    private fun main(action:()->Unit) {
        var failure:Throwable?=null
        instrumentation.runOnMainSync {
            try { action() } catch(error:Throwable) { failure=error }
        }
        instrumentation.waitForIdleSync()
        failure?.let{throw it}
    }
    private fun sheetAction(label:String) {
        for(attempt in 0..60) {
            val action=instrumentation.uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText(label)?.firstOrNull {
                it.isClickable && it.contentDescription?.toString()==label
            }
            if(action!=null) {
                assertTrue(action.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK))
                instrumentation.waitForIdleSync()
                return
            }
            SystemClock.sleep(50)
        }
        fail("Missing sheet action: $label")
    }
    fun testEmptyShelfHasAccessibleActions() {
        val a=activity
        a.runOnUiThread{a.shelf()};instrumentation.waitForIdleSync()
        val actions=buttons(a.window.decorView)
        assertFalse(actions.any{it.text.toString() in listOf("导入","管理","伴读")})
        assertFalse(allViews(a.window.decorView).any{it.contentDescription=="设置"})
        assertTrue(allViews(a.window.decorView).any{it.contentDescription=="搜索书架"})
        assertTrue(allViews(a.window.decorView).any{it.contentDescription=="导入 EPUB"})
        screenshot("empty-shelf")
    }
    fun testShelfListeningBarStaysVisibleWithoutSpeech() {
        val a=activity
        val store=Store.get(instrumentation.targetContext)
        val previous=store.config().opt("lastSpeechBook")
        val render=MainActivity::class.java.getDeclaredMethod("updateListeningBar",SpeechState::class.java).apply{isAccessible=true}
        try {
            store.update("config"){it.remove("lastSpeechBook")}
            main { a.shelf();render.invoke(a,SpeechState()) }
            val play=allViews(a.window.decorView).first{it.contentDescription=="继续朗读"}
            val stop=allViews(a.window.decorView).first{it.contentDescription=="停止朗读"}
            assertTrue(play.isShown)
            assertFalse(play.isEnabled)
            assertFalse(stop.isEnabled)
            assertTrue(textViews(a.window.decorView).any{it.isShown && it.text.toString()=="在阅读页点击听，开始听书"})
            screenshot("shelf-listening-placeholder")
            main { render.invoke(a,SpeechState(source="fixture",title="听书测试",status="playing",total=3)) }
            assertTrue(play.isEnabled)
            assertTrue(stop.isEnabled)
            assertEquals("暂停朗读",play.contentDescription.toString())
            val bar=play.parent as View
            val height=bar.height
            main { render.invoke(a,SpeechState()) }
            assertTrue(bar.isShown)
            assertEquals(height,bar.height)
            assertFalse(play.isEnabled)
            store.update("config"){it.put("lastSpeechBook","book:missing-listening-fixture")}
            main { render.invoke(a,SpeechState()) }
            assertTrue(bar.isShown)
            assertFalse(play.isEnabled)
        } finally {
            store.update("config"){if(previous==null)it.remove("lastSpeechBook") else it.put("lastSpeechBook",previous)}
            main { a.shelf() }
        }
    }
    fun testUnconfiguredProviderDefaultsToDeepseekFlashWithoutSaving() {
        val a=activity;val store=Store.get(instrumentation.targetContext);val original=store.read("config")
        try {
            store.update("config"){cfg->cfg.keys().asSequence().toList().forEach{cfg.remove(it)};cfg.put("manualPreference","简洁")}
            val method=MainActivity::class.java.getDeclaredMethod("aiSettings").apply{isAccessible=true}
            a.runOnUiThread{method.invoke(a)};instrumentation.waitForIdleSync()
            val fields=textViews(a.window.decorView).filterIsInstance<android.widget.EditText>()
            assertEquals("https://api.deepseek.com",fields.first{it.contentDescription=="Base URL"}.text.toString())
            assertEquals("deepseek-flash",fields.first{it.contentDescription=="模型名称"}.text.toString())
            assertEquals("1000000",fields.first{it.contentDescription=="上下文预算（tokens）"}.text.toString())
            assertEquals("简洁",store.config().optString("manualPreference"))
            assertFalse("A default must not create credentials",Provider.configured(store.config()))
            assertFalse("Opening settings must not persist defaults",store.read("config").has("baseUrl"))
        } finally {store.update("config"){cfg->cfg.keys().asSequence().toList().forEach{cfg.remove(it)};original.keys().forEach{cfg.put(it,original.get(it))}}}
    }
    fun testDeepseekPresetFillsFormWithoutSaving() {
        val a=activity;val store=Store.get(instrumentation.targetContext);val original=store.config().toString()
        val method=MainActivity::class.java.getDeclaredMethod("aiSettings").apply{isAccessible=true}
        a.runOnUiThread{method.invoke(a)};instrumentation.waitForIdleSync()
        a.runOnUiThread{buttons(a.window.decorView).first{it.text=="选择 DeepSeek 模型"}.performClick()};instrumentation.waitForIdleSync()
        screenshot("deepseek-models")
        val window=instrumentation.uiAutomation.rootInActiveWindow
        assertTrue(window.findAccessibilityNodeInfosByText("deepseek-chat").isEmpty())
        assertTrue(window.findAccessibilityNodeInfosByText("deepseek-reasoner").isEmpty())
        assertEquals(1,window.findAccessibilityNodeInfosByText("Pro · 深度解读").count{it.isClickable})
        val node=instrumentation.uiAutomation.rootInActiveWindow.findAccessibilityNodeInfosByText("Flash · 日常伴读（推荐）").first{it.isClickable}
        assertTrue(node.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK));instrumentation.waitForIdleSync()
        val fields=textViews(a.window.decorView).filterIsInstance<android.widget.EditText>()
        assertEquals("https://api.deepseek.com",fields.first{it.contentDescription=="Base URL"}.text.toString())
        assertEquals("deepseek-flash",fields.first{it.contentDescription=="模型名称"}.text.toString())
        assertEquals("",fields.first{it.contentDescription=="API Key"}.text.toString())
        assertEquals("Preset must not save or trigger a request",original,store.config().toString())
        screenshot("deepseek-settings")
        a.runOnUiThread{buttons(a.window.decorView).first{it.text=="选择 DeepSeek 模型"}.performClick()};instrumentation.waitForIdleSync()
        val pro=instrumentation.uiAutomation.rootInActiveWindow.findAccessibilityNodeInfosByText("Pro · 深度解读").first{it.isClickable}
        assertTrue(pro.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK));instrumentation.waitForIdleSync()
        assertEquals("deepseek-v4-pro",fields.first{it.contentDescription=="模型名称"}.text.toString())
        assertEquals("1000000",fields.first{it.contentDescription=="上下文预算（tokens）"}.text.toString())
        assertEquals("Preset must not save or trigger a request",original,store.config().toString())
    }
    fun testContextBudgetHasNoFixedMaximum() {
        val a=activity;val store=Store.get(instrumentation.targetContext);val original=store.config()
        try {
            store.update("config"){it.remove("encryptedKey")}
            val method=MainActivity::class.java.getDeclaredMethod("aiSettings").apply{isAccessible=true}
            a.runOnUiThread{method.invoke(a)};instrumentation.waitForIdleSync()
            val fields=textViews(a.window.decorView).filterIsInstance<android.widget.EditText>()
            val huge="999999999999999999999999"
            a.runOnUiThread{
                fields.first{it.contentDescription=="Base URL"}.setText("https://fixture.invalid")
                fields.first{it.contentDescription=="模型名称"}.setText("fixture")
                fields.first{it.contentDescription=="上下文预算（tokens）"}.setText(huge)
                buttons(a.window.decorView).first{it.text=="保存设置"}.performClick()
            };instrumentation.waitForIdleSync()
            assertEquals(huge,store.config().optString("budget"))
        } finally {store.update("config"){cfg->cfg.keys().asSequence().toList().forEach{cfg.remove(it)};original.keys().forEach{cfg.put(it,original.get(it))}}}
    }
    fun testSettingsMenuSeparatesFeatureEntriesAndReturnsToMenu() {
        val a = activity
        val method = MainActivity::class.java.getDeclaredMethod("settings").apply { isAccessible = true }
        main { method.invoke(a) }
        screenshot("settings-reference")
        val views = allViews(a.window.decorView)
        val labels = textViews(a.window.decorView).map { it.text.toString() }
        val featureNames = listOf("AI 配置", "语音朗读 · TTS", "阅读外观", "数据备份")
        val entries = featureNames.map { name ->
            assertTrue("Missing settings entry: $name", labels.contains(name))
            views.filterIsInstance<Button>().single { it.contentDescription?.toString() == name }
        }
        assertTrue("Descriptive copy must not clutter the menu", labels.none {
            it.contains("所有配置只保存在本机") || it.contains("接口地址、模型") ||
                it.contains("当前 ·") || it.contains("伴读 0.16") || it == "功能设置"
        })
        assertTrue("The landing menu must not inline the AI form", views.filterIsInstance<android.widget.EditText>().isEmpty())
        val title = textViews(a.window.decorView).single { it.isShown && it.text.toString() == "设置" }
        val toolbarViews = allViews(title.parent as View)
        assertFalse("Settings toolbar must contain only the back action", toolbarViews.any {
            it.isShown && (it.contentDescription?.toString() == "断点续听" ||
                (it as? android.widget.TextView)?.text?.toString() == "断点续听")
        })
        val density = a.resources.displayMetrics.density
        val ui = UiKit(a)
        entries.forEach { entry ->
            assertTrue("Feature entries need a 48dp touch target", entry.height >= (48 * density).toInt())
            assertFalse("Settings labels use regular weight", entry.typeface.isBold)
            val expectedSize = android.util.TypedValue.applyDimension(
                android.util.TypedValue.COMPLEX_UNIT_SP, 18f * ui.settingsScale, a.resources.displayMetrics)
            assertEquals("Settings labels follow the reference width", expectedSize, entry.textSize, 0.1f)
            assertEquals(UiKit.SETTINGS_INK, entry.currentTextColor)
            assertEquals(ui.settingsDp(19f), entry.paddingStart)
            assertEquals(ui.settingsDp(17f), entry.paddingEnd)
            assertTrue(entry.height >= ui.settingsDp(65.4f))
            assertEquals(ui.settingsDp(16f), entry.compoundDrawablesRelative[2].bounds.width())
            assertNull("Settings rows omit leading icons", entry.compoundDrawablesRelative[0])
        }
        assertSame("AI and speech settings share a group", entries[0].parent, entries[1].parent)
        assertSame("Reading appearance belongs to the feature group", entries[0].parent, entries[2].parent)
        assertNotSame("Backup has its own group", entries[0].parent, entries[3].parent)
        val firstGroup = entries[0].parent as android.widget.LinearLayout
        val backupGroup = entries[3].parent as android.widget.LinearLayout
        assertEquals("Cards use the same row inset at both ends", 0, firstGroup.paddingTop)
        assertEquals(0, firstGroup.paddingBottom)
        assertEquals(0, backupGroup.paddingTop)
        assertEquals(0, backupGroup.paddingBottom)
        assertEquals(ui.settingsDp(14f), (firstGroup.layoutParams as android.widget.LinearLayout.LayoutParams).bottomMargin)
        assertEquals(ui.settingsDp(21f), (firstGroup.parent as View).paddingLeft)
        assertEquals("First card has space below the toolbar", ui.settingsDp(14f), (firstGroup.parent as View).paddingTop)
        val firstBackground = firstGroup.background as android.graphics.drawable.GradientDrawable
        assertEquals("First card has all four corners rounded", ui.settingsDp(14f).toFloat(), firstBackground.cornerRadius, 0.1f)
        assertEquals(android.graphics.Color.rgb(244,245,247), UiKit.SETTINGS_BACKGROUND)
        val outline = android.graphics.Outline()
        firstGroup.outlineProvider.getOutline(firstGroup, outline)
        assertTrue("All rounded corners must clip pressed feedback on older Android", outline.canClip())
        val backButton = toolbarViews.filterIsInstance<Button>().single { it.contentDescription == "返回" }
        assertTrue("The entire back touch target stays inside the toolbar", backButton.left >= 0)
        assertTrue(backButton.right <= (title.parent as View).width)
        main {
            val titleLocation = IntArray(2)
            val windowLocation = IntArray(2)
            title.getLocationOnScreen(titleLocation)
            val toolbarLocation = IntArray(2)
            (title.parent as View).getLocationOnScreen(toolbarLocation)
            assertTrue("Toolbar respects the reference status-area whitespace", toolbarLocation[1] >= ui.settingsDp(48f))
            a.window.decorView.getLocationOnScreen(windowLocation)
            val titleCenter = titleLocation[0] + title.width / 2f
            val windowCenter = windowLocation[0] + a.window.decorView.width / 2f
            assertTrue("Settings title uses bold weight", title.typeface.isBold)
            assertEquals("Settings title stays centered in the window", windowCenter, titleCenter, 2 * density)
            assertEquals("Settings title text is centered", android.view.Gravity.CENTER_HORIZONTAL,
                title.gravity and android.view.Gravity.HORIZONTAL_GRAVITY_MASK)
            assertTrue("AI settings entry handles the click", entries[0].performClick())
        }
        assertTrue("AI entry must open its own form", allViews(a.window.decorView)
            .filterIsInstance<android.widget.EditText>().any { it.contentDescription == "Base URL" })
        main { a.onBackPressed() }
        assertTrue("Back must return to the settings menu", textViews(a.window.decorView)
            .map { it.text.toString() }.containsAll(featureNames))
    }
    fun testSettingsSubPagesHaveNoDescriptiveCopy() {
        val a=activity
        val banned=listOf("连接你信任的模型","接口和偏好仅保存在本机","默认使用 DeepSeek","预设填入地址","需要供应商支持","全书始终直接发送","影响后续回答","手动偏好优先","原文、讨论及记忆将发送","导出得到一个 ZIP","备份不含 API Key","恢复是合并","把整间书架","导出整间书架","按功能分开","功能设置")
        listOf("aiSettings","backupSettings").forEach{name->
            val method=MainActivity::class.java.getDeclaredMethod(name).apply{isAccessible=true}
            a.runOnUiThread{method.invoke(a)};instrumentation.waitForIdleSync()
            val labels=textViews(a.window.decorView).map{it.text.toString()}
            banned.forEach{copy->assertTrue("$name still shows descriptive copy: $copy",labels.none{it.contains(copy)})}
        }
    }
    fun testLecturePageShowsFullAiLectureAndOpensDiscussion() {
        val a=activity;val store=Store.get(instrumentation.targetContext);        val id="book:lecture-page-test";store.delete(id)
        val original=store.config().toString()
        if(Provider.configured(store.config()))store.update("config"){it.remove("encryptedKey")}
        val lecture=(1..12).joinToString("\n") { "第${it}部分：这一段是 AI 写下的全书讲解正文，用于确认页面没有把讲解截断。" }
        val text="正文用于验证引用与上下文。"+"这里是足够长的正文内容用于翻页与引用定位。".repeat(20)
        val b=obj("id" to id,"title" to "讲解页验证","author" to "测试作者","cover" to "","memory" to "","memoryVersion" to 0,"status" to "全书理解完成","analysisComplete" to true,"analysisPaused" to true,
            "lectureDoc" to lecture,"lectureDocVersion" to 5,"lectureDocUpdated" to System.currentTimeMillis(),"lectureDocReason" to "补充第三部分结论",
            "segments" to JSONArray().put(obj("id" to "s0","text" to text,"html" to "<p>$text</p>")),"chapters" to JSONArray().put(obj("id" to "c0","title" to "第一章","start" to 0,"end" to 1)),"locations" to JSONObject(),"scopes" to JSONObject(),"conversations" to JSONArray(),"notes" to JSONArray(),"proposals" to JSONArray(),"chunkResults" to JSONArray(),"position" to obj("segment" to "s0","offset" to 0))
        if(b.optString("lectureDoc").isNotBlank())b.put("bookOverview",obj("text" to b.getString("lectureDoc"),"at" to 1))
        store.update(id){o->b.keys().forEach{o.put(it,b.get(it))}}
        try {
            a.runOnUiThread{a.lecture(id)};instrumentation.waitForIdleSync();screenshot("lecture")
            assertTrue("Lecture body must be rendered in full, not truncated",textViews(a.window.decorView).any{it.text.toString()==lecture})
            assertTrue("Book knowledge is the single home",textViews(a.window.decorView).any{it.text.toString()=="本书总览"})
            assertEquals(lecture,store.read(id).getJSONObject("bookOverview").getString("text"))
            a.runOnUiThread{buttons(a.window.decorView).first{it.text=="讨论"}.performClick()};instrumentation.waitForIdleSync();screenshot("lecture-chat")
            assertEquals(1,store.read(id).getJSONArray("conversations").length())
            assertFalse("Scope row stays out of the conversation",textViews(a.window.decorView).any{it.text.toString().startsWith("正在聊：")})
            assertFalse("Overview has no curation control",buttons(a.window.decorView).any{it.text=="整理"})
            main { buttons(a.window.decorView).first{it.contentDescription=="更多"}.performClick() }
            val menu=instrumentation.uiAutomation.rootInActiveWindow
            listOf("切换范围","本书笔记","设置","删除").forEach { label ->
                assertTrue("Chat menu exposes $label",menu.findAccessibilityNodeInfosByText(label).any{it.isClickable})
            }
            instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            main { a.lecture(id) }
            assertTrue("Knowledge tab returns to the preserved document",textViews(a.window.decorView).any{it.text.toString()==lecture})

        } finally {a.runOnUiThread{a.shelf()};store.delete(id);store.update("config"){cfg->cfg.keys().asSequence().toList().forEach{cfg.remove(it)};JSONObject(original).keys().forEach{cfg.put(it,JSONObject(original).get(it))}}}
    }
    /** A cited sentence must open the paragraph in place; reading the book is a second, explicit tap. */
    fun testCitationOpensOriginalParagraphInPlace() {
        val a=activity;val store=Store.get(instrumentation.targetContext);val id="book:quote-popup-test";store.delete(id)
        val original=store.config().toString()
        if(Provider.configured(store.config()))store.update("config"){it.remove("encryptedKey")}
        val quote="引用会在这里高亮显示"
        val text="开头一句原话。$quote，后面继续说明这段的意思。"+"正文补足长度用于检查弹窗里的滚动。".repeat(12)
        val b=obj("id" to id,"title" to "引用弹窗验证","author" to "测试作者","cover" to "","memory" to "","memoryVersion" to 0,"status" to "全书理解完成","analysisComplete" to true,"analysisPaused" to true,
            "lectureDoc" to "讲解中提到了「$quote」，这说明作者在铺垫后文的结论。","lectureDocVersion" to 3,"lectureDocUpdated" to System.currentTimeMillis(),
            "segments" to JSONArray().put(obj("id" to "s0","text" to text,"html" to "<p>$text</p>")),"chapters" to JSONArray().put(obj("id" to "c0","title" to "第一章","start" to 0,"end" to 1)),"locations" to JSONObject(),"scopes" to JSONObject(),"conversations" to JSONArray(),"notes" to JSONArray(),"proposals" to JSONArray(),"chunkResults" to JSONArray(),"position" to obj("segment" to "s0","offset" to 0))
        if(b.optString("lectureDoc").isNotBlank())b.put("bookOverview",obj("text" to b.getString("lectureDoc"),"at" to 1))
        store.update(id){o->b.keys().forEach{o.put(it,b.get(it))}}
        val screenField=MainActivity::class.java.getDeclaredField("screen").apply{isAccessible=true}
        try {
            a.runOnUiThread{a.lecture(id)};instrumentation.waitForIdleSync()
            val body=textViews(a.window.decorView).first{it.text.contains(quote) && it.text is android.text.Spanned && (it.text as android.text.Spanned).getSpans(0,it.text.length,android.text.style.ClickableSpan::class.java).isNotEmpty()}
            val spannable=body.text as android.text.Spanned
            val span=spannable.getSpans(0,spannable.length,android.text.style.ClickableSpan::class.java).first()
            a.runOnUiThread{span.onClick(body)};instrumentation.waitForIdleSync()
            screenshot("quote-popup")
            assertEquals("Tapping a citation must stay on the lecture page",  "knowledge",screenField.get(a))
            val root=instrumentation.uiAutomation.rootInActiveWindow
            assertTrue("The popup shows the cited paragraph",root.findAccessibilityNodeInfosByText(quote).any{it.text?.toString()==text})
            assertTrue("The popup names the location",root.findAccessibilityNodeInfosByText("第 1 段").isNotEmpty())
            val jump=root.findAccessibilityNodeInfosByText("去原文阅读").firstOrNull()
            assertNotNull("The popup offers an explicit way into the book",jump)
            assertTrue(jump!!.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK));instrumentation.waitForIdleSync()
            assertEquals("Only the popup button opens the reading page", "read",screenField.get(a))
        } finally {a.runOnUiThread{a.shelf()};store.delete(id);store.update("config"){cfg->cfg.keys().asSequence().toList().forEach{cfg.remove(it)};JSONObject(original).keys().forEach{cfg.put(it,JSONObject(original).get(it))}}}
    }
    fun testChatBubblesAndHistoryPage() {
        val a=activity;val store=Store.get(instrumentation.targetContext);val id="book:chat-ui-test";store.delete(id)
        val original=store.config().toString()
        if(Provider.configured(store.config()))store.update("config"){it.remove("encryptedKey")}
        val now=System.currentTimeMillis()
        val scope=obj("id" to "book","type" to "book","title" to "全书 · 对话页验证","start" to 0,"end" to 1,"revisions" to JSONArray())
        fun conv(at: Long,q: String,answer: String)=obj("id" to "c$at","scope" to "book","created" to at,"draft" to "",
            "messages" to JSONArray().put(obj("id" to "u$at","role" to "user","text" to q,"complete" to true)).put(obj("id" to "a$at","role" to "assistant","text" to answer,"complete" to true,"state" to "complete","citations" to JSONArray())))
        val text="正文用于验证聊天界面。".repeat(20)
        val b=obj("id" to id,"title" to "对话页验证","author" to "测试作者","cover" to "","memory" to "","memoryVersion" to 0,"status" to "全书理解完成","analysisComplete" to true,"analysisPaused" to true,
            "lectureDoc" to "第一行讲解\n第二行讲解","lectureDocVersion" to 2,"lectureDocUpdated" to now,
            "segments" to JSONArray().put(obj("id" to "s0","text" to text,"html" to "<p>$text</p>")),"chapters" to JSONArray().put(obj("id" to "c0","title" to "第一章","start" to 0,"end" to 1)),"locations" to JSONObject(),"scopes" to JSONObject().put("book",scope),
            "conversations" to JSONArray().put(conv(now-3*86400000L,"三天前的问题","三天前的回答")).put(conv(now-86400000L,"昨天问的问题","昨天的回答")).put(conv(now,"这本书讲了什么？","这是一段回答，用于确认 AI 内容按整页宽度排版。")),
            "notes" to JSONArray(),"proposals" to JSONArray(),"chunkResults" to JSONArray(),"position" to obj("segment" to "s0","offset" to 0))
        if(b.optString("lectureDoc").isNotBlank())b.put("bookOverview",obj("text" to b.getString("lectureDoc"),"at" to 1))
        store.update(id){o->b.keys().forEach{o.put(it,b.get(it))}}
        try {
            a.runOnUiThread{a.lecture(id)};instrumentation.waitForIdleSync()
            main {
                val discussion=buttons(a.window.decorView).firstOrNull{it.text.toString()=="讨论"}
                checkNotNull(discussion){"Missing discussion control, available="+buttons(a.window.decorView).joinToString{"${it.text}/${it.contentDescription}"}}
                discussion.performClick()
            }
            screenshot("chat-messages")
            val texts=textViews(a.window.decorView).map{it.text.toString()}
            assertTrue("User message must render as a bubble",texts.any{it=="这本书讲了什么？"})
            assertTrue("Assistant answer must render in full",texts.any{it.contains("这是一段回答")})
            assertTrue("Chat keeps a send control",allViews(a.window.decorView).any{it.contentDescription=="发送"})
            main{buttons(a.window.decorView).first{it.contentDescription=="本书讨论历史"}.performClick()}
            screenshot("conversation-history")
            val drawer=allViews(a.window.decorView).filterIsInstance<ConversationHistoryDrawer>().single()
            val history=textViews(drawer).map{it.text.toString()}
            assertTrue("History carries the product name",history.contains("伴读"))
            assertFalse("Reference history omits day groups",history.any{it in listOf("今天","昨天","本周")})
            assertTrue("History shows the first question as title",history.any{it=="这本书讲了什么？"})
            assertEquals("History lists every conversation title",3,history.count{it in listOf("这本书讲了什么？","昨天问的问题","三天前的问题")})
        } finally {a.runOnUiThread{a.shelf()};store.delete(id);store.update("config"){cfg->cfg.keys().asSequence().toList().forEach{cfg.remove(it)};JSONObject(original).keys().forEach{cfg.put(it,JSONObject(original).get(it))}}}
    }
    fun testNewBookConversationShowsSuggestions() {
        val a=activity;val store=Store.get(instrumentation.targetContext);val id="book:chat-start-test";store.delete(id)
        val original=store.config().toString()
        val fake=JSONObject(original).put("baseUrl","https://fixture.invalid").put("model","fixture").put("encryptedKey","fixture")
        store.update("config"){cfg->fake.keys().forEach{cfg.put(it,fake.get(it))}}
        val text="正文用于验证新开对话。".repeat(20)
        val b=obj("id" to id,"title" to "新开对话验证","author" to "测试作者","cover" to "","memory" to "","memoryVersion" to 0,"status" to "全书理解完成","analysisComplete" to true,"analysisPaused" to true,
            "lectureDoc" to "讲解底稿","lectureDocVersion" to 4,"lectureDocUpdated" to System.currentTimeMillis(),
            "segments" to JSONArray().put(obj("id" to "s0","text" to text,"html" to "<p>$text</p>")),"chapters" to JSONArray().put(obj("id" to "c0","title" to "第一章","start" to 0,"end" to 1)),"locations" to JSONObject(),"scopes" to JSONObject(),"conversations" to JSONArray(),"notes" to JSONArray(),"proposals" to JSONArray(),"chunkResults" to JSONArray(),"position" to obj("segment" to "s0","offset" to 0))
        if(b.optString("lectureDoc").isNotBlank())b.put("bookOverview",obj("text" to b.getString("lectureDoc"),"at" to 1))
        store.update(id){o->b.keys().forEach{o.put(it,b.get(it))}}
        try {
            a.runOnUiThread{a.lecture(id)};instrumentation.waitForIdleSync()
            a.runOnUiThread{buttons(a.window.decorView).first{it.text=="讨论"}.performClick()};instrumentation.waitForIdleSync()
            screenshot("chat-start")
            val texts=textViews(a.window.decorView).map{it.text.toString()}
            assertTrue("Empty conversation shows the reading greeting",texts.contains("让每一次阅读，都有回声。"))
            assertTrue("Empty conversation offers three reading scopes",texts.containsAll(listOf("全书","本章","本页")))
            assertTrue("Opening a book conversation starts no request",store.read(id).getJSONArray("conversations").getJSONObject(0).getJSONArray("messages").length()==0)
            assertTrue("Suggestions cost nothing until tapped",AiTasks.active.isEmpty())
        } finally {a.runOnUiThread{a.shelf()};store.delete(id);store.update("config"){cfg->cfg.keys().asSequence().toList().forEach{cfg.remove(it)};JSONObject(original).keys().forEach{cfg.put(it,JSONObject(original).get(it))}}}
    }

    fun testDiscussionToolsToggleAndReturnToReading() {
        val a=activity
        val store=Store.get(a)
        val id="book:discussion-tools-"+System.currentTimeMillis()
        val text="这是一段用于验证讲书页面点击交互的原文。".repeat(80)
        val scope=obj("id" to "book","type" to "book","title" to "全书","start" to 0,"end" to 1)
        val conversation=obj("id" to "discussion-tools","scope" to "book","draft" to "保留这条草稿",
            "messages" to JSONArray().put(obj("id" to "answer-tools","role" to "assistant","text" to text,"complete" to true,"state" to "complete")))
        val book=obj("id" to id,"title" to "讲书交互验证","author" to "测试","cover" to "",
            "analysisPaused" to true,"analysisComplete" to true,"status" to "全书理解完成",
            "segments" to JSONArray().put(obj("id" to "s0","text" to text,"html" to "<p>$text</p>")),
            "chapters" to JSONArray().put(obj("id" to "c0","title" to "第一章","start" to 0,"end" to 1)),
            "locations" to JSONObject(),"scopes" to JSONObject().put("book",scope),
            "conversations" to JSONArray().put(conversation),"notes" to JSONArray())
        store.update(id){saved->book.keys().forEach{saved.put(it,book.get(it))}}
        val open=MainActivity::class.java.getDeclaredMethod("chat",String::class.java,String::class.java,String::class.java,Boolean::class.javaPrimitiveType).apply{isAccessible=true}
        try {
            main { open.invoke(a,id,"book","discussion-tools",false) }
            val chrome=allViews(a.window.decorView).filterIsInstance<DiscussionChrome>().single()
            assertFalse(chrome.menuVisible)
            fun assertPersistentControls() {
                listOf("本书讨论历史","新开对话","更多","讨论选项","语音输入","发送").forEach { label ->
                    assertTrue("Chat control stays visible: $label",allViews(chrome).single{it.contentDescription==label}.isShown)
                }
                assertTrue("Input remains visible",allViews(chrome).filterIsInstance<android.widget.EditText>().single().isShown)
            }
            assertPersistentControls()
            val observer=MainActivity::class.java.getDeclaredField("speechObserver").apply{isAccessible=true}.get(a)
            @Suppress("UNCHECKED_CAST")
            val notify=observer as (SpeechState)->Unit
            main { notify(SpeechState(source="answer:$id:discussion-tools:answer-tools",status="playing")) }
            assertFalse(allViews(a.window.decorView).any{it.contentDescription=="拖动朗读控制条" && it.isShown})
            main { notify(SpeechState()) }
            screenshot("discussion-tools-hidden")
            val scroll=allViews(chrome).filterIsInstance<android.widget.ScrollView>().single()
            val before=scroll.scrollY
            fun gesture(drag:Boolean=false,longPress:Boolean=false) {
                main {
                    val start=SystemClock.uptimeMillis()
                    val x=chrome.width/2f
                    val y=chrome.height/2f
                    fun event(action:Int,time:Long,atY:Float) {
                        val event=android.view.MotionEvent.obtain(start,time,action,x,atY,0)
                        chrome.dispatchTouchEvent(event);event.recycle()
                    }
                    event(android.view.MotionEvent.ACTION_DOWN,start,y)
                    if(drag)event(android.view.MotionEvent.ACTION_MOVE,start+40,y-100)
                    event(android.view.MotionEvent.ACTION_UP,start+if(longPress)800 else 80,if(drag)y-100 else y)
                }
            }
            gesture()
            assertTrue("A content tap reveals book and listen",chrome.menuVisible)
            assertEquals("Revealing quick actions preserves position",before,scroll.scrollY)
            assertPersistentControls()
            assertTrue(allViews(chrome).any{it.contentDescription=="返回阅读" && it.isShown})
            assertTrue(allViews(chrome).any{it.contentDescription=="朗读回答" && it.isShown})
            val bookButton=buttons(chrome).single{it.contentDescription=="返回阅读"}
            val listenButton=buttons(chrome).single{it.contentDescription=="朗读回答"}
            assertReadingLabel(bookButton,"书")
            assertReadingLabel(listenButton,"听")
            main { chrome.updateSpeech(true) }
            assertTrue("Playing answer shows a pause icon",listenButton.compoundDrawablesRelative[0]!=null)
            main { chrome.updateSpeech(false) }
            assertReadingLabel(listenButton,"听")
            assertTrue(allViews(chrome).filterIsInstance<android.widget.EditText>().single().text.toString().contains("保留这条草稿"))
            assertFalse("Chat has no book navigation tabs",buttons(chrome).any{it.text.toString() in listOf("总览","讨论","笔记")})
            val more=allViews(chrome).single{it.contentDescription=="更多"}
            val add=allViews(chrome).single{it.contentDescription=="讨论选项"}
            val input=allViews(chrome).filterIsInstance<android.widget.EditText>().single()
            val microphone=allViews(chrome).single{it.contentDescription=="语音输入"}
            val send=allViews(chrome).single{it.contentDescription=="发送"}
            assertTrue("More has a visible top icon",more.isShown)
            val morePosition=IntArray(2);val inputPosition=IntArray(2)
            main { more.getLocationOnScreen(morePosition);input.getLocationOnScreen(inputPosition) }
            assertTrue("More sits above the input",morePosition[1]<inputPosition[1])
            val composer=input.parent as ViewGroup
            assertSame(composer,add.parent);assertSame(composer,microphone.parent);assertSame(composer,send.parent)
            assertTrue("Composer starts with the plus control",composer.indexOfChild(add)<composer.indexOfChild(input))
            assertTrue("Microphone follows the text field",composer.indexOfChild(input)<composer.indexOfChild(microphone))
            assertTrue("Send is the rightmost control",composer.indexOfChild(microphone)<composer.indexOfChild(send))
            listOf(add,microphone,send,more).forEach {
                assertTrue("Icon target keeps its width",it.width>=a.resources.displayMetrics.density*48-1)
                assertTrue("Icon target keeps its height",it.height>=a.resources.displayMetrics.density*48-1)
            }
            SystemClock.sleep(2500)
            screenshot("discussion-tools-open")
            val keyboard=a.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
            val fullWindow=android.graphics.Rect()
            main { a.window.decorView.getWindowVisibleDisplayFrame(fullWindow) }
            main { input.requestFocus();keyboard.showSoftInput(input,android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT) }
            val visibleWindow=android.graphics.Rect()
            for(i in 0..50) {
                main { a.window.decorView.getWindowVisibleDisplayFrame(visibleWindow) }
                if(visibleWindow.bottom<fullWindow.bottom-100)break
                SystemClock.sleep(50)
            }
            assertTrue("Real keyboard opens in discussion",visibleWindow.bottom<fullWindow.bottom-100)
            listOf(input,send).forEach { control ->
                val point=IntArray(2)
                main { control.getLocationOnScreen(point) }
                assertTrue("Input and send stay above keyboard",point[1]+control.height<=visibleWindow.bottom)
                assertTrue("Input and send stay within the left edge",point[0]>=visibleWindow.left)
                assertTrue("Input and send stay within the right edge",point[0]+control.width<=visibleWindow.right)
                assertTrue("Input and send remain visible",control.isShown && control.width>0)
            }
            assertTrue("Typing retains focus",input.hasFocus())
            main { chrome.showControls(false) }
            assertFalse("Quick actions can hide while typing",chrome.menuVisible)
            assertTrue("Hiding quick actions keeps input focus",input.hasFocus())
            assertPersistentControls()
            main { chrome.showControls(true) }
            screenshot("discussion-keyboard")
            main { keyboard.hideSoftInputFromWindow(input.windowToken,0);input.clearFocus() }
            for(i in 0..50) {
                main { a.window.decorView.getWindowVisibleDisplayFrame(visibleWindow) }
                if(visibleWindow.bottom>=fullWindow.bottom)break
                SystemClock.sleep(50)
            }
            assertTrue("Keyboard closes before content gestures",visibleWindow.bottom>=fullWindow.bottom)
            val voiceTarget=MainActivity::class.java.getDeclaredField("voiceConversation").apply{isAccessible=true}
            val voiceResult=MainActivity::class.java.getDeclaredMethod("onActivityResult",Int::class.javaPrimitiveType,Int::class.javaPrimitiveType,android.content.Intent::class.java).apply{isAccessible=true}
            val messageCount=AiEngine.findConversation(store.read(id),"discussion-tools").getJSONArray("messages").length()
            main {
                input.setSelection(2,4)
                voiceTarget.set(a,"$id:discussion-tools")
                val result=android.content.Intent().putStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS,arrayListOf("语音补充"))
                voiceResult.invoke(a,13,android.app.Activity.RESULT_OK,result)
            }
            assertEquals("保留语音补充草稿",input.text.toString())
            assertEquals("Voice result persists the draft",input.text.toString(),AiEngine.findConversation(store.read(id),"discussion-tools").optString("draft"))
            assertEquals("Voice input waits for send",messageCount,AiEngine.findConversation(store.read(id),"discussion-tools").getJSONArray("messages").length())
            assertNull("Voice result clears the pending target",voiceTarget.get(a))
            gesture()
            assertFalse("Second content tap hides book and listen",chrome.menuVisible)
            assertPersistentControls()
            gesture(drag=true)
            assertFalse("Scrolling leaves quick actions hidden",chrome.menuVisible)
            assertPersistentControls()
            gesture(longPress=true)
            assertFalse("Long press leaves quick actions hidden",chrome.menuVisible)
            assertPersistentControls()
            main { input.setText("笔记往返后保留草稿");more.performClick() }
            sheetAction("本书笔记")
            assertTrue("Discussion menu opens this book's notes",textViews(a.window.decorView).any{it.isShown && it.text.toString()=="笔记"})
            main { a.onBackPressed() }
            val restoredChrome=allViews(a.window.decorView).filterIsInstance<DiscussionChrome>().single()
            assertEquals("笔记往返后保留草稿",allViews(restoredChrome).filterIsInstance<android.widget.EditText>().single().text.toString())
            assertEquals("笔记往返后保留草稿",AiEngine.findConversation(store.read(id),"discussion-tools").optString("draft"))
            main { restoredChrome.showControls(true) }
            main { allViews(restoredChrome).first{it.contentDescription=="返回阅读"}.performClick() }
            assertTrue(allViews(a.window.decorView).any{it is ReaderChrome})
            val readerChrome=allViews(a.window.decorView).filterIsInstance<ReaderChrome>().single()
            val preferences=ReadingPreferences.from(store.config())
            val applyPreferences=MainActivity::class.java.getDeclaredMethod("applyReadingPreferences",ReadingPreferences::class.java).apply{isAccessible=true}
            try {
                listOf("white","night").forEach { theme ->
                    main {
                        applyPreferences.invoke(a,preferences.copy(theme=theme))
                        readerChrome.showControls(true)
                    }
                    val ai=buttons(readerChrome).single{it.contentDescription=="问伴读"}
                    val listen=buttons(readerChrome).single{it.contentDescription=="朗读正文"}
                    assertReadingLabel(ai,"AI")
                    assertReadingLabel(listen,"听")
                    main {
                        readerChrome.updateSpeech(true,false)
                        assertTrue("Playing book shows a pause icon",listen.compoundDrawablesRelative[0]!=null)
                    }
                    main { readerChrome.updateSpeech(false,false) }
                    assertReadingLabel(listen,"听")
                    screenshot("reading-circle-$theme")
                }
            } finally { main { applyPreferences.invoke(a,preferences) } }
            assertEquals("笔记往返后保留草稿",AiEngine.findConversation(store.read(id),"discussion-tools").optString("draft"))
        } finally { main{a.shelf()};store.delete(id) }
    }
    private fun assertReadingLabel(button:Button,label:String) {
        assertEquals(label,button.text.toString())
        assertEquals(android.graphics.Typeface.createFromAsset(button.context.assets,"fonts/NotoSerifSC-Regular.otf"),button.typeface)
        assertTrue("Reading label is text after theme and speech updates",button.compoundDrawablesRelative.all{it==null})
        assertTrue("Reading shortcut retains a 48dp touch target",button.width>=UiKit(button.context).dp(48) && button.height>=UiKit(button.context).dp(48))
        assertEquals(1,button.layout.lineCount)
        assertTrue("Reading label fits horizontally",button.paint.measureText(label)<=button.width-button.paddingLeft-button.paddingRight)
        assertTrue("Reading label fits vertically",button.layout.height<=button.height-button.paddingTop-button.paddingBottom)
    }
    private fun screenshot(name:String){SystemClock.sleep(300);val b=instrumentation.uiAutomation.takeScreenshot();File(instrumentation.targetContext.filesDir,"$name.png").outputStream().use{b.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};b.recycle()}    private fun reader(view:View):ReaderView?=if(view is ReaderView)view else if(view is ViewGroup)(0 until view.childCount).firstNotNullOfOrNull{reader(view.getChildAt(it))} else null
    private fun textViews(view:View):List<android.widget.TextView> = if(view is android.widget.TextView)listOf(view) else if(view is ViewGroup)(0 until view.childCount).flatMap{textViews(view.getChildAt(it))} else emptyList()
    private fun slider(view:View):android.widget.SeekBar?=if(view is android.widget.SeekBar)view else if(view is ViewGroup)(0 until view.childCount).firstNotNullOfOrNull{slider(view.getChildAt(it))} else null
    fun testLongBookTitleKeepsReadingAndActionsAvailable() {
        val a=activity;val store=Store.get(instrumentation.targetContext);val id="book:ui-fit-test";store.delete(id);val oldFont=store.config().optInt("fontSize",20)
        val text="阅读正文与稳定位置。".repeat(600)
        val b=obj("id" to id,"title" to "这是一段很长的书名用于检查布局与字号适配".repeat(4),"author" to "测试作者","cover" to "","memory" to "","memoryVersion" to 0,"status" to "等待接口配置","analysisPaused" to true,"segments" to JSONArray().put(obj("id" to "s0","text" to text,"html" to "<p>$text</p>")),"chapters" to JSONArray().put(obj("id" to "c0","title" to "第一章","start" to 0,"end" to 1)),"locations" to JSONObject(),"scopes" to JSONObject(),"conversations" to JSONArray(),"notes" to JSONArray(),"proposals" to JSONArray(),"chunkResults" to JSONArray(),"position" to obj("segment" to "s0","offset" to 0))
        if(b.optString("lectureDoc").isNotBlank())b.put("bookOverview",obj("text" to b.getString("lectureDoc"),"at" to 1))
        store.update(id){o->b.keys().forEach{o.put(it,b.get(it))}}
        try {
            a.runOnUiThread{a.shelf()};instrumentation.waitForIdleSync()
            assertTrue(allViews(a.window.decorView).any{it.contentDescription?.contains(b.getString("title"))==true})
            screenshot("long-title-shelf")
            a.runOnUiThread{a.read(id)};instrumentation.waitForIdleSync()
            val r=reader(a.window.decorView)!!
            val header=textViews(a.window.decorView).first{it.contentDescription=="当前章节"}
            assertEquals("Long titles must ellipsize instead of clipping extra lines",1,header.layout.lineCount)
            assertTrue("Tools crowd out reading text",r.height>a.window.decorView.height*.66)
            assertTrue(buttons(a.window.decorView).any{it.contentDescription=="问伴读" && it.width>0})
            for(i in 0..100){if(r.ready)break;SystemClock.sleep(100)}
            assertTrue(r.ready)
            screenshot("long-title-reader")
            val settingsMethod=MainActivity::class.java.getDeclaredMethod("readingSettings").apply{isAccessible=true}
            var dialog:android.app.AlertDialog?=null
            a.runOnUiThread{dialog=settingsMethod.invoke(a) as android.app.AlertDialog};instrumentation.waitForIdleSync()
            val target=if(oldFont<30)oldFont+2 else oldFont-2
            a.runOnUiThread{slider(dialog!!.window!!.decorView)!!.progress=target-14;dialog!!.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick()};instrumentation.waitForIdleSync()
            assertEquals("Done must commit non-touch font changes",target,store.config().optInt("fontSize",20))
        } finally {a.runOnUiThread{a.shelf()};store.delete(id);store.update("config"){it.put("fontSize",oldFont)}}
    }
}


