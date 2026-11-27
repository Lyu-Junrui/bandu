package cn.aibandu

import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.test.ActivityInstrumentationTestCase2
import android.text.method.PasswordTransformationMethod
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.SeekBar
import android.widget.TextView
import cn.aibandu.ai.Provider
import cn.aibandu.data.Store
import cn.aibandu.reader.ReadingPreferences
import cn.aibandu.reader.ReadingSettingsDialog
import cn.aibandu.speech.SpeechRates
import cn.aibandu.speech.SpeechSettings
import cn.aibandu.speech.SpeechUi
import cn.aibandu.ui.UiKit
import java.io.File
import org.json.JSONObject

@Suppress("DEPRECATION")
class SettingsPagesDeviceTest:ActivityInstrumentationTestCase2<MainActivity>(MainActivity::class.java) {
    fun testAiPageOnlyEditsConnectionSettingsAndPreservesExistingPreferences()=withConfig { store ->
        val preferences=JSONObject().put("tone","平实").put("verbosity","简短").put("examples","按需")
        store.update("config") {
            it.remove("encryptedKey")
            it.put("baseUrl","https://fixture.invalid").put("model","fixture")
                .put("prompt","保留原讲解提示词").put("promptVersion",7)
                .put("manualPreference","保留手动偏好").put("autoPreference",preferences)
        }
        openSettings()
        clickMenu("AI 配置")
        val root=activity.window.decorView
        val fields=views(root).filterIsInstance<EditText>()
        assertEquals(setOf("Base URL","API Key","模型名称","上下文预算（tokens）"),fields.map{it.contentDescription.toString()}.toSet())
        assertEquals(4,fields.size)
        val labels=views(root).filterIsInstance<TextView>().map{it.text.toString()}
        listOf("讲解风格","讲解提示词","交流偏好","手动交流偏好（优先）","AI 维护 · 篇幅","AI 维护 · 表达语气","AI 维护 · 举例方式","清除自动偏好").forEach {
            assertFalse("Removed AI preference control is still visible: $it",it in labels)
        }
        assertTrue(fields.single{it.contentDescription=="API Key"}.transformationMethod is PasswordTransformationMethod)
        screenshot("ai")
        main {
            fields.single{it.contentDescription=="Base URL"}.setText("https://updated.fixture.invalid/v1")
            fields.single{it.contentDescription=="模型名称"}.setText("updated-fixture")
            fields.single{it.contentDescription=="上下文预算（tokens）"}.setText("120000")
        }
        val save=views(root).filterIsInstance<Button>().single{it.text.toString()=="保存设置"}
        reveal(save)
        main { assertTrue(save.performClick()) }
        val saved=store.config()
        assertEquals("https://updated.fixture.invalid/v1",saved.optString("baseUrl"))
        assertEquals("updated-fixture",saved.optString("model"))
        assertEquals("120000",saved.optString("budget"))
        assertEquals("保留原讲解提示词",saved.optString("prompt"))
        assertEquals(7,saved.optInt("promptVersion"))
        assertEquals("保留手动偏好",saved.optString("manualPreference"))
        assertEquals(preferences.toString(),saved.optJSONObject("autoPreference")?.toString())
        assertFalse("Saving without credentials must not configure a provider",Provider.configured(saved))
        screenshot("ai-actions")
    }

    fun testAiAndBackupPagesShareSettingsChromeAndReturnToMenu() {
        openSettings()
        val menuTitle=views(activity.window.decorView).filterIsInstance<TextView>().single{it.text.toString()=="设置"}
        val originalSize=menuTitle.textSize
        listOf("AI 配置","数据备份").forEach { title ->
            clickMenu(title)
            main {
                assertSettingsChrome(activity.window.decorView,title)
                val pageTitle=views(activity.window.decorView).filterIsInstance<TextView>().single{it.text.toString()==title}
                assertEquals("Subpage title size follows the menu",originalSize,pageTitle.textSize,.1f)
            }
            screenshot(if(title=="AI 配置")"ai-chrome" else "backup")
            main { views(activity.window.decorView).single{it.contentDescription=="返回"}.performClick() }
            assertMenuVisible()
        }
    }

    fun testSpeechPageOpensFromMenuAndSavesSystemVoiceSettings()=withConfig { store ->
        store.update("config"){it.put("tts",SpeechSettings(engine="aliyun",workspace="",rate=1f).toJson())}
        openSettings()
        clickMenu("语音朗读 · TTS")
        val speech=MainActivity::class.java.getDeclaredMethod("getSpeechUi").apply{isAccessible=true}.invoke(activity) as SpeechUi
        val dialog=SpeechUi::class.java.getDeclaredField("dialog").apply{isAccessible=true}.get(speech) as AlertDialog
        try {
            assertFullPage(dialog,"语音朗读 · TTS")
            val root=dialog.window!!.decorView
            assertTrue(views(root).filterIsInstance<EditText>().single{it.contentDescription=="TTS API Key"}.transformationMethod is PasswordTransformationMethod)
            screenshot("speech")
            main { views(root).filterIsInstance<Button>().single{it.text.toString()=="保存"}.performClick() }
            assertTrue("Invalid speech settings keep the page open",dialog.isShowing)
            assertTrue(views(root).filterIsInstance<TextView>().any{it.text.toString()=="请填写阿里云百炼业务空间 ID" && it.isShown})
            val url=views(root).filterIsInstance<EditText>().single{it.contentDescription=="自定义 HTTPS 接口（可选）"}
            reveal(url)
            val keyboard=activity.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
            val fullWindow=Rect()
            main { root.getWindowVisibleDisplayFrame(fullWindow) }
            main { url.requestFocus();keyboard.showSoftInput(url,android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT) }
            val visibleWindow=Rect()
            for(attempt in 0 until 60) {
                main { root.getWindowVisibleDisplayFrame(visibleWindow) }
                if(visibleWindow.bottom<fullWindow.bottom-100)break
                SystemClock.sleep(50)
            }
            assertTrue("Speech settings open a real keyboard",visibleWindow.bottom<fullWindow.bottom-100)
            reveal(url)
            main {
                val position=IntArray(2)
                url.getLocationOnScreen(position)
                assertTrue("Focused speech field stays above the keyboard",position[1]+url.height<=visibleWindow.bottom)
                assertTrue(url.hasFocus())
                val saveButton=views(root).filterIsInstance<Button>().single{it.text.toString()=="保存"}
                saveButton.getLocationOnScreen(position)
                assertTrue("Save stays above the keyboard",position[1]+saveButton.height<=visibleWindow.bottom)
            }
            screenshot("speech-keyboard")
            main { keyboard.hideSoftInputFromWindow(url.windowToken,0);url.clearFocus() }
            for(attempt in 0 until 60) {
                main { root.getWindowVisibleDisplayFrame(visibleWindow) }
                if(visibleWindow.bottom>=fullWindow.bottom)break
                SystemClock.sleep(50)
            }
            main {
                views(root).filterIsInstance<RadioButton>().single{it.text.toString()=="系统 TTS"}.performClick()
                views(root).filterIsInstance<SeekBar>().single{it.contentDescription=="朗读语速"}.progress=SpeechRates.progressOf(1.3f)
            }
            val save=views(root).filterIsInstance<Button>().single{it.text.toString()=="保存"}
            reveal(save)
            screenshot("speech-system")
            main { assertTrue(save.performClick()) }
            assertFalse("Saving closes the speech page",dialog.isShowing)
            assertEquals("system",SpeechSettings.from(store.config()).engine)
            assertEquals(1.3f,SpeechSettings.from(store.config()).rate,.001f)
            assertMenuVisible()
            clickMenu("语音朗读 · TTS")
            val reopened=SpeechUi::class.java.getDeclaredField("dialog").apply{isAccessible=true}.get(speech) as AlertDialog
            main { views(reopened.window!!.decorView).single{it.contentDescription=="返回"}.performClick() }
            assertMenuVisible()
        } finally { main { speech.close() } }
    }

    fun testReadingPageOpensFromMenuAndAppliesFontWithoutLeavingSettings()=withConfig { store ->
        store.update("config"){it.put("readerFont","serif").put("readerTheme","white")}
        openSettings()
        clickMenu("阅读外观")
        try {
            waitForAccessibleText("阅读外观")
            val title=instrumentation.uiAutomation.rootInActiveWindow.findAccessibilityNodeInfosByText("阅读外观").single{it.text?.toString()=="阅读外观"}
            val titleBounds=Rect()
            title.getBoundsInScreen(titleBounds)
            assertTrue("Reading page title is near the top toolbar",titleBounds.centerY()<activity.resources.displayMetrics.heightPixels/3)
            screenshot("reading")
            clickAccessible("系统黑体")
            assertEquals("sans",ReadingPreferences.from(store.config()).fontFamily)
        } finally { clickAccessible("返回") }
        assertMenuVisible()
    }

    fun testReadingPageKeepsSharedChromeAfterThemeChangeAndCommitsSliderOnBack()=withConfig { store ->
        openSettings()
        var dialog:AlertDialog?=null
        try {
            main {
                dialog=ReadingSettingsDialog(activity,ReadingPreferences(theme="white",fontSize=20)) { value ->
                    store.update("config"){value.writeTo(it)}
                }.show(asPage=true)
            }
            val page=dialog!!
            assertFullPage(page,"阅读外观")
            val root=page.window!!.decorView
            val night=views(root).filterIsInstance<Button>().single{it.text.toString()=="夜间"}
            reveal(night)
            main { night.performClick() }
            assertEquals("night",ReadingPreferences.from(store.config()).theme)
            main { assertSettingsChrome(root,"阅读外观") }
            screenshot("reading-night")
            main {
                views(root).filterIsInstance<SeekBar>().single{it.contentDescription=="阅读字号，14到34"}.progress=10
                views(root).single{it.contentDescription=="返回"}.performClick()
            }
            assertEquals("Back commits keyboard and accessibility slider changes",24,ReadingPreferences.from(store.config()).fontSize)
            assertFalse(page.isShowing)
            assertMenuVisible()
        } finally { main { dialog?.dismiss() } }
    }

    private fun assertFullPage(dialog:AlertDialog,title:String) {
        instrumentation.waitForIdleSync()
        main {
            assertEquals(ViewGroup.LayoutParams.MATCH_PARENT,dialog.window!!.attributes.width)
            assertEquals(ViewGroup.LayoutParams.MATCH_PARENT,dialog.window!!.attributes.height)
            assertSettingsChrome(dialog.window!!.decorView,title)
        }
    }

    private fun assertSettingsChrome(decor:View,title:String) {
        val ui=UiKit(activity)
        val heading=views(decor).filterIsInstance<TextView>().single{it.text.toString()==title}
        assertEquals(UiKit.SETTINGS_TITLE,heading.currentTextColor)
        assertTrue("Settings titles retain bold type",heading.typeface.isBold)
        assertEquals(Gravity.CENTER_HORIZONTAL,heading.gravity and Gravity.HORIZONTAL_GRAVITY_MASK)
        val header=heading.parent as View
        val root=header.parent as LinearLayout
        assertEquals(UiKit.SETTINGS_BACKGROUND,(root.background as ColorDrawable).color)
        assertTrue(root.paddingTop>=ui.settingsDp(48f))
        val headingBounds=Rect()
        assertTrue("Settings title stays visible",heading.getGlobalVisibleRect(headingBounds))
        val rootLocation=IntArray(2)
        root.getLocationOnScreen(rootLocation)
        assertTrue("Settings title remains horizontally centered",kotlin.math.abs(rootLocation[0]+root.width/2-headingBounds.centerX())<=ui.dp(2))
        val groups=views(root).filterIsInstance<LinearLayout>().filter{it.clipToOutline && it.background is GradientDrawable}
        assertTrue("Settings subpage has white rounded groups",groups.isNotEmpty())
        groups.forEach { group ->
            val background=group.background as GradientDrawable
            assertEquals(UiKit.WHITE,background.color!!.defaultColor)
            assertEquals(ui.settingsDp(14f).toFloat(),background.cornerRadius,.1f)
        }
        val back=views(header).single{it.contentDescription=="返回"}
        assertTrue(back.width>=ui.dp(48) && back.height>=ui.dp(48))
    }

    private fun openSettings() {
        val target=activity
        main { MainActivity::class.java.getDeclaredMethod("settings").apply{isAccessible=true}.invoke(target) }
    }

    private fun clickMenu(title:String) {
        val entry=views(activity.window.decorView).filterIsInstance<Button>().single{it.text.toString()==title}
        reveal(entry)
        main { assertTrue(entry.performClick()) }
    }

    private fun assertMenuVisible() {
        waitForAccessibleText("设置")
        val labels=views(activity.window.decorView).filterIsInstance<TextView>().filter{it.isShown}.map{it.text.toString()}
        assertTrue("Closing a subpage returns to the settings menu",labels.containsAll(listOf("设置","AI 配置","语音朗读 · TTS","阅读外观","数据备份")))
    }

    private fun reveal(view:View) {
        main { view.requestRectangleOnScreen(Rect(0,0,view.width,view.height),true) }
        SystemClock.sleep(100)
        instrumentation.waitForIdleSync()
    }

    private fun waitForAccessibleText(text:String) {
        for(attempt in 0 until 60) {
            if(instrumentation.uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText(text)?.isNotEmpty()==true)return
            SystemClock.sleep(50)
        }
        fail("Missing accessible text: $text")
    }

    private fun clickAccessible(label:String) {
        for(attempt in 0 until 60) {
            val nodes=instrumentation.uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText(label).orEmpty()
            val action=nodes.firstOrNull { it.isClickable && (it.text?.toString()==label || it.contentDescription?.toString()==label) }
            if(action!=null) {
                assertTrue(action.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                instrumentation.waitForIdleSync()
                return
            }
            SystemClock.sleep(50)
        }
        fail("Missing accessible action: $label")
    }

    private fun withConfig(action:(Store)->Unit) {
        val store=Store.get(instrumentation.targetContext)
        val original=store.config()
        try { action(store) } finally {
            main { activity.shelf() }
            store.update("config") { config ->
                config.keys().asSequence().toList().forEach{config.remove(it)}
                original.keys().forEach{config.put(it,original.get(it))}
            }
        }
    }

    private fun views(view:View):List<View> = listOf(view)+if(view is ViewGroup)(0 until view.childCount).flatMap{views(view.getChildAt(it))} else emptyList()

    private fun main(action:()->Unit) {
        var failure:Throwable?=null
        instrumentation.runOnMainSync { try { action() } catch(error:Throwable) { failure=error } }
        instrumentation.waitForIdleSync()
        failure?.let{throw it}
    }

    private fun screenshot(name:String) {
        SystemClock.sleep(250)
        val image=instrumentation.uiAutomation.takeScreenshot()
        File(instrumentation.targetContext.filesDir,"settings-subpages-$name.png").outputStream().use {
            image.compress(Bitmap.CompressFormat.PNG,100,it)
        }
        image.recycle()
    }
}
