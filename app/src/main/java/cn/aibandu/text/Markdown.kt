package cn.aibandu.text

/**
 * A small markdown reader for model output.
 *
 * The text arrives one chunk at a time, so the parser has to survive a half-written line:
 * `**bo` stays readable, and `[[s12|知识需` shows only the quote text that has arrived so far,
 * turning into a source link the moment the marker closes.
 *
 * The parser is deliberately plain Kotlin: no Android types, so it can be tested on the JVM.
 */
object Markdown {
    enum class Kind { BOLD, ITALIC, STRIKE, CODE, HEADING, QUOTE, BULLET, ORDERED, CODE_BLOCK, RULE }
    data class Style(val start:Int,val end:Int,val kind:Kind,val level:Int=0)
    data class Citation(val id:String,val quote:String,val start:Int,val end:Int)
    class Doc(val text:String,val styles:List<Style>,val citations:List<Citation>)

    private val headingLine=Regex("^\\s{0,3}(#{1,6})\\s+(.*)$")
    private val bulletLine=Regex("^\\s*[-*+]\\s+(.*)$")
    private val orderedLine=Regex("^\\s*(\\d{1,3})[.)]\\s+(.*)$")
    private val ruleLine=Regex("^\\s*(?:([-*_])\\s*){3,}$")
    private val fenceLine=Regex("^\\s*(```|~~~)")
    private val markerId=Regex("^[^|\\]\\s]+$")

    /**
     * @param streaming true while the answer is still arriving: a half-written marker shows
     *   the quote text instead of raw punctuation.
     */
    fun parse(raw:String,streaming:Boolean=false):Doc {
        val out=StringBuilder()
        val styles=ArrayList<Style>()
        val citations=ArrayList<Citation>()
        fun mark(start:Int,end:Int,kind:Kind,level:Int=0){ if(end>start)styles.add(Style(start,end,kind,level)) }

        /** Inline marks inside one line. */
        fun inline(content:String){
            var i=0;val n=content.length
            while(i<n){
                val c=content[i]
                when {
                    // [[segmentId|逐字原文]] — the source marker the model is asked to write.
                    c=='[' && content.startsWith("[[",i)->{
                        val close=content.indexOf("]]",i+2)
                        if(close<0){
                            // Still arriving: show the quote text, never the raw marker.
                            if(streaming){
                                val pipe=content.indexOf('|',i+2)
                                if(pipe>=0)out.append(content.substring(pipe+1))
                            } else out.append(content.substring(i))
                            i=n
                        } else {
                            val body=content.substring(i+2,close)
                            val pipe=body.indexOf('|')
                            val id=if(pipe<0)"" else body.substring(0,pipe).trim()
                            if(pipe<0||!markerId.matches(id)){ out.append(content.substring(i,close+2));i=close+2 }
                            else {
                                val quote=body.substring(pipe+1)
                                val s=out.length
                                out.append(quote)
                                citations.add(Citation(id,quote,s,out.length))
                                i=close+2
                            }
                        }
                    }
                    c=='`'->{
                        val close=content.indexOf('`',i+1)
                        if(close<0){ out.append('`');i++ }
                        else { val s=out.length;out.append(content.substring(i+1,close));mark(s,out.length,Kind.CODE);i=close+1 }
                    }
                    content.startsWith("**",i)->{
                        val close=content.indexOf("**",i+2)
                        if(close<0){ out.append("**");i+=2 }
                        else {
                            val inner=content.substring(i+2,close)
                            if(inner.isEmpty()||inner.first().isWhitespace()||inner.last().isWhitespace()){ out.append("**");i+=2 }
                            else { val s=out.length;out.append(inner);mark(s,out.length,Kind.BOLD);i=close+2 }
                        }
                    }
                    content.startsWith("~~",i)->{
                        val close=content.indexOf("~~",i+2)
                        if(close<0){ out.append("~~");i+=2 }
                        else { val s=out.length;out.append(content.substring(i+2,close));mark(s,out.length,Kind.STRIKE);i=close+2 }
                    }
                    c=='*'->{
                        val close=content.indexOf('*',i+1)
                        if(close<0){ out.append('*');i++ }
                        else {
                            val inner=content.substring(i+1,close)
                            if(inner.isEmpty()||inner.first().isWhitespace()||inner.last().isWhitespace()){ out.append('*');i++ }
                            else { val s=out.length;out.append(inner);mark(s,out.length,Kind.ITALIC);i=close+1 }
                        }
                    }
                    c=='_'&&content.getOrNull(i-1)?.isLetterOrDigit()!=true->{
                        val close=content.indexOf('_',i+1)
                        if(close<0){ out.append('_');i++ }
                        else {
                            val inner=content.substring(i+1,close)
                            if(inner.isEmpty()||inner.first().isWhitespace()||inner.last().isWhitespace()||content.getOrNull(close+1)?.isLetterOrDigit()==true){ out.append('_');i++ }
                            else { val s=out.length;out.append(inner);mark(s,out.length,Kind.ITALIC);i=close+1 }
                        }
                    }
                    else->{ out.append(c);i++ }
                }
            }
        }

        val lines=raw.split('\n')
        var index=0
        while(index<lines.size){
            val line=lines[index]
            if(fenceLine.containsMatchIn(line)){
                index++
                val block=StringBuilder()
                while(index<lines.size&&!fenceLine.containsMatchIn(lines[index])){ block.append(lines[index].trimEnd());block.append('\n');index++ }
                if(index<lines.size)index++
                val s=out.length
                out.append(block.toString().trimEnd('\n'))
                mark(s,out.length,Kind.CODE_BLOCK)
                out.append('\n')
                continue
            }
            if(ruleLine.matches(line)){
                val start=out.length
                out.append('\n');mark(start,out.length,Kind.RULE)
                index++;continue
            }
            val heading=headingLine.find(line)
            if(heading!=null){
                val s=out.length
                inline(heading.groupValues[2])
                mark(s,out.length,Kind.HEADING,heading.groupValues[1].length)
                out.append('\n');index++;continue
            }
            val trimmed=line.trimStart()
            if(trimmed.startsWith(">")){
                val s=out.length
                inline(trimmed.removePrefix(">").trimStart())
                mark(s,out.length,Kind.QUOTE)
                out.append('\n');index++;continue
            }
            val bullet=bulletLine.find(line)
            if(bullet!=null){
                val s=out.length
                out.append("· ")
                inline(bullet.groupValues[1])
                mark(s,out.length,Kind.BULLET)
                out.append('\n');index++;continue
            }
            val ordered=orderedLine.find(line)
            if(ordered!=null){
                val s=out.length
                out.append(ordered.groupValues[1]).append(". ")
                inline(ordered.groupValues[2])
                mark(s,out.length,Kind.ORDERED)
                out.append('\n');index++;continue
            }
            inline(line)
            out.append('\n');index++
        }
        return Doc(out.toString().trimEnd('\n'),styles,citations)
    }
}
