package cn.aibandu.mcp

import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.PersistableBundle
import android.provider.Settings
import android.text.format.DateFormat
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import cn.aibandu.BanduMcpService
import cn.aibandu.ui.Action
import cn.aibandu.ui.UiKit
import java.util.Date

internal class BanduMcpSettings(
    content: LinearLayout,
    ui: UiKit,
    start: ()->Unit
) {
    private val context=content.context
    private var feedbackUntil=0L
    private val passwordGroup=ui.settingsFormGroup(content)
    private val password=ui.settingsField(passwordGroup,"连接密码","","8–128 位字母、数字或 . _ ~ + / -",password=true)
    private val feedback=ui.settingsLabel(passwordGroup,"").apply {
        accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private val savePassword=ui.settingsAction(passwordGroup,"保存密码") {
        val value=password.text.toString()
        if(!BanduMcpIdentity.isValidPassword(value)) {
            showFeedback("请输入 8–128 位字母、数字或 . _ ~ + / -。")
        } else if(runCatching { BanduMcpIdentity.savePassword(context,value) }.isSuccess) {
            conceal()
            showFeedback("密码已保存。电脑下次连接时请使用新密码。")
        } else {
            showFeedback("密码未能保存，请重试。")
        }
    }
    private val statusGroup=ui.settingsGroup(content)
    private val status=ui.settingsLabel(statusGroup,"").inset(ui).apply {
        accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE
        setTypeface(typeface,android.graphics.Typeface.BOLD)
    }
    private val detail=ui.settingsLabel(statusGroup,"").inset(ui)
    private val primary=ui.settingsAction(statusGroup,"开启服务",Action.PRIMARY) {
        if(BanduMcpService.state.status!=BanduMcpService.Status.OFF)BanduMcpService.stop(context)
        else if(BanduMcpIdentity.password(context)!=null)start()
        else showFeedback("请先设置并保存连接密码。")
    }
    private val notifications=ui.settingsAction(statusGroup,"开启停止通知") {
        context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,context.packageName))
    }
    private val pairing=ui.settingsGroup(content)
    private val address=ui.settingsLabel(pairing,"").inset(ui).apply { setTextIsSelectable(true) }
    private val copyCodexPrompt=ui.settingsAction(pairing,"复制 Codex 配对提示词",Action.PRIMARY) {
        val state=BanduMcpService.state
        val savedPassword=BanduMcpIdentity.password(context)
        if(state.url.isNotBlank() && savedPassword!=null) {
            val prompt=BanduCodexPrompt.create(state.url,state.certificate,savedPassword)
            copy("Codex 配对提示词",prompt,sensitive=true)
        }
    }
    private val copyAddress=ui.settingsAction(pairing,"复制服务地址") {
        copy("伴读服务地址",BanduMcpService.state.desktopAddress)
    }
    private val tick=object : Runnable {
        override fun run() {
            render()
            content.postDelayed(this,500)
        }
    }

    init {
        if(context.resources.configuration.screenWidthDp>600) {
            content.layoutParams=FrameLayout.LayoutParams(ui.dp(600),FrameLayout.LayoutParams.WRAP_CONTENT,Gravity.CENTER_HORIZONTAL)
        }
        val explanation=ui.settingsFormGroup(content)
        ui.settingsLabel(explanation,"电脑连接方式").apply { setTypeface(typeface,android.graphics.Typeface.BOLD) }
        ui.settingsLabel(explanation,"电脑连上手机热点或同一个 Wi-Fi 后，在伴读桌面端粘贴完整服务地址，并输入刚设置的密码。")
        ui.settingsLabel(explanation,"如需连接 Codex，复制配对提示词并粘贴到电脑上的 Codex。提示词包含连接密码，请只发给你信任的会话。")
        ui.settingsLabel(explanation,"已配对的 Agent 可以读取书架原文和笔记，并新建笔记。Agent 可能将原文发给其模型服务。")
        content.addOnAttachStateChangeListener(object: View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { content.removeCallbacks(tick);content.post(tick) }
            override fun onViewDetachedFromWindow(v: View) { content.removeCallbacks(tick);conceal() }
        })
        render()
        if(content.isAttachedToWindow)content.post(tick)
    }

    fun conceal() {
        password.text.clear()
    }

    private fun render() {
        val state=BanduMcpService.state
        val available=state.status==BanduMcpService.Status.AVAILABLE
        val off=state.status==BanduMcpService.Status.OFF
        val manager=context.getSystemService(NotificationManager::class.java)
        val hasNotification=manager.areNotificationsEnabled() &&
            manager.getNotificationChannel(BanduMcpService.CHANNEL)?.importance!=NotificationManager.IMPORTANCE_NONE
        status.updateText(when(state.status) {
            BanduMcpService.Status.OFF -> "服务已关闭"
            BanduMcpService.Status.STARTING -> "正在准备连接"
            BanduMcpService.Status.NO_NETWORK -> "等待局域网"
            BanduMcpService.Status.AVAILABLE -> when {
                state.hotspot -> "服务已开启 · 手机热点"
                state.lastUse==0L -> "服务已开启 · 等待电脑"
                else -> "服务已开启"
            }
            BanduMcpService.Status.ERROR -> "服务未能启动"
        })
        detail.updateText(when(state.status) {
            BanduMcpService.Status.OFF -> "开启后，可让电脑接着手机上的位置读书。"
            BanduMcpService.Status.STARTING -> "正在准备服务地址。"
            BanduMcpService.Status.NO_NETWORK -> "请开启手机热点，或连接有 IPv4 地址的 Wi-Fi。"
            BanduMcpService.Status.AVAILABLE -> when {
                !hasNotification -> "锁屏后服务仍会运行。启用通知，才能从通知停止服务。"
                state.lastUse==0L -> "锁屏后仍可使用，也可从通知停止。"
                else -> "最近调用 ${DateFormat.getTimeFormat(context).format(Date(state.lastUse))}"
            }
            BanduMcpService.Status.ERROR -> "请停止服务，再重新开启。"
        })
        val action=if(off)"开启服务" else "停止服务"
        primary.updateText(action)
        primary.contentDescription=action
        notifications.visibility=if(!off && !hasNotification)View.VISIBLE else View.GONE
        pairing.visibility=if(available)View.VISIBLE else View.GONE
        address.updateText(state.desktopAddress)
        password.hint=if(BanduMcpIdentity.hasPassword(context))"已设置密码，输入新密码可更改" else "8–128 位字母、数字或 . _ ~ + / -"
        copyCodexPrompt.isEnabled=available
        copyAddress.isEnabled=available
        feedback.visibility=if(System.currentTimeMillis()<feedbackUntil)View.VISIBLE else View.GONE
    }

    private fun copy(label: String,value: String,sensitive: Boolean=false) {
        if(value.isBlank())return
        val clip=ClipData.newPlainText(label,value)
        if(sensitive && android.os.Build.VERSION.SDK_INT>=33)clip.description.extras=PersistableBundle().apply {
            putBoolean("android.content.extra.IS_SENSITIVE",true)
        }
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
        showFeedback("已复制$label。")
    }

    private fun showFeedback(message: String) {
        feedbackUntil=System.currentTimeMillis()+3000
        feedback.updateText(message)
        render()
    }

    private fun TextView.inset(ui: UiKit): TextView = apply {
        setPadding(ui.settingsDp(19f),paddingTop,ui.settingsDp(19f),paddingBottom)
    }

    private fun TextView.updateText(value: String) {
        if(text.toString()!=value)text=value
    }
}
