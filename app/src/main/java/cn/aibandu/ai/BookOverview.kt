package cn.aibandu.ai

import cn.aibandu.data.Store
import cn.aibandu.data.obj
import org.json.JSONObject

/** Call save inside Store.update so the first valid result wins atomically. */
object BookOverview {
    fun text(book:JSONObject):String=book.optJSONObject("bookOverview")?.optString("text")?.trim().orEmpty()
    fun needsGeneration(book:JSONObject):Boolean=text(book).isBlank()
    fun save(book:JSONObject,text:String):Boolean {
        if(!needsGeneration(book))return false
        require(text.isNotBlank()){"总览内容为空，请重试"}
        book.put("bookOverview",obj("text" to text.trim(),"at" to System.currentTimeMillis()))
        return true
    }
}
