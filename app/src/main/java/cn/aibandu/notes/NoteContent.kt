package cn.aibandu.notes

import cn.aibandu.data.obj
import cn.aibandu.data.objects
import cn.aibandu.text.Markdown
import org.json.JSONArray
import org.json.JSONObject

/**
 * The answer a note was saved from.
 *
 * 存为笔记 keeps the answer twice: `raw` still carries the `[[片段ID|逐字原文]]` markers, and
 * `text` is that same answer as plain text. As long as the two still agree, the note is drawn
 * exactly like the discussion it came from — source links in place, no list of loose references
 * underneath. Once the note is edited the two no longer agree, and a marker could point at words
 * that are gone, so the note falls back to plain text. Notes saved before `raw` existed find
 * their answer through the message they point at.
 */
object NoteContent {
    /** Enough of an answer to draw a note with the same inline source links. */
    class Source(val raw:String,val citations:JSONArray?,val scope:String,val conversation:String)

    fun of(book: JSONObject,note: JSONObject): Source? {
        val conversation=note.optString("conversation")
        val message=note.optString("message")
        val answer=book.optJSONArray("conversations")?.objects()
            ?.firstOrNull{it.optString("id")==conversation}
            ?.optJSONArray("messages")?.objects()
            ?.firstOrNull{it.optString("id")==message && it.optString("role")=="assistant"}
        val raw=note.optString("raw").ifBlank{answer?.optString("text").orEmpty()}
        if(raw.isBlank())return null
        // The note body has to still be this answer, or a marker would underline the wrong words.
        if(Markdown.parse(raw).text!=note.optString("text"))return null
        return Source(raw,note.optJSONArray("citations")?:answer?.optJSONArray("citations"),note.optString("scope").ifBlank{"book"},conversation)
    }

    /** The note record a saved answer produces: markers, verified citations and the plain text. */
    fun record(message: JSONObject,scope: String,conversation: String,id: String,now: Long): JSONObject {
        val raw=message.optString("text")
        val citations=message.optJSONArray("citations")
        return obj(
            "id" to id,
            "text" to Markdown.parse(raw).text,
            "raw" to raw,
            "citations" to (citations?.let{JSONArray(it.toString())}?:JSONArray()),
            "sources" to (citations?.objects()?.map{it.optString("id")}?.filter{it.isNotBlank()}?.distinct()?.let{JSONArray(it)}?:JSONArray()),
            "scope" to scope,
            "scopeTitle" to "讨论摘记",
            "conversation" to conversation,
            "message" to message.optString("id"),
            "created" to now,
            "updated" to now
        )
    }
}
