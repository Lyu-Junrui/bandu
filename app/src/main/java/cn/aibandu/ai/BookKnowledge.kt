package cn.aibandu.ai

import cn.aibandu.content.BookIndex
import cn.aibandu.data.json
import cn.aibandu.data.obj
import cn.aibandu.data.objects
import cn.aibandu.text.Citations
import cn.aibandu.text.Markdown
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.UUID

/** Knowledge is only changed by an explicitly accepted preview, never by an ordinary answer. */
object BookKnowledge {
    val sections=linkedMapOf("outline" to "全书脉络","concepts" to "关键概念","questions" to "问题与理解","open" to "待探索的问题")
    fun entries(book:JSONObject):JSONArray=book.optJSONArray("knowledgeEntries")?:JSONArray()
    fun draft(book:JSONObject,conv:String):JSONObject?=book.optJSONObject("knowledgeDrafts")?.optJSONObject(conv)
        ?:book.optJSONObject("knowledgeDraft")?.takeIf{it.optString("conversation")==conv}
    fun keepDraft(book:JSONObject,draft:JSONObject) {
        val all=book.optJSONObject("knowledgeDrafts")?:JSONObject().also{book.put("knowledgeDrafts",it)}
        all.put(draft.getString("conversation"),draft);book.put("knowledgeDraft",draft)
    }
    fun ensure(book:JSONObject) {
        if(book.optBoolean("knowledgeInitialized"))return
        val entries=JSONArray()
        val legacy=Rules.lectureText(book).ifBlank{book.optString("memory").trim()}
        if(legacy.isNotBlank())entries.put(obj("id" to "legacy-overview","section" to "outline","title" to "既有全书梳理","text" to legacy,"kind" to "interpretation","sources" to JSONArray(),"conversations" to JSONArray(),"legacy" to true))
        book.put("knowledgeEntries",entries).put("knowledgeVersion",0).put("knowledgeInitialized",true)
    }
    fun discussion(book:JSONObject,convId:String):JSONArray=AiEngine.findConversation(book,convId).getJSONArray("messages").objects()
        .filter{it.optBoolean("complete") && it.optString("text").isNotBlank() && !it.has("error") && it.optString("state")!="incomplete"}
        .map{obj("id" to it.optString("id"),"role" to it.getString("role"),"text" to it.getString("text"),"citations" to (it.optJSONArray("citations")?:JSONArray()))}.json()
    fun fingerprint(book:JSONObject,convId:String):String=MessageDigest.getInstance("SHA-256").digest(discussion(book,convId).toString().toByteArray(Charsets.UTF_8)).joinToString(""){"%02x".format(it)}
    fun sources(book:JSONObject,convId:String):JSONArray {
        val index=BookIndex(book)
        val allowed=discussion(book,convId).objects().flatMap{m->Citations.collect(index,m.getString("text"),m.optJSONArray("citations"),Citations.markers(m.getString("text"))).map{it.id}}.toSet()
        return book.getJSONArray("segments").objects().filter{it.optString("id") in allowed}.map{obj("id" to it.getString("id"),"text" to it.getString("text"))}.json()
    }
    fun preview(book:JSONObject,convId:String,result:JSONObject):JSONObject {
        require(book.optBoolean("knowledgeInitialized")){"请先打开本书知识"}
        require(discussion(book,convId).objects().any{it.optString("role")=="assistant"}){"这轮讨论还没有完整回答，暂时无需整理"}
        val changes=result.optJSONArray("changes")?:error("整理结果缺少 changes，请重试")
        require(changes.length()<=12){"一次整理最多 12 处更新，请缩小讨论范围"}
        val original=sources(book,convId).objects().associate{it.getString("id") to it.getString("text")}
        val available=original.keys
        val existing=entries(book).objects()
        val seen=mutableSetOf<String>()
        val clean=JSONArray()
        changes.objects().forEach { raw ->
            val section=raw.optString("section");val title=raw.optString("title").trim();val rawText=raw.optString("text").trim()
            require(Citations.markers(rawText).all{it.quote.length>=2 && original[it.id]?.contains(it.quote)==true}){"整理中有无法核实的原文引句，请重试"}
            val text=Markdown.parse(rawText).text.trim()
            require(section in sections && title.isNotBlank() && title.length<=120 && text.isNotBlank() && text.length<=12000){"整理条目不完整或过长，请重试"}
            val requested=raw.optString("target")
            val target=if(requested.isBlank())existing.firstOrNull{it.optString("section")==section && it.optString("title")==title} else existing.firstOrNull{it.getString("id")==requested}
            require(requested.isBlank() || target!=null){"整理结果引用了不存在的知识，请重试"}
            require(seen.add(target?.getString("id")?:"$section:$title")){"整理结果重复修改同一主题，请重试"}
            val refs=raw.optJSONArray("sources")?:JSONArray()
            require((0 until refs.length()).all{refs.optString(it) in available}){"整理来源不在本轮讨论的已核实原文中，请重试"}
            val kind=raw.optString("kind","interpretation")
            require(kind in listOf("interpretation","author")){"整理条目缺少有效的观点类型"}
            require(kind!="author" || refs.length()>0){"作者观点需要原文依据，请改为 AI 解读或重新整理"}
            if(target!=null && target.optString("text")==text && target.optString("title")==title && target.optString("section")==section && target.optString("kind")==kind)return@forEach
            val mergedSources=union(target?.optJSONArray("sources"),refs)
            val conversations=union(target?.optJSONArray("conversations"),JSONArray().put(convId))
            clean.put(obj("id" to (target?.getString("id")?:UUID.randomUUID().toString()),"target" to (target?.getString("id")?:""),"section" to section,"title" to title,"text" to text,"kind" to kind,
                "sources" to mergedSources,"newSources" to refs,"conversations" to conversations,"old" to (target?.optString("text")?:"")))
        }
        return obj("id" to UUID.randomUUID().toString(),"book" to book.getString("id"),"baseVersion" to book.optInt("knowledgeVersion"),"conversation" to convId,"fingerprint" to fingerprint(book,convId),"created" to System.currentTimeMillis(),"changes" to clean)
    }
    private fun union(a:JSONArray?,b:JSONArray):JSONArray=(((a?:JSONArray()).let{v->(0 until v.length()).map{v.getString(it)}})+(0 until b.length()).map{b.getString(it)}).distinct().let{JSONArray(it)}
    private fun snapshot(book:JSONObject,reason:String,at:Long) {
        val revisions=book.optJSONArray("knowledgeRevisions")?:JSONArray().also{book.put("knowledgeRevisions",it)}
        revisions.put(obj("id" to UUID.randomUUID().toString(),"version" to book.optInt("knowledgeVersion"),"entries" to JSONArray(entries(book).toString()),"at" to at,"reason" to reason))
        while(revisions.length()>30)revisions.remove(0)
    }
    fun save(book:JSONObject,draft:JSONObject):Boolean {
        require(book.getString("id")==draft.getString("book")){"整理草稿不属于这本书"}
        require(book.optInt("knowledgeVersion")==draft.getInt("baseVersion")){"本书知识已更新，请返回讨论重新整理"}
        val changes=draft.getJSONArray("changes")
        if(changes.length()==0)return false
        // Revalidate edited text and provenance against the live book before any write.
        val checked=preview(book,draft.getString("conversation"),obj("changes" to changes.objects().map{c->JSONObject(c.toString()).put("sources",c.getJSONArray("newSources"))}.json()))
        val effective=checked.getJSONArray("changes")
        if(effective.length()==0)return false
        val next=JSONArray(entries(book).toString())
        effective.objects().forEach{change->
            val entry=JSONObject(change.toString());listOf("target","old","newSources").forEach{entry.remove(it)}
            val at=next.objects().indexOfFirst{it.getString("id")==change.getString("target")}
            if(at>=0)next.put(at,entry) else next.put(entry)
        }
        require(next.objects().sumOf{it.optString("text").length}<=60000){"本书知识已超过 6 万字，请先精简已有条目"}
        val now=System.currentTimeMillis();snapshot(book,"整理前的知识",now)
        book.put("knowledgeEntries",next).put("knowledgeVersion",book.optInt("knowledgeVersion")+1).put("knowledgeUpdated",now)
            .put("knowledgeLastChange",obj("added" to effective.objects().count{it.optString("target").isBlank()},"updated" to effective.objects().count{it.optString("target").isNotBlank()},"conversation" to draft.getString("conversation")))
        val organized=book.optJSONObject("knowledgeOrganized")?:JSONObject().also{book.put("knowledgeOrganized",it)}
        organized.put(draft.getString("conversation"),draft.getString("fingerprint"));book.optJSONObject("knowledgeDrafts")?.remove(draft.getString("conversation"))
        if(book.optJSONObject("knowledgeDraft")?.optString("conversation")==draft.getString("conversation"))book.remove("knowledgeDraft")
        return true
    }
    fun restore(book:JSONObject,revision:JSONObject) {
        val target=JSONArray(revision.getJSONArray("entries").toString());val now=System.currentTimeMillis()
        snapshot(book,"恢复前的知识",now)
        book.put("knowledgeEntries",target).put("knowledgeVersion",book.optInt("knowledgeVersion")+1).put("knowledgeUpdated",now).put("knowledgeOrganized",JSONObject())
        book.remove("knowledgeLastChange");book.remove("knowledgeDraft")
    }
}
