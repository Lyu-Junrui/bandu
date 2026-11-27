package cn.aibandu.ai

import cn.aibandu.data.json
import cn.aibandu.data.obj
import cn.aibandu.data.objects
import org.json.JSONObject

/** All extracted publication text in original order; never samples or delegates. */
object FullBookContext {
    fun create(book:JSONObject):JSONObject = obj(
        "contentMode" to "direct","allPartsRead" to true,"sourcesMayBePartial" to false,
        "sources" to book.getJSONArray("segments").objects().map { source ->
            obj("id" to source.getString("id"),"offset" to 0,"text" to source.getString("text"))
        }.json()
    )
}
