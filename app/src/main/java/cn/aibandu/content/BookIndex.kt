package cn.aibandu.content

import cn.aibandu.data.objects
import org.json.JSONObject

/**
 * The book text, indexed once per book.
 *
 * A citation is only a citation when its quote is found verbatim in the segment it names.
 * Resolving that for every answer means looking at the whole book, so the segments are indexed
 * once and reused for every answer rendered from this book.
 */
class BookIndex(private val segments: List<JSONObject>) {
    constructor(book: JSONObject):this(book.optJSONArray("segments")?.objects()?:emptyList())

    private val texts: Map<String,String> = segments.associate { it.getString("id") to it.getString("text") }
    private val quoted=HashMap<String,JSONObject?>()

    /** The text of one segment, by its id. */
    fun text(id:String):String?=texts[id]

    /** The segment that contains the quote, or null when the book does not contain it. */
    @Synchronized fun segmentOf(quote:String):JSONObject? {
        if(quoted.containsKey(quote))return quoted[quote]
        val found=segments.firstOrNull { it.getString("text").contains(quote) }
        quoted[quote]=found
        return found
    }
}
