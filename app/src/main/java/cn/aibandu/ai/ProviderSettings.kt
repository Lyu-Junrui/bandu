package cn.aibandu.ai

import cn.aibandu.data.obj
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI

object ProviderSettings {
    /** Reading whole books and writing lecture notes needs more than a chat-sized answer; keeping the reply short is enforced by the prompt instead. */
    fun outputTokens(config: JSONObject): Int = if(config.optString("model")=="deepseek-reasoner")8192 else 4096
    fun applyPreset(config: JSONObject,model: String): JSONObject = JSONObject(config.toString())
        .put("baseUrl","https://api.deepseek.com").put("model",model).also { if(model in listOf("deepseek-flash","deepseek-v4-pro"))it.put("budget","1000000") }
    fun request(config: JSONObject,system: String,user: String,structured:Boolean=false): JSONObject {
        val body=obj("model" to config.getString("model"),"stream" to true,"max_tokens" to outputTokens(config),
            "messages" to JSONArray().put(obj("role" to "system","content" to system)).put(obj("role" to "user","content" to user)))
        if(config.optBoolean("requestUsage"))body.put("stream_options",obj("include_usage" to true))
        if(URI(config.optString("baseUrl")).host=="api.deepseek.com" && config.getString("model") in listOf("deepseek-flash","deepseek-v4-flash","deepseek-v4-pro","deepseek-chat"))
            body.put("thinking",obj("type" to "disabled"))
        if(structured && URI(config.optString("baseUrl")).host=="api.deepseek.com" && config.optString("model")!="deepseek-reasoner")
            body.put("response_format",obj("type" to "json_object"))
        return body
    }
}
