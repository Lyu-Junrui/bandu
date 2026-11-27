package cn.aibandu.discussion

import cn.aibandu.data.json
import cn.aibandu.data.obj
import cn.aibandu.data.objects
import org.json.JSONObject
import java.util.UUID

object SelectionDiscussion {
    fun create(book:JSONObject,capture:JSONObject):JSONObject {
        val original=book.getJSONArray("segments").objects()
        val indices=original.mapIndexed{i,s->s.getString("id") to i}.toMap()
        val pieces=mutableListOf<JSONObject>()
        val raw=capture.optJSONArray("pieces")?.objects().orEmpty()
        require(raw.isNotEmpty()){"请先选中正文中的文字"}
        raw.forEach { p ->
            val id=p.getString("id");val index=indices[id]?:throw IllegalArgumentException("选中文字无法定位，请重新选择")
            val text=original[index].getString("text");val start=p.getInt("start");val end=p.getInt("end")
            fun boundary(at:Int)=at==0 || at==text.length || !(text[at].isLowSurrogate() && text[at-1].isHighSurrogate())
            require(start>=0 && end>start && end<=text.length && boundary(start) && boundary(end)) {"选中文字位置不完整，请重新选择"}
            require(p.getString("text")==text.substring(start,end)){"选中文字与原文不一致，请重新选择"}
            val last=pieces.lastOrNull()
            if(last!=null) {
                val previous=indices.getValue(last.getString("id"))
                require(if(previous==index)start==last.getInt("end") else index>previous && original.subList(previous+1,index).all{it.getString("text").isEmpty()} && last.getInt("end")==original[previous].getString("text").length && start==0) {"选中文字不连续，请重新选择"}
                if(previous==index){last.put("end",end).put("text",last.getString("text")+p.getString("text"));return@forEach}
            }
            pieces.add(obj("id" to id,"start" to start,"end" to end,"text" to p.getString("text")))
        }
        val quote=pieces.joinToString("\n"){it.getString("text")}
        require(quote.isNotBlank()){"请先选中正文中的文字"}
        val first=pieces.first();val last=pieces.last()
        fun chapter(p:JSONObject):String {
            val index=indices.getValue(p.getString("id"))
            return book.getJSONArray("chapters").objects().lastOrNull{index>=it.optInt("start") && index<it.optInt("end") }?.optString("title").orEmpty()
        }
        val chapters=listOf(chapter(first),chapter(last)).filter{it.isNotBlank()}.distinct().joinToString(" — ")
        return obj("id" to "selection:${UUID.randomUUID()}","type" to "selection","title" to "选段 · ${quote.take(24).replace('\n',' ')}",
            "quote" to quote,"pieces" to pieces.json(),"chapter" to chapters,
            "start" to indices.getValue(first.getString("id")),"end" to indices.getValue(last.getString("id"))+1,
            "from" to obj("segment" to first.getString("id"),"offset" to first.getInt("start")),
            "to" to obj("segment" to last.getString("id"),"offset" to last.getInt("end")))
    }
    fun sources(book:JSONObject,scope:JSONObject):List<JSONObject> {
        val all=book.getJSONArray("segments").objects();val start=scope.getInt("start");val end=scope.getInt("end")
        return (all.subList(start,end).filter{it.getString("text").isNotEmpty()}+listOfNotNull(all.take(start).lastOrNull{it.getString("text").isNotEmpty()},all.drop(end).firstOrNull{it.getString("text").isNotEmpty()})).map{obj("id" to it.getString("id"),"text" to it.getString("text"))}
    }
}
