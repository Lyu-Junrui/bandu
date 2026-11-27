package cn.aibandu

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.URL
import java.security.KeyStore
import java.util.concurrent.CancellationException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.net.ssl.HttpsURLConnection

class CancelToken {
    @Volatile var cancelled=false
    @Volatile var connection: HttpsURLConnection?=null
    fun check() { if(cancelled || Thread.currentThread().isInterrupted) throw CancellationException("已停止；未完成内容不会更新笔记或记忆") }
    fun cancel() { cancelled=true; connection?.disconnect() }
}
object KeyVault {
    private fun key(): SecretKey {
        val store=KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey("provider-key",null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder("provider-key",KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    fun encrypt(text: String): String {
        if(text.isEmpty())return ""
        val cipher=Cipher.getInstance("AES/GCM/NoPadding"); cipher.init(Cipher.ENCRYPT_MODE,key())
        return Base64.encodeToString(cipher.iv,Base64.NO_WRAP)+":"+Base64.encodeToString(cipher.doFinal(text.toByteArray(Charsets.UTF_8)),Base64.NO_WRAP)
    }
    fun decrypt(value: String): String {
        if(value.isEmpty())return ""
        val parts=value.split(':'); val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,Base64.decode(parts[0],Base64.NO_WRAP)))
        return String(cipher.doFinal(Base64.decode(parts[1],Base64.NO_WRAP)),Charsets.UTF_8)
    }
}
class Provider(private val config: JSONObject, private val token: CancelToken, private val onUsage: (JSONObject)->Unit = {}) {
    fun complete(system: String, user: String, structured:Boolean=false, onDelta: (String)->Unit = {}): String {
        token.check()
        val base=config.optString("baseUrl").trim().trimEnd('/')
        val url=URL(if(base.endsWith("/chat/completions"))base else "$base/chat/completions")
        require(url.protocol=="https" && url.userInfo==null && url.query==null && url.ref==null) { "接口地址必须为 HTTPS，不含用户名、查询参数或片段" }
        require(config.optString("model").isNotBlank()) { "请先配置模型" }
        val apiKey=KeyVault.decrypt(config.optString("encryptedKey"))
        require(apiKey.isNotBlank()) { "请先配置 API Key" }
        TokenBudget.requireFits(config,system,user)
        val connection=url.openConnection() as HttpsURLConnection
        token.connection=connection
        try {
            connection.requestMethod="POST"; connection.connectTimeout=30000; connection.readTimeout=120000
            connection.instanceFollowRedirects=false
            connection.doOutput=true
            connection.setRequestProperty("Content-Type","application/json")
            connection.setRequestProperty("Accept","text/event-stream")
            connection.setRequestProperty("Authorization","Bearer $apiKey")
            val body=ProviderSettings.request(config,system,user,structured)
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            token.check()
            val code=connection.responseCode
            require(code in 200..299) { "接口 HTTP $code：${when(code){401,403->"检查密钥与模型权限";429->"额度不足或请求过快";else->"检查接口地址、模型和网络"}}" }
            return connection.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                if(connection.contentType?.contains("text/event-stream")==true) {
                    StreamDecoder.decode(reader.lineSequence().onEach { token.check() },onUsage,onDelta)
                } else {
                    val raw=reader.readText();token.check()
                    val response=JSONObject(raw)
                    response.optJSONObject("usage")?.let(onUsage)
                    val choice=response.getJSONArray("choices").getJSONObject(0)
                    val reason=choice.optString("finish_reason")
                    require(reason=="stop") { if(reason=="length")"这次输出被接口的输出上限截断，未保存：请让它写短一点，或改用输出上限更大的模型。" else "接口返回未完成回答：$reason" }
                    StreamDecoder.content(choice.getJSONObject("message")).also { require(it.isNotBlank()) { "接口返回空回复" };onDelta(it) }
                }
            }.also { token.check() }
        } finally { token.connection=null;connection.disconnect() }
    }
    companion object {
        const val DEFAULT_PROMPT="请用中文像耐心的伴读老师一样讲解：先说本范围的核心问题与整体意思，再解释概念、关系和例子，最后简短小结。原文和补充例子要区分。"
        fun configured(config: JSONObject) = config.optString("baseUrl").isNotBlank() && config.optString("model").isNotBlank() && config.optString("encryptedKey").isNotBlank()
    }
}

