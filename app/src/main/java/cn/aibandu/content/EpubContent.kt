package cn.aibandu.content

import cn.aibandu.data.objects
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.safety.Cleaner
import org.jsoup.safety.Safelist
import java.io.File

/** Reading DOM is rebuilt from the publication, independently of the immutable AI index.
 * Existing segment IDs, normalized text and UTF-16 offsets remain the reference contract.
 * Like epub.js, keep the document tree; apply reader preferences after publisher typography.
 */
object EpubContent {
    private val blocks=setOf("p","div","section","h1","h2","h3","h4","h5","h6","li","pre","blockquote","table","figure","ul","ol","tr","td","th","hr")
    private val whitespace=Regex("[\\s\\u00a0]+")
    private fun escape(s:String)=s.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;")
    private fun file(root:File,path:String):File {
        require(!path.startsWith('/') && !path.contains('\\'))
        return File(root,path).canonicalFile.also{require(it.toPath().startsWith(root.canonicalFile.toPath()) && it.isFile)}
    }
    private val safe=Safelist.none().addTags("reader-source","reader-html","reader-body","p","div","section","h1","h2","h3","h4","h5","h6","li","pre","blockquote","table","figure","figcaption","ul","ol","tr","td","th","hr","img","br","a","span","b","i","em","strong","u","s","sub","sup","code","ruby","rt","rp","dl","dt","dd","small","caption","colgroup","col","tfoot","thead","tbody","q","del","ins")
        .addAttributes(":all","id","class","data-publisher-style","lang","dir","title")
        .addAttributes("reader-source","data-seg","data-start")
        .addAttributes("a","href").addProtocols("a","href","https")
        .addAttributes("img","src","alt","width","height").addProtocols("img","src","https")
        .addAttributes("ol","start","type","reversed").addAttributes("li","value")
        .addAttributes("td","colspan","rowspan").addAttributes("th","colspan","rowspan","scope")

    fun render(book:JSONObject,root:File):String = buildString {
        val segments=book.getJSONArray("segments").objects()
        var start=0;var number=0
        while(start<segments.size){
            val path=segments[start].optString("path")
            var end=start+1
            while(end<segments.size && segments[end].optString("path")==path)end++
            val group=segments.subList(start,end)
            val scope="epub-doc-${number++}"
            val restored=runCatching{document(root,path,group,scope)}.getOrNull()
            append(restored?:fallback(group))
            start=end
        }
    }

    private fun fallback(segments:List<JSONObject>)=buildString {
        segments.forEach{s->
            val doc=Jsoup.parse(s.optString("html"))
            val tag=doc.body().children().firstOrNull()?.tagName()?.takeIf{it.matches(Regex("h[1-6]"))}?:"p"
            append("<section><$tag><reader-source class=\"source\" data-seg=\"").append(escape(s.getString("id")))
                .append("\" data-start=\"0\">").append(escape(s.getString("text"))).append("</reader-source></$tag>")
            doc.select("img").filter{it.attr("src").startsWith("https://epub.local/")}.forEach{img->
                append("<img src=\"").append(escape(img.attr("src"))).append("\" alt=\"").append(escape(img.attr("alt"))).append("\">")
            }
            append("</section>")
        }
    }

    private fun document(root:File,path:String,segments:List<JSONObject>,scope:String):String {
        val doc=Jsoup.parse(file(root,path).readText())
        doc.outputSettings().prettyPrint(false)
        val css=buildString {
            doc.select("style,link[rel=stylesheet]").forEach{el->
                if(el.tagName()=="style")append(el.data()) else {
                    val href=runCatching{Epub.resolve(path,el.attr("href")).substringBefore('#')}.getOrNull()
                    if(href!=null)append(runCatching{stylesheet(root,href,mutableSetOf())}.getOrDefault(""))
                }
                append('\n')
            }
        }
        // Match the importer's traversal exactly before mapping its existing text runs.
        doc.select("script,style,iframe,object,embed,form,noscript,link,meta,audio,video").remove()
        doc.getAllElements().forEach{el->
            el.attributes().asList().filter{it.key.startsWith("on",true)||it.key.startsWith("data-",true)||it.key=="srcset"}.forEach{el.removeAttr(it.key)}
            if(el.hasAttr("style")){el.attr("data-publisher-style",el.attr("style"));el.removeAttr("style")}
            el.removeClass("source");el.removeClass("highlight")
        }
        doc.select("img,a[href]").forEach{el->
            val attr=if(el.tagName()=="img")"src" else "href"
            val resolved=runCatching{Epub.resolve(path,el.attr(attr))}.getOrNull()
            if(resolved==null){if(attr=="src")el.remove() else el.removeAttr(attr)} else el.attr(attr,"https://epub.local/$resolved")
        }
        data class Part(val node:Node,val text:String)
        val run=mutableListOf<Part>();var index=0
        fun next(text:String):JSONObject {
            val segment=segments.getOrNull(index++)?:error("Source has extra text")
            require(segment.getString("text")==text){"Source differs from stored index"}
            return segment
        }
        fun source(id:String,start:Int,text:String)=Element("reader-source").addClass("source").attr("data-seg",id).attr("data-start",start.toString()).text(text)
        fun flush(){
            if(run.isEmpty())return
            val raw=run.joinToString(""){it.text}
            val plain=raw.replace(whitespace," ").trim()
            if(plain.isNotEmpty()){
                val s=next(plain)
                // Each normalized character belongs to its original inline node. A collapsed
                // whitespace run belongs to its first node, including a br's virtual space.
                val normalized=StringBuilder();val owners=mutableListOf<Int>();var space=false
                run.forEachIndexed{part,p->p.text.forEach{ch->
                    val isSpace=ch in " \t\n\r\u000b\u000c\u00a0"
                    if(!isSpace || !space){normalized.append(if(isSpace)' ' else ch);owners.add(part)}
                    space=isSpace
                }}
                val first=normalized.indexOfFirst{!it.isWhitespace()}
                val last=normalized.indexOfLast{!it.isWhitespace()}
                val values=List(run.size){StringBuilder()}
                for(i in first..last)values[owners[i]].append(normalized[i])
                var at=0
                run.forEachIndexed{i,p->
                    val text=values[i].toString()
                    if(p.node is TextNode){
                        if(text.isEmpty())p.node.text("") else p.node.replaceWith(source(s.getString("id"),at,text))
                    } else if(text.isNotEmpty())p.node.before(source(s.getString("id"),at,text))
                    at+=text.length
                }
                require(at==plain.length)
            } else run.forEach{if(it.node is TextNode)it.node.text("")}
            run.clear()
        }
        fun visit(node:Node){
            if(node is TextNode){run.add(Part(node,node.wholeText));return}
            if(node !is Element)return
            val tag=node.tagName();val block=tag in blocks
            if(block || node.id().isNotBlank())flush()
            if(tag=="img"){
                flush();val s=next("")
                node.before(source(s.getString("id"),0,""));return
            }
            if(tag=="br"){run.add(Part(node," "));return}
            node.childNodes().toList().forEach(::visit)
            if(block)flush()
        }
        visit(doc.body());flush();require(index==segments.size){"Source is missing indexed text"}
        val body=doc.body()
        fun rootNode(original:Element,tag:String,klass:String)=Element(tag).also{node->
            node.attr("class",klass+" "+original.className())
            listOf("id","data-publisher-style","lang","dir").forEach{if(original.hasAttr(it))node.attr(it,original.attr(it))}
        }
        val htmlRoot=rootNode(doc.selectFirst("html")!!,"reader-html","epub-html")
        val bodyRoot=rootNode(body,"reader-body","epub-body")
        val wrapper=Element("div").attr("id",scope).attr("class","epub-document")
        body.childNodes().toList().forEach{bodyRoot.appendChild(it)}
        htmlRoot.appendChild(bodyRoot);wrapper.appendChild(htmlRoot)
        body.appendChild(wrapper)
        val clean=Cleaner(safe).clean(doc).also{it.outputSettings().prettyPrint(false)}
        // Inert styles are parsed by WebView's CSS parser, then scoped and filtered before use.
        return "<style media=\"not all\" data-publisher=\"$scope\">${css.replace("<","\\3c ")}</style>"+clean.body().html()
    }

    private fun stylesheet(root:File,path:String,seen:MutableSet<String>):String {
        if(seen.size>=16 || !seen.add(path))return ""
        val resource=file(root,path);require(resource.length()<=1024*1024)
        val css=resource.readText()
        val imports=Regex("""@import\s+(?:url\(\s*)?["']([^"']+)["']\s*\)?\s*;""",RegexOption.IGNORE_CASE)
        return imports.replace(css){m->runCatching{stylesheet(root,Epub.resolve(path,m.groupValues[1]).substringBefore('#'),seen)}.getOrDefault("")}
    }
}
