package cn.aibandu.speech

import cn.aibandu.data.objects
import cn.aibandu.text.Markdown
import org.json.JSONObject

/** A compact index into immutable paragraph strings. Audio/text are materialized one chunk at a time. */
class SpeechContent private constructor(private val paragraphs:List<Pair<String,String>>,start:Int,offset:Int) {
    data class Chunk(val text:String,val segment:String,val offset:Int)
    private data class Span(val paragraph:Int,val start:Int,val end:Int)
    private val spans=ArrayList<Span>()
    val size:Int get()=spans.size
    init {
        for(i in start until paragraphs.size) {
            val text=paragraphs[i].second
            var at=if(i==start)offset.coerceIn(0,text.length) else 0
            if(at>0 && at<text.length && text[at].isLowSurrogate() && text[at-1].isHighSurrogate())at--
            while(at<text.length) {
                var end=(at+300).coerceAtMost(text.length)
                if(end<text.length && text[end-1].isHighSurrogate() && text[end].isLowSurrogate())end--
                if(end<text.length) {
                    val punctuation=(end-1 downTo (at+end)/2).firstOrNull{text[it] in "。！？；.!?;\n，, "}
                    if(punctuation!=null)end=punctuation+1
                }
                if(text.substring(at,end).isNotBlank())spans.add(Span(i,at,end))
                at=end
            }
        }
    }
    fun chunk(index:Int):Chunk {
        val span=spans[index];val p=paragraphs[span.paragraph]
        return Chunk(p.second.substring(span.start,span.end),p.first,span.start)
    }
    companion object {
        fun sentencePosition(book:JSONObject,position:JSONObject):JSONObject {
            val segment=book.getJSONArray("segments").objects().firstOrNull{it.optString("id")==position.optString("segment")}?:return position
            val text=segment.optString("text")
            val selected=position.optInt("offset").coerceIn(0,text.length)
            var start=selected
            while(start>0 && text[start-1] !in "。！？.!?\n")start--
            while(start<selected && (text[start].isWhitespace() || text[start] in "”’」』"))start++
            return JSONObject().put("segment",position.getString("segment")).put("offset",start)
        }

        fun book(book:JSONObject,position:JSONObject?):SpeechContent {
            val segments=book.getJSONArray("segments")
            val p=(0 until segments.length()).map{val s=segments.getJSONObject(it);s.getString("id") to s.optString("text")}
            val index=p.indexOfFirst{it.first==position?.optString("segment")}.coerceAtLeast(0)
            return SpeechContent(p,index,position?.optInt("offset")?:0)
        }
        fun answer(raw:String):SpeechContent {
            val labels=raw.replace(Regex("!?\\[([^]\\n]*)]\\(https?://[^)\\s]+\\)"),"$1")
            val plain=Markdown.parse(labels).text
            return SpeechContent(plain.lines().map{"" to it},0,0)
        }
    }
}
