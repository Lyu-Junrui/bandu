package cn.aibandu
import org.json.JSONObject
object StreamDecoder {
    fun content(message: JSONObject?): String {
        val value=message?.opt("content")
        if(value==null || value===JSONObject.NULL)return ""
        require(value is String) { "接口 content 必须是文本" }
        return value
    }
    fun decode(lines: Sequence<String>, onUsage: (JSONObject)->Unit = {}, onDelta: (String)->Unit = {}): String {
        val output=StringBuilder();var finish="";var done=false;val event=StringBuilder()
        fun dispatch() {
            if(event.isEmpty())return
            val data=event.toString().trim();event.setLength(0)
            if(data=="[DONE]"){done=true;return}
            val item=JSONObject(data)
            require(!item.has("error")) { "接口流返回错误" }
            item.optJSONObject("usage")?.let(onUsage)
            val choices=item.optJSONArray("choices")?:return
            if(choices.length()==0)return
            val c=choices.getJSONObject(0)
            val text=content(c.optJSONObject("delta"))
            if(text.isNotEmpty()){output.append(text);onDelta(text)}
            if(!c.isNull("finish_reason"))finish=c.optString("finish_reason")
        }
        for(line in lines){
            if(line.isBlank()){dispatch();if(done)break}
            else if(line.startsWith("data:")){if(event.isNotEmpty())event.append('\n');event.append(line.removePrefix("data:").trimStart())}
        }
        dispatch()
        require(finish=="stop") { if(finish=="length")"这次输出被接口的输出上限截断，未保存：请让它写短一点（例如“分几次写，每次一小节”），或改用输出上限更大的模型。" else "回答未完成（${finish.ifBlank { "连接中断" }}）；未执行保存动作" }
        require(output.isNotBlank()) { "接口返回空回复" }
        return output.toString()
    }
}
