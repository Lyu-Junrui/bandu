package cn.aibandu

import org.json.JSONObject

/** Shared by the native controls and the WebView; persisted independently of book positions. */
data class ReadingPreferences(
    val fontSize: Int=20,
    val fontFamily: String="sans",
    val lineHeight: Double=1.8,
    val margin: Int=24,
    val paragraphSpacing: Double=0.25,
    val theme: String="white",
    val fullscreen: Boolean=true,
    val brightness: Float=-1f,
    val background: String="none",
    val firstLineIndent: Boolean=false,
    val pageTurn: String="slide"
) {
    val colors: ReadingColors get()=when(theme) {
        "white"->ReadingColors("#F7F7F9","#080808","#8B8B90","#FFFFFF")
        "green"->ReadingColors("#CDEFCF","#2B382B","#75816F","#BEE1C1")
        "night"->ReadingColors("#222831","#BFC5BC","#8E969F","#303945")
        else->ReadingColors("#F6F2DE","#35352E","#8B887C","#E9E3CC")
    }
    fun toJson()=JSONObject().also { writeTo(it) }
    fun writeTo(config: JSONObject) {
        config.put("fontSize",fontSize).put("readerFont",fontFamily).put("readerLineHeight",lineHeight)
            .put("readerMargin",margin).put("readerParagraph",paragraphSpacing).put("readerTheme",theme)
            .put("readerFullscreen",fullscreen).put("readerBrightness",brightness.toDouble())
            .put("readerBackground",background).put("readerFirstLineIndent",firstLineIndent)
            .put("readerPageTurn",pageTurn)
    }
    companion object {
        fun from(config: JSONObject): ReadingPreferences {
            fun number(key:String,fallback:Double,min:Double,max:Double):Double = config.optDouble(key,fallback).let{if(it.isFinite())it.coerceIn(min,max) else fallback}
            val brightness=config.optDouble("readerBrightness",-1.0).let{if(!it.isFinite()||it<0)-1f else it.coerceIn(0.05,1.0).toFloat()}
            return ReadingPreferences(
                config.optInt("fontSize",20).coerceIn(14,34),
                config.optString("readerFont","sans").takeIf{it in listOf("serif","sans")}?:"serif",
                number("readerLineHeight",1.8,1.4,2.2),config.optInt("readerMargin",24).coerceIn(12,36),
                number("readerParagraph",0.25,0.2,1.2),
                config.optString("readerTheme","white").takeIf{it in listOf("paper","white","green","night")}?:"paper",
                config.optBoolean("readerFullscreen",true),brightness,
                config.optString("readerBackground","none").takeIf{it in listOf("none","paper","mist","beach","blue")}?:"none",
                config.optBoolean("readerFirstLineIndent",false),
                config.optString("readerPageTurn","slide").takeIf{it in listOf("slide","instant")}?:"slide"
            )
        }
    }
}

data class ReadingColors(val background:String,val ink:String,val muted:String,val surface:String) {
    fun color(value:String):Int=(0xff000000L or value.removePrefix("#").toLong(16)).toInt()
    val backgroundInt get()=color(background)
    val inkInt get()=color(ink)
    val mutedInt get()=color(muted)
    val surfaceInt get()=color(surface)
}
