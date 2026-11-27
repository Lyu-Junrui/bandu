package cn.aibandu
import org.junit.Assert.*
import org.junit.Test
class ProviderSettingsTest {
    @Test fun presetChangesEndpointAndModelWithoutLosingUserData() {
        val original=obj("baseUrl" to "https://old.example/v1","model" to "old","encryptedKey" to "encrypted","prompt" to "偏好")
        val cfg=ProviderSettings.applyPreset(original,"deepseek-flash")
        assertEquals("https://api.deepseek.com",cfg.getString("baseUrl"))
        assertEquals("deepseek-flash",cfg.getString("model"))
        assertEquals("1000000",cfg.optString("budget"))
        assertEquals("encrypted",cfg.getString("encryptedKey"));assertEquals("偏好",cfg.getString("prompt"))
        assertEquals("old",original.getString("model"))
    }
    @Test fun nativeDeepseekDisablesThinkingForShortJsonButCustomServicesAreUntouched() {
        val body=ProviderSettings.request(obj("baseUrl" to "https://api.deepseek.com/v1","model" to "deepseek-v4-pro"),"系统","正文")
        assertEquals("disabled",body.getJSONObject("thinking").getString("type"))
        assertEquals("正文",body.getJSONArray("messages").getJSONObject(1).getString("content"))
        assertFalse(ProviderSettings.request(obj("baseUrl" to "https://custom.example","model" to "deepseek-flash"),"系统","正文").has("thinking"))
    }
    @Test fun reasonerReservesSpaceForReasoningAndFinalAnswer() {
        val cfg=obj("baseUrl" to "https://api.deepseek.com","model" to "deepseek-reasoner")
        assertEquals(8192,ProviderSettings.request(cfg,"系统","正文").getInt("max_tokens"))
    }
    @Test fun wholeBookRequestsReserveRoomForLectureLengthAnswers() {
        val cfg=obj("baseUrl" to "https://api.deepseek.com","model" to "deepseek-flash")
        assertEquals(4096,ProviderSettings.request(cfg,"系统","正文").getInt("max_tokens"))
        assertEquals(4096,ProviderSettings.request(obj("baseUrl" to "https://custom.example","model" to "custom"),"系统","正文").getInt("max_tokens"))
    }
    @Test fun deepseekStructuredCallsUseJsonModeButConnectionTestDoesNot() {
        val cfg=obj("baseUrl" to "https://api.deepseek.com","model" to "deepseek-flash")
        val json=ProviderSettings.request(cfg,"只输出JSON","正文",structured=true)
        assertEquals("json_object",json.getJSONObject("response_format").getString("type"))
        assertFalse(ProviderSettings.request(cfg,"简短回答","测试连接").has("response_format"))
        assertFalse(ProviderSettings.request(obj("baseUrl" to "https://custom.example","model" to "custom"),"只输出JSON","正文",structured=true).has("response_format"))
    }
}
