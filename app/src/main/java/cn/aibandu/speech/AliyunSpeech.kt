package cn.aibandu.speech

import cn.aibandu.ai.CancelToken
import cn.aibandu.data.KeyVault
import cn.aibandu.data.obj
import org.json.JSONObject
import java.io.File
import java.net.URL
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.HttpsURLConnection

/** Official CosyVoice HTTP contract. Never forward authorization to audio storage or redirects. */
object AliyunSpeech {
    private val deadlines=ScheduledThreadPoolExecutor(1){task->Thread(task,"speech-deadline").apply{isDaemon=true}}.apply{removeOnCancelPolicy=true}
    fun request(settings:SpeechSettings,text:String):JSONObject= obj("model" to settings.model,"input" to obj("text" to text,"voice" to settings.voice,"format" to "mp3","sample_rate" to 24000,"rate" to settings.rate))
    fun audioUrl(response:JSONObject):URL {
        require(!response.has("code")){"阿里云语音合成未成功，请检查密钥、业务空间、模型和音色"}
        var url=response.optJSONObject("output")?.optJSONObject("audio")?.optString("url").orEmpty()
        if(url.startsWith("http://")) {
            val host=runCatching{URL(url).host}.getOrDefault("")
            require(host.endsWith(".aliyuncs.com")){"语音服务返回了不安全的音频地址"}
            url="https://"+url.removePrefix("http://")
        }
        return SpeechSettings.secureUrl(url)
    }
    private fun connection(url:URL,token:CancelToken):HttpsURLConnection {
        token.check()
        return (url.openConnection() as HttpsURLConnection).apply {
            connectTimeout=15000;readTimeout=45000;instanceFollowRedirects=false
            token.connection=this;token.check()
        }
    }
    fun synthesize(settings:SpeechSettings,text:String,destination:File,token:CancelToken,timeoutMs:Long=60000) {
        require(timeoutMs>0){"语音请求时限必须大于零"}
        val expired=AtomicBoolean(false)
        val deadline=deadlines.schedule({expired.set(true);token.cancel()},timeoutMs,TimeUnit.MILLISECONDS)
        try{synthesizeBeforeDeadline(settings,text,destination,token)}
        catch(e:Exception){destination.delete();if(expired.get())throw IllegalArgumentException("语音请求超时，点击重试或检查网络");throw e}
        finally{deadline.cancel(false)}
    }
    private fun synthesizeBeforeDeadline(settings:SpeechSettings,text:String,destination:File,token:CancelToken) {
        settings.validate()
        require(settings.encryptedKey.isNotBlank()){"请先配置阿里云 TTS API Key"}
        val conn=connection(SpeechSettings.secureUrl(settings.endpoint()),token)
        val response=try {
            conn.requestMethod="POST";conn.doOutput=true
            conn.setRequestProperty("Authorization","Bearer "+KeyVault.decrypt(settings.encryptedKey))
            conn.setRequestProperty("Content-Type","application/json")
            conn.outputStream.use{it.write(request(settings,text).toString().toByteArray(Charsets.UTF_8))}
            require(conn.responseCode in 200..299){"阿里云 TTS 请求失败（HTTP ${conn.responseCode}），请检查密钥、空间和模型"}
            val bytes=conn.inputStream.use{input->
                val out=java.io.ByteArrayOutputStream();val buffer=ByteArray(4096)
                while(true){token.check();val n=input.read(buffer);if(n<0)break;require(out.size()+n<=262144){"语音服务返回内容过大"};out.write(buffer,0,n)}
                out.toByteArray()
            }
            token.check();JSONObject(String(bytes,Charsets.UTF_8))
        } finally {conn.disconnect();token.connection=null}
        val audio=connection(audioUrl(response),token)
        try {
            require(audio.responseCode in 200..299){"音频下载失败（HTTP ${audio.responseCode}）"}
            audio.inputStream.use{input->destination.outputStream().use{out->
                val buffer=ByteArray(8192);var total=0
                while(true){token.check();val n=input.read(buffer);if(n<0)break;total+=n;require(total<=8*1024*1024){"单段语音文件过大"};out.write(buffer,0,n)}
                require(total>0){"语音服务返回空音频"}
            }}
            token.check()
        } catch(e:Exception){destination.delete();throw e} finally {audio.disconnect();token.connection=null}
    }
}
