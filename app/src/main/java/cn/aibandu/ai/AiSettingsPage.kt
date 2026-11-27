package cn.aibandu.ai

import android.text.InputType
import android.widget.LinearLayout
import android.widget.Switch
import cn.aibandu.ui.Action
import cn.aibandu.ui.UiKit
import org.json.JSONObject

internal class AiSettingsPage(parent: LinearLayout, ui: UiKit, config: JSONObject) {
    private val content = ui.settingsContent(parent)
    private val connection = ui.settingsFormGroup(content)
    val baseUrl = ui.settingsField(connection, "Base URL", config.optString("baseUrl"), "https://你的接口/v1")
    val apiKey = ui.settingsField(
        connection, "API Key", "",
        if (config.optString("encryptedKey").isBlank()) "输入密钥" else "已保存；留空保持",
        password = true
    )
    val model = ui.settingsField(connection, "模型名称", config.optString("model"), "供应商提供的模型 ID")
    private val contextGroup = ui.settingsFormGroup(content)
    private val initialBudget = config.optString("budget", "16000")
    val budget = ui.settingsField(contextGroup, "上下文预算（tokens）", initialBudget).apply {
        inputType = InputType.TYPE_CLASS_NUMBER
    }
    val requestUsage = Switch(parent.context).apply {
        text = "显示接口用量"
        textSize = 18f * ui.settingsScale
        setTextColor(UiKit.SETTINGS_INK)
        minimumHeight = maxOf(ui.dp(48), ui.settingsDp(65.4f))
        isChecked = config.optBoolean("requestUsage")
        contextGroup.addView(this, LinearLayout.LayoutParams(-1, -2))
    }
    val choosePreset = ui.settingsRow(connection, "选择 DeepSeek 模型") {}
        .apply { setPadding(0, paddingTop, 0, paddingBottom) }
    private val actions = ui.settingsGroup(content)
    val saveSettings = ui.settingsAction(actions, "保存设置", Action.PRIMARY) {}
    val testConnection = ui.settingsAction(actions, "保存并测试连接") {}
    private val credentials = ui.settingsGroup(content)
    val clearKey = ui.settingsAction(credentials, "清除 API Key", Action.DANGER) {}

    fun fillPreset(preset: JSONObject) {
        baseUrl.setText(preset.getString("baseUrl"))
        model.setText(preset.getString("model"))
        budget.setText(preset.optString("budget", initialBudget))
    }
}
