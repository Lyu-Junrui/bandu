package cn.aibandu.text

import cn.aibandu.content.BookIndex
import cn.aibandu.data.objects
import org.json.JSONArray
import org.json.JSONObject

/**
 * Which parts of an answer point back to the book.
 *
 * A source is only a source when it is verified: the quote must appear verbatim in the
 * segment it names. An invented reference therefore never becomes clickable, whether it
 * arrives as an explicit citation, as a `[[片段ID|逐字原文]]` marker, or as a quoted phrase.
 */
object Citations {
    /** A verified source: the quote and where it sits inside the segment it names. */
    data class Ref(val id:String,val quote:String,val offset:Int)
    /** A verified source placed inside the rendered answer. */
    data class Link(val start:Int,val end:Int,val id:String,val offset:Int,val quote:String)

    private val quotedPhrase=Regex("“([^”]+)”|「([^」]+)」|『([^』]+)』|\"([^\"\\n]+)\"")
    private val markerPattern=Regex("""\[\[([^|\]\s]+)\|([\s\S]*?)]]""")

    /** Every `[[片段ID|逐字原文]]` marker in the raw answer, even one spanning a line break. */
    fun markers(text:String):List<Markdown.Citation> = markerPattern.findAll(text)
        .map { Markdown.Citation(it.groupValues[1],it.groupValues[2],it.range.first,it.range.last+1) }.toList()

    /** Checks one candidate reference against the book. */
    private fun verify(index:BookIndex,id:String,quote:String,hint:Int):Ref? {
        if(id.isBlank()||quote.length<2)return null
        val original=index.text(id) ?: return null
        if(!original.contains(quote))return null
        val offset=if(hint>=0&&hint+quote.length<=original.length&&original.regionMatches(hint,quote,0,quote.length)) hint else original.indexOf(quote)
        return if(offset<0)null else Ref(id,quote,offset)
    }

    /** Citations that came with a message, each one checked against the book. */
    fun verified(index:BookIndex,stored:JSONArray?):List<Ref> {
        if(stored==null)return emptyList()
        val found=LinkedHashMap<String,Ref>()
        stored.objects().forEach { c ->
            val ref=verify(index,c.optString("id"),c.optString("quote"),c.optInt("offset",-1))
            if(ref!=null)found.putIfAbsent("${ref.id} ${ref.quote}",ref)
        }
        return found.values.toList()
    }

    /** Quoted phrases the book contains: `「原文」` and the like. */
    fun quoted(index:BookIndex,text:String):List<Ref> {
        val found=LinkedHashMap<String,Ref>()
        quotedPhrase.findAll(text).forEach { match ->
            val quote=match.groupValues.drop(1).firstOrNull{it.isNotEmpty()}.orEmpty()
            if(quote.length<2)return@forEach
            val segment=index.segmentOf(quote) ?: return@forEach
            val id=segment.getString("id")
            val offset=segment.getString("text").indexOf(quote)
            if(offset>=0)found.putIfAbsent("$id $quote",Ref(id,quote,offset))
        }
        return found.values.toList()
    }

    /** Every source an answer claims, each one checked against the book. */
    fun collect(index:BookIndex,text:String,stored:JSONArray?,markers:List<Markdown.Citation>):List<Ref> {
        val found=LinkedHashMap<String,Ref>()
        fun consider(ref:Ref?){ if(ref!=null)found.putIfAbsent("${ref.id} ${ref.quote}",ref) }
        verified(index,stored).forEach { consider(it) }
        markers.forEach { consider(verify(index,it.id,it.quote,-1)) }
        quoted(index,text).forEach { consider(it) }
        return found.values.toList()
    }

    /**
     * Places the sources inside the rendered answer.
     *
     * A marker that closed is already a source, so it becomes a link at once — while the answer
     * is still being written. The text a marker covers is left alone, so the same quote is
     * never linked twice, and an invalid marker cannot borrow another marker's valid link.
     */
    fun links(index:BookIndex,rendered:String,markers:List<Markdown.Citation>,refs:List<Ref>):List<Link> {
        val links=ArrayList<Link>()
        val taken=ArrayList<IntRange>()
        val covered=markers.map{ it.start until it.end }
        fun claim(start:Int,end:Int,id:String,offset:Int,quote:String){
            if(end<=start)return
            if(taken.any{ start<=it.last && end>it.first })return
            links.add(Link(start,end,id,offset,quote));taken.add(start until end)
        }
        markers.forEach { marker ->
            val ref=verify(index,marker.id,marker.quote,-1) ?: return@forEach
            claim(marker.start,marker.end,ref.id,ref.offset,ref.quote)
        }
        refs.forEach { ref ->
            var start=rendered.indexOf(ref.quote)
            while(start>=0){
                val end=start+ref.quote.length
                if(covered.none{ start<=it.last && end>it.first })claim(start,end,ref.id,ref.offset,ref.quote)
                start=rendered.indexOf(ref.quote,end)
            }
        }
        return links.sortedBy{it.start}
    }
}
