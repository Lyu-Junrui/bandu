package cn.aibandu.reader

import cn.aibandu.data.objects
import org.json.JSONObject

data class SearchHit(val segment:String,val offset:Int,val chapter:String,val snippet:String,val matchStart:Int,val matchEnd:Int)

/** Searches the immutable import index; offsets always address the original UTF-16 text. */
class FullTextSearch(book:JSONObject) {
    private data class Passage(val id:String,val text:String)
    private data class Chapter(val title:String,val start:Int,val end:Int,val depth:Int)
    private data class Matches(val passage:Passage,val chapter:String,val offsets:IntArray,val until:Int)
    private val title=book.optString("title")
    private val passages=book.optJSONArray("segments")?.objects()?.map{Passage(it.getString("id"),it.optString("text"))}?:emptyList()
    private val chapters=book.optJSONArray("chapters")?.objects()?.map{Chapter(it.optString("title"),it.optInt("start"),it.optInt("end"),it.optInt("depth"))}?:emptyList()

    fun search(query:String,isCancelled:()->Boolean={false}):List<SearchHit> {
        val keyword=query.trim()
        if(keyword.isEmpty())return emptyList()
        val blocks=ArrayList<Matches>()
        var total=0
        passages.forEachIndexed { index,p ->
            if(isCancelled())return emptyList()
            val number=p.id.removePrefix("s").toIntOrNull()?:index
            val chapter=chapters.filter{number>=it.start && number<it.end}.maxWithOrNull(compareBy<Chapter>{it.depth}.thenBy{-(it.end.toLong()-it.start)})?.title?.takeIf{it.isNotBlank()}?:title
            var from=0
            var positions=IntArray(64)
            var count=0
            while(from<=p.text.length-keyword.length) {
                if(isCancelled())return emptyList()
                val at=p.text.indexOf(keyword,from,ignoreCase=true)
                if(at<0)break
                if(count==positions.size)positions=positions.copyOf(positions.size*2)
                positions[count++]=at
                from=at+1 // Overlapping occurrences are distinct locations too.
            }
            if(count>0) {
                total+=count
                blocks.add(Matches(p,chapter,positions.copyOf(count),total))
            }
        }
        // Dense searches retain compact offsets. Context is generated only for requested rows.
        if(total==0)return emptyList()
        return object:AbstractList<SearchHit>() {
            override val size=total
            override fun get(index:Int):SearchHit {
                if(index !in 0 until size)throw IndexOutOfBoundsException("$index / $size")
                var low=0;var high=blocks.lastIndex
                while(low<high){val mid=(low+high) ushr 1;if(index<blocks[mid].until)high=mid else low=mid+1}
                val block=blocks[low]
                val position=index-(block.until-block.offsets.size)
                return hit(block.passage.id,block.passage.text,block.offsets[position],keyword.length,block.chapter)
            }
        }
    }

    private fun hit(id:String,text:String,at:Int,length:Int,chapter:String):SearchHit {
        val end=at+length
        var start=at
        while(start>0 && at-start<65 && text[start-1] !in "。！？!?；;\n\r.")start--
        var stop=end
        while(stop<text.length && stop-end<65 && text[stop] !in "。！？!?；;\n\r.")stop++
        if(stop<text.length && text[stop] in "。！？!?；;.")stop++
        while(start<at && text[start].isWhitespace())start++
        if(start>0 && text[start].isLowSurrogate() && text[start-1].isHighSurrogate())start--
        if(stop<text.length && stop>0 && text[stop-1].isHighSurrogate() && text[stop].isLowSurrogate())stop++
        val prefix=if(start>0 && text[start-1] !in "。！？!?；;\n\r.")"…" else ""
        val suffix=if(stop<text.length && text[stop-1] !in "。！？!?；;\n\r.")"…" else ""
        return SearchHit(id,at,chapter,prefix+text.substring(start,stop)+suffix,prefix.length+at-start,prefix.length+end-start)
    }
}
