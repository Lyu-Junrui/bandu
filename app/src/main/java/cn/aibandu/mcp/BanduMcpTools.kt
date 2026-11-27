package cn.aibandu.mcp

import cn.aibandu.ai.BookKnowledge
import cn.aibandu.ai.BookOverview
import cn.aibandu.ai.Rules
import cn.aibandu.data.Store
import cn.aibandu.data.json
import cn.aibandu.data.obj
import cn.aibandu.data.objects
import cn.aibandu.notes.NoteContent
import cn.aibandu.reader.FullTextSearch
import cn.aibandu.text.Citations
import cn.aibandu.text.Markdown
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal class BanduMcpTools(private val store: Store) {
    fun call(name: String, args: JSONObject): JSONObject = when(name) {
        "list_books" -> {
            val (books,next)=store.shelfPage(args.number("offset",0),args.number("limit",20,1,50))
            obj("books" to books.map(::bookInfo).json(),"next_offset" to (next?:JSONObject.NULL))
        }
        "get_reading_context" -> readingContext(args)
        "get_book_outline" -> outline(book(args),args)
        "read_book_content" -> passages(book(args),args)
        "search_book" -> search(book(args),args)
        "get_book_knowledge" -> knowledge(book(args),args)
        "save_reading_note" -> saveNote(args)
        else -> throw IllegalArgumentException("未知工具：$name")
    }

    private fun readingContext(args: JSONObject): JSONObject {
        val selected=if(args.has("book_id"))args.bookId() else store.read("readingTarget").optString("id")
        val current=selected.takeIf {bookIdPattern.matches(it)}?.let(store::read)?.takeIf { it.has("id") }
        if(current==null && args.has("book_id"))throw IllegalArgumentException("书籍不存在")
        if(current==null)return obj("book" to JSONObject.NULL,"message" to "手机尚无可用的最近阅读位置。请先打开书籍，或使用 list_books 选择书籍。")
        val position=current.optJSONObject("position")
        val segments=current.array("segments")
        val id=position?.optString("segment").orEmpty()
        val index=id.removePrefix("s").toIntOrNull()?.takeIf { segments.optJSONObject(it)?.optString("id")==id }
        val chapter=current.array("chapters").objects().asSequence()
            .filter { index!=null && index>=it.optInt("start") && index<it.optInt("end") }
            .maxWithOrNull(compareBy<JSONObject>{it.optInt("depth")}.thenBy{it.optInt("start")})
        val text=index?.let { segments.getJSONObject(it).optString("text") }.orEmpty()
        val offset=safeBoundary(text,(position?.optInt("offset")?:0).coerceIn(0,text.length))
        return obj(
            "book" to bookInfo(current),"segment_id" to id,"segment_index" to (index?:JSONObject.NULL),
            "offset" to offset,"chapter" to (chapter?.let(::chapterInfo)?:JSONObject.NULL),
            "excerpt" to text.substring(safeBoundary(text,(offset-300).coerceAtLeast(0)),safeBoundary(text,(offset+700).coerceAtMost(text.length)))
        )
    }

    private fun outline(book: JSONObject,args: JSONObject): JSONObject = page(book.array("chapters"),args,40,100,::chapterInfo)

    private fun passages(book: JSONObject,args: JSONObject): JSONObject {
        val segments=book.array("segments")
        val chapter=args.optionalText("chapter_id",80)?.let { id ->
            book.array("chapters").objects().firstOrNull { it.optString("id")==id }
                ?:throw IllegalArgumentException("章节不存在，请先查询目录")
        }
        val first=chapter?.optInt("start")?.coerceIn(0,segments.length())?:0
        val end=chapter?.optInt("end")?.coerceIn(first,segments.length())?:segments.length()
        var index=args.number("segment_index",first,first,end)
        var offset=args.number("character_offset",0)
        var remaining=args.number("max_characters",6000,100,12000)
        val result=JSONArray()
        require(index<end || offset==0) { "正文位置超出范围" }
        while(index<end && remaining>0 && result.length()<60) {
            val segment=segments.getJSONObject(index)
            val text=segment.optString("text")
            require(offset<=text.length && safeBoundary(text,offset)==offset) { "请使用上一页返回的字符位置" }
            var until=safeBoundary(text,offset+minOf(text.length-offset,remaining))
            if(until==offset && offset<text.length) {
                if(result.length()>0)break
                until=offset+2
            }
            if(until>offset) {
                result.put(obj("segment_id" to segment.getString("id"),"segment_index" to index,
                    "start_offset" to offset,"end_offset" to until,"text" to text.substring(offset,until)))
                remaining-=until-offset
            }
            if(until<text.length){offset=until;break}
            index++
            offset=0
        }
        val next=if(index<end)obj("segment_index" to index,"character_offset" to offset) else JSONObject.NULL
        return obj("book_id" to book.getString("id"),"chapter" to (chapter?.let(::chapterInfo)?:JSONObject.NULL),
            "segments" to result,"next" to next)
    }

    private fun search(book: JSONObject,args: JSONObject): JSONObject {
        val hits=FullTextSearch(book).search(args.text("query",100)){Thread.currentThread().isInterrupted}
        val offset=args.number("offset",0)
        val end=(offset.toLong()+args.number("limit",20,1,50)).coerceAtMost(hits.size.toLong()).toInt()
        val items=(offset until end).map { i ->
            val h=hits[i]
            obj("segment_id" to h.segment,"offset" to h.offset,"chapter" to clipped(h.chapter,240),
                "excerpt" to h.snippet,"match_start" to h.matchStart,"match_end" to h.matchEnd)
        }.json()
        return obj("items" to items,"total" to hits.size,"next_offset" to (end.takeIf { it<hits.size }?:JSONObject.NULL))
    }

    private fun knowledge(book: JSONObject,args: JSONObject): JSONObject = when(args.optionalText("kind",20)?:"overview") {
        "overview","memory" -> {
            val body=if (args.optString("kind")=="memory")book.optString("memory") else BookOverview.text(book)
            val start=args.number("offset",0,0,body.length)
            require(safeBoundary(body,start)==start){"请使用上一页返回的字符位置"}
            val end=safeBoundary(body,start+minOf(8000,body.length-start))
            obj("text" to body.substring(start,end),"next_offset" to (end.takeIf{it<body.length}?:JSONObject.NULL))
        }
        "notes" -> page(book.array("notes"),args,3,10,::knowledgeEntry)
        "knowledge" -> page(BookKnowledge.entries(book),args,3,10,::knowledgeEntry)
        else -> throw IllegalArgumentException("未知资料类型")
    }

    private fun saveNote(args: JSONObject): JSONObject {
        val bookId=args.bookId()
        val requestId=args.text("request_id",80)
        val title=args.text("title",120)
        val body=args.text("markdown",12000)
        require(Markdown.parse(body).text.isNotBlank()) {"笔记正文为空"}
        val markers=Citations.markers(body)
        require(markers.size<=20) {"一次最多可保存 20 处引用"}
        val noteId=UUID.nameUUIDFromBytes("bandu-mcp:$bookId:$requestId".toByteArray(Charsets.UTF_8)).toString()
        val fingerprint=java.security.MessageDigest.getInstance("SHA-256")
            .digest(obj("title" to title,"markdown" to body).toString().toByteArray(Charsets.UTF_8))
            .joinToString(""){"%02x".format(it)}
        var duplicate=false
        store.update(bookId) { book ->
            require(book.optString("id")==bookId) {"书籍不存在"}
            val notes=book.optJSONArray("notes")?:JSONArray().also { book.put("notes",it) }
            val existing=notes.objects().firstOrNull { it.optString("id")==noteId }
            if(existing!=null){
                require(existing.optString("mcpFingerprint")==fingerprint) {"请求编号已用于另一条笔记"}
                duplicate=true
                return@update
            }
            val raw=markers.map { obj("id" to it.id,"quote" to it.quote) }.json()
            val verified=Rules.citations(book,raw)
            require(verified.length()==raw.length()) {"有引用未在对应段落中逐字找到，请核对后再保存"}
            val note=NoteContent.record(obj("text" to body,"citations" to verified),"book","",noteId,System.currentTimeMillis())
            notes.put(note.put("title",title).put("scopeTitle","电脑伴读").put("mcpFingerprint",fingerprint))
        }
        return obj("note_id" to noteId,"book_id" to bookId,"already_saved" to duplicate)
    }

    private fun book(args: JSONObject): JSONObject = store.read(args.bookId()).also {
        require(it.has("id")) {"书籍不存在"}
    }

    private fun bookInfo(b: JSONObject) = obj("book_id" to b.getString("id"),"title" to clipped(b.optString("title"),300),
        "author" to clipped(b.optString("author"),240))

    private fun chapterInfo(c: JSONObject) = obj("chapter_id" to c.getString("id"),"title" to clipped(c.optString("title"),240),
        "depth" to c.optInt("depth"),"start_segment" to c.optInt("start"),"end_segment_exclusive" to c.optInt("end"))

    private fun knowledgeEntry(item: JSONObject): JSONObject {
        val text=item.optString("text")
        return obj("id" to item.optString("id"),"title" to clipped(item.optString("title"),240),
            "section" to item.optString("section"),"kind" to item.optString("kind"),
            "text" to clipped(text,12000),"truncated" to (text.length>12000))
    }

    private fun page(source: JSONArray,args: JSONObject,defaultLimit: Int,maxLimit: Int,map: (JSONObject)->JSONObject): JSONObject {
        val offset=args.number("offset",0)
        val end=(offset.toLong()+args.number("limit",defaultLimit,1,maxLimit)).coerceAtMost(source.length().toLong()).toInt()
        return obj("items" to (offset until end).map{map(source.getJSONObject(it))}.json(),
            "next_offset" to (end.takeIf { it<source.length() }?:JSONObject.NULL))
    }

    private fun JSONObject.bookId() = text("book_id",80).also {
        require(bookIdPattern.matches(it)) {"书籍 ID 无效"}
    }
    private fun JSONObject.array(key: String) = optJSONArray(key)?:JSONArray()
    private fun JSONObject.text(key: String,max: Int) = optionalText(key,max)
        ?:throw IllegalArgumentException("缺少 $key")
    private fun JSONObject.optionalText(key: String,max: Int): String? {
        if(!has(key))return null
        val value=opt(key) as? String
        require(value!=null && value.isNotBlank() && value.length<=max) {"$key 应为 1 到 $max 个字符"}
        return value
    }
    private fun JSONObject.number(key: String,default: Int,min: Int=0,max: Int=Int.MAX_VALUE): Int {
        if(!has(key))return default
        val raw=opt(key) as? Number
        val number=raw?.toLong()
        require(number!=null && number in min.toLong()..max.toLong() && number.toDouble()==raw.toDouble()) {"$key 应为 $min 到 $max 的整数"}
        return number.toInt()
    }
    private fun safeBoundary(text: String,offset: Int): Int =
        if(offset>0 && offset<text.length && text[offset].isLowSurrogate() && text[offset-1].isHighSurrogate()) offset-1 else offset

    private fun clipped(text: String,max: Int) = text.substring(0,safeBoundary(text,text.length.coerceAtMost(max)))

    companion object {
        private val bookIdPattern=Regex("book:[A-Za-z0-9-]+")
    }
}
