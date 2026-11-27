package cn.aibandu

import org.json.JSONArray
import org.json.JSONObject

object Rules {
    /** Long-term lecture memory maintained by the AI itself; not a user-facing editor. */
    const val LECTURE_LIMIT=6000
    const val LECTURE_MIN_APPEND=20
    fun lectureText(book: JSONObject): String = book.optString("lectureDoc").trim()
    /**
     * Applies one AI-issued memory update. Returns the new version, or 0 when nothing changed.
     * Appends are de-duplicated and bounded so repeated rounds cannot grow the prompt forever.
     */
    fun applyLectureUpdate(book: JSONObject, update: JSONObject?, at: Long=System.currentTimeMillis()): Int {
        if(update==null)return 0
        val mode=if(update.optString("mode")=="replace")"replace" else "append"
        val content=update.optString("content").trim()
        if(content.length<(if(mode=="append")LECTURE_MIN_APPEND else 1))return 0
        val current=lectureText(book)
        if(mode=="append" && current.contains(content))return 0
        val next=when {
            mode=="replace" -> content.take(LECTURE_LIMIT)
            current.isBlank() -> content.take(LECTURE_LIMIT)
            else -> (current+"\n\n"+content).take(LECTURE_LIMIT)
        }
        if(next==current)return 0
        val revisions=book.optJSONArray("lectureRevisions")?:JSONArray().also {book.put("lectureRevisions",it)}
        if(current.isNotBlank()) {
            revisions.put(obj("text" to current,"mode" to mode,"reason" to update.optString("reason").take(200),"at" to at))
            while(revisions.length()>20)revisions.remove(0)
        }
        val version=book.optInt("lectureDocVersion")+1
        book.put("lectureDoc",next).put("lectureDocVersion",version).put("lectureDocUpdated",at)
        if(update.optString("reason").isNotBlank())book.put("lectureDocReason",update.optString("reason").take(200))
        return version
    }
    fun analysisLabel(book: JSONObject,configured: Boolean): String {
        if(!BookOverview.needsGeneration(book))return "本书总览已生成"
        val raw=book.optString("status").takeUnless{it in listOf("全书理解完成","全书理解已完成")}.orEmpty()
        val phase=when {
            book.optBoolean("analysisPaused") -> "总览生成已暂停"
            raw.isNotBlank() && raw !in listOf("等待接口配置","等待分析") -> raw
            configured -> "等待生成本书总览"
            else -> "配置接口后，开启 AI 伴读"
        }
        return phase
    }
    fun readingFraction(book: JSONObject): Double {
        val segments=book.optJSONArray("segments")?.objects()?:return 0.0
        val position=book.optJSONObject("position")?:return 0.0
        val index=segments.indexOfFirst{it.optString("id")==position.optString("segment")}
        if(index<0)return 0.0
        val total=segments.sumOf{it.optString("text").length.toLong()}.coerceAtLeast(1)
        val before=segments.take(index).sumOf{it.optString("text").length.toLong()}
        val offset=position.optInt("offset").coerceIn(0,segments[index].optString("text").length)
        return ((before+offset).toDouble()/total).coerceIn(0.0,1.0)
    }
    private fun rank(p: JSONObject): Long = p.optString("segment").removePrefix("s").toLongOrNull()?.times(10000000L)?.plus(p.optInt("offset")) ?: -1
    fun pageOverlaps(a: JSONObject,b: JSONObject): Boolean {
        val af=a.optJSONObject("from")?:return false;val at=a.optJSONObject("to")?:return false
        val bf=b.optJSONObject("from")?:return false;val bt=b.optJSONObject("to")?:return false
        return rank(af)<rank(bt) && rank(bf)<rank(at)
    }
    fun recentHistory(messages: JSONArray,maxChars: Int): JSONArray {
        val kept=mutableListOf<JSONObject>();var cost=0
        for(m in messages.objects().filter {it.optBoolean("complete")}.asReversed()) {
            val item=obj("role" to m.getString("role"),"text" to m.optString("text"))
            if(cost+item.toString().length>maxChars) {
                if(kept.isEmpty())kept.add(obj("role" to m.getString("role"),"text" to (m.optString("text").take((maxChars-100).coerceAtLeast(0))+"[较长消息已截断，请勿猜测省略内容]")))
                break
            }
            cost+=item.toString().length;kept.add(item)
        }
        return kept.asReversed().json()
    }
    fun chunks(segments: JSONArray, maxChars: Int): List<JSONObject> {
        require(maxChars >= 128)
        val parts = mutableListOf<JSONObject>()
        segments.objects().forEach { s ->
            val text = s.getString("text")
            if(text.isNotBlank()) text.chunked((maxChars-64).coerceAtLeast(64)).forEachIndexed { i,t -> parts.add(obj("id" to "${s.getString("id")}:$i","source" to s.getString("id"),"text" to t)) }
        }
        val result = mutableListOf<JSONObject>()
        var group = JSONArray(); var size = 0
        parts.forEach { p ->
            val cost = p.toString().length
            if (size + cost > maxChars && group.length() > 0) { result.add(obj("parts" to group)); group = JSONArray(); size = 0 }
            group.put(p); size += cost
        }
        if(group.length()>0) result.add(obj("parts" to group))
        return result
    }
    fun citations(book: JSONObject, raw: JSONArray?): JSONArray {
        val segments = book.getJSONArray("segments").objects().associateBy { it.getString("id") }
        return raw?.objects()?.mapNotNull { c ->
            val source = segments[c.optString("id")] ?: return@mapNotNull null
            val q = c.optString("quote").trim()
            val start = source.getString("text").indexOf(q)
            if (q.length < 2 || start < 0) null else obj("id" to c.getString("id"),"quote" to q,"offset" to start)
        }?.take(20)?.json() ?: JSONArray()
    }
    fun canAccept(book: JSONObject, proposal: JSONObject): Boolean = proposal.optString("status","pending") == "pending" && book.optInt("memoryVersion") == proposal.optInt("baseVersion",-1)
    fun parse(text: String): JSONObject {
        val t = text.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val parsed=try {JSONObject(t)} catch(_:org.json.JSONException) {throw IllegalArgumentException("AI返回的JSON格式不完整，未保存；请重试。")}
        return parsed.also { result ->
            fun clean(value: Any?) {
                when(value) {
                    is JSONObject -> value.keys().asSequence().toList().forEach { key -> if(value.isNull(key))value.remove(key) else clean(value.opt(key)) }
                    is JSONArray -> for(i in 0 until value.length())clean(value.opt(i))
                }
            }
            clean(result)
        }.also {
            if(it.has("answer"))answer(it)
            require(it.has("answer") || (it.optJSONArray("retrieve")?.length()?:0)>0) { "AI 返回为空或缺少 answer；未保存为完整回答" }
        }
    }
    fun answer(value: JSONObject): String {
        val text=value.opt("answer")
        require(text is String && text.isNotBlank() && text.trim()!="null") { "AI answer 必须是非空文本；未保存为完整回答" }
        return text
    }

    fun scope(book: JSONObject, scope: JSONObject): List<JSONObject> {
        val list = book.getJSONArray("segments").objects()
        val start = scope.optInt("start",0).coerceIn(0,list.size)
        val end = scope.optInt("end",list.size).coerceIn(start,list.size)
        return list.subList(start,end)
    }
    fun pageKey(start: JSONObject, end: JSONObject) = "page:${start.getString("segment")}:${start.getInt("offset")}:${end.getString("segment")}:${end.getInt("offset")}"
    fun pageContains(scope: JSONObject, position: JSONObject): Boolean {
        val start = scope.optJSONObject("from") ?: return false
        val end = scope.optJSONObject("to") ?: return false
        fun rank(p: JSONObject): Long = p.optString("segment").removePrefix("s").toLongOrNull()?.times(10000000L)?.plus(p.optInt("offset")) ?: -1
        val value = rank(position)
        return value >= rank(start) && value < rank(end)
    }
}
