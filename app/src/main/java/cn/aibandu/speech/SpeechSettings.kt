package cn.aibandu.speech

import cn.aibandu.data.obj
import org.json.JSONObject
import java.net.URL

data class SpeechSettings(val engine:String="aliyun",val workspace:String="",val customUrl:String="",val model:String="cosyvoice-v3-plus",val voice:String="longanyang",val rate:Float=1f,val encryptedKey:String="") {
    fun endpoint():String=customUrl.ifBlank{"https://$workspace.cn-beijing.maas.aliyuncs.com/api/v1/services/audio/tts/SpeechSynthesizer"}
    fun validate() {
        require(engine in listOf("aliyun","system")){"请选择阿里云或系统 TTS"}
        require(rate.isFinite() && rate in .5f..2f){"语速需为 0.5–2.0"}
        if(engine=="system")return
        require(customUrl.isNotBlank() || workspace.matches(Regex("[A-Za-z0-9-]+"))){"请填写阿里云百炼业务空间 ID"}
        secureUrl(endpoint())
        require(model.isNotBlank() && voice.isNotBlank()){"请填写语音模型和音色 ID"}
    }
    fun toJson()=obj("engine" to engine,"workspace" to workspace,"url" to customUrl,"model" to model,"voice" to voice,"rate" to rate,"encryptedKey" to encryptedKey)
    companion object {
        fun from(config:JSONObject):SpeechSettings {
            val c=config.optJSONObject("tts")?:JSONObject()
            return SpeechSettings(c.optString("engine","aliyun"),c.optString("workspace"),c.optString("url"),c.optString("model","cosyvoice-v3-plus"),c.optString("voice","longanyang"),c.optDouble("rate",1.0).toFloat(),c.optString("encryptedKey"))
        }
        fun secureUrl(value:String):URL {
            val u=try{URL(value)}catch(_:Exception){throw IllegalArgumentException("请填写完整 HTTPS 地址")}
            require(u.protocol=="https" && u.host.isNotBlank() && u.userInfo==null && u.ref==null){"语音接口和音频必须使用无内嵌凭据的 HTTPS 地址"}
            return u
        }
    }
}
