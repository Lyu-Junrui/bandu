package cn.aibandu

import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import org.jsoup.safety.Safelist
import java.io.File
import java.net.URI
import java.util.zip.ZipFile

fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }
fun Iterable<JSONObject>.json(): JSONArray = JSONArray().also { a -> forEach { a.put(it) } }
fun obj(vararg fields: Pair<String, Any?>): JSONObject = JSONObject().also { o -> fields.forEach { (k,v) -> o.put(k,v) } }

object Epub {
    private const val LIMIT = 160L * 1024 * 1024
    fun resolve(base: String, ref: String): String {
        val uri = URI("https://epub.local/" + base).resolve(ref)
        require(uri.host == "epub.local" && uri.scheme == "https") { "不支持外部 EPUB 资源" }
        require(uri.userInfo == null && uri.query == null && uri.path != null && !uri.path.contains('\\') && !uri.path.contains('\u0000') && uri.path.split('/').none { it == ".." }) { "EPUB 资源路径越界" }
        return uri.path.removePrefix("/") + (uri.fragment?.let { "#$it" } ?: "")
    }
    fun parse(file: File, target: File): JSONObject {
        target.mkdirs()
        ZipFile(file).use { zip ->
            require(zip.getEntry("META-INF/container.xml") != null) { "不是有效 EPUB：缺少 container.xml" }
            require(zip.getEntry("META-INF/encryption.xml") == null && zip.getEntry("META-INF/rights.xml") == null) { "第一版不支持加密或 DRM EPUB" }
            var total = 0L
            var count = 0
            zip.entries().asSequence().forEach { entry ->
                require(++count <= 12000) { "EPUB 文件条目过多" }
                require(!entry.name.contains('\\') && !entry.name.contains('\u0000')) { "EPUB 路径非法" }
                val out = File(target, entry.name).canonicalFile
                require(out.toPath().startsWith(target.canonicalFile.toPath()) && out != target.canonicalFile) { "EPUB 路径越界" }
                if (!entry.isDirectory) {
                    out.parentFile?.mkdirs()
                    zip.getInputStream(entry).use { input -> out.outputStream().use { output ->
                        val buf = ByteArray(8192)
                        while (true) { val n = input.read(buf); if (n < 0) break; total += n; require(total <= LIMIT) { "EPUB 解压超过 160MB" }; output.write(buf,0,n) }
                    } }
                }
            }
        }
        fun resource(path: String): File = File(target,path).canonicalFile.also {
            require(it.toPath().startsWith(target.canonicalFile.toPath()) && it != target.canonicalFile) { "EPUB 资源路径越界" }
        }
        fun xml(path: String) = Jsoup.parse(resource(path).readText(), "", Parser.xmlParser())
        val opfPath = xml("META-INF/container.xml").selectFirst("rootfile")?.attr("full-path") ?: error("缺少 OPF")
        require(!opfPath.startsWith('/') && !opfPath.contains("..")) { "OPF 路径非法" }
        val opf = xml(opfPath)
        fun value(tag: String) = opf.getAllElements().firstOrNull { it.tagName().substringAfter(':') == tag }?.text().orEmpty()
        val manifest = opf.select("manifest > item").associateBy { it.id() }
        val segments = JSONArray()
        val spine = JSONArray()
        val locs = mutableMapOf<String,Int>()
        val safe = Safelist.basicWithImages().addTags("h1","h2","h3","h4","h5","h6","figure","figcaption","table","thead","tbody","tr","td","th","hr").addAttributes("img","src","alt","width","height").addProtocols("img","src","https")
        opf.select("spine > itemref").forEach { ref ->
            val item = manifest[ref.attr("idref")] ?: return@forEach
            val path = resolve(opfPath,item.attr("href")).substringBefore('#')
            val doc = Jsoup.parse(resource(path).readText())
            doc.select("script,style,iframe,object,embed,form,noscript,link,meta,audio,video").remove()
            doc.getAllElements().forEach { el ->
                el.attributes().asList().filter { it.key.startsWith("on",true) || it.key in listOf("style","srcset") }.forEach { el.removeAttr(it.key) }
            }
            doc.select("img").forEach { img ->
                val src = runCatching { resolve(path,img.attr("src")) }.getOrNull()
                if (src == null) img.remove() else img.attr("src", "https://epub.local/$src")
            }
            doc.select("a[href]").forEach { a ->
                val href = runCatching { resolve(path,a.attr("href")) }.getOrNull()
                if (href == null) a.removeAttr("href") else a.attr("href","https://epub.local/$href")
            }
            val tags = setOf("p","div","section","h1","h2","h3","h4","h5","h6","li","pre","blockquote","table","figure")
            val start = segments.length()
            var runTag="p"
            val run=StringBuilder()
            fun emit(text: String, html: String) {
                segments.put(obj("id" to "s${segments.length()}","text" to text,"html" to html,"path" to path))
            }
            fun flush() {
                val plain=run.toString().replace(Regex("[\\s\\u00a0]+")," ").trim();run.setLength(0)
                if(plain.isNotEmpty())emit(plain,"<$runTag>${org.jsoup.nodes.TextNode(plain).outerHtml()}</$runTag>")
            }
            fun visit(node: org.jsoup.nodes.Node) {
                if(node is org.jsoup.nodes.TextNode){run.append(node.wholeText);return}
                if(node !is org.jsoup.nodes.Element)return
                val tag=node.tagName();val block=tag in tags || tag in setOf("ul","ol","tr","td","th","hr")
                if(block || node.id().isNotBlank())flush()
                if(node.id().isNotBlank())locs["$path#${node.id()}"]=segments.length()
                if(tag=="img") {flush();emit("",Jsoup.clean(node.outerHtml(),"https://epub.local/$path",safe));return}
                if(tag=="br"){run.append(' ');return}
                val previousTag=runTag
                if(tag.matches(Regex("h[1-6]")))runTag=tag
                node.childNodes().forEach(::visit)
                if(block)flush()
                runTag=previousTag
            }
            locs[path] = start
            visit(doc.body());flush()
            if (segments.length() > start) spine.put(obj("title" to (doc.title().ifBlank { "第 ${spine.length()+1} 节" }),"start" to start,"end" to segments.length(),"path" to path))
        }
        require(segments.length() > 0) { "EPUB 没有可解析的正文" }
        val toc = JSONArray()
        val nav = manifest.values.firstOrNull { "nav" in it.attr("properties").split(' ') }
        if (nav != null) {
            val path = resolve(opfPath,nav.attr("href"))
            val d = Jsoup.parse(resource(path).readText())
            val node = d.select("nav").firstOrNull { it.attr("epub:type").contains("toc") || it.attr("role") == "doc-toc" } ?: d.selectFirst("nav")
            node?.select("a[href]")?.forEach { a ->
                val href = runCatching { resolve(path,a.attr("href")) }.getOrNull()
                val pos = locs[href]
                if (pos != null) toc.put(obj("title" to a.text(),"start" to pos,"depth" to (a.parents().count { it.tagName() == "ol" }-1).coerceAtLeast(0)))
            }
        } else {
            val ncx = manifest.values.firstOrNull { it.attr("media-type") == "application/x-dtbncx+xml" }
            if (ncx != null) {
                val path = resolve(opfPath,ncx.attr("href"))
                xml(path).select("navPoint").forEach { n ->
                    val href = n.selectFirst("content")?.attr("src")?.let { runCatching { resolve(path,it) }.getOrNull() }
                    locs[href]?.let { toc.put(obj("title" to n.selectFirst("navLabel")?.text(),"start" to it,"depth" to n.parents().count { p -> p.tagName() == "navPoint" })) }
                }
            }
        }
        if (toc.length() == 0) spine.objects().forEach { toc.put(it) }
        val chapters = toc.objects().mapIndexed { i,c ->
            val start = c.getInt("start")
            val end = toc.objects().drop(i+1).firstOrNull { it.getInt("start") > start && it.optInt("depth") <= c.optInt("depth") }?.getInt("start") ?: segments.length()
            c.put("id","c$i").put("end",end)
        }.json()
        val coverItem = manifest.values.firstOrNull { it.attr("properties").contains("cover-image") }
            ?: opf.selectFirst("meta[name=cover]")?.attr("content")?.let { manifest[it] }
        val cover = coverItem?.let { runCatching { resolve(opfPath,it.attr("href")) }.getOrNull() }.orEmpty()
        return obj("title" to value("title").ifBlank { file.nameWithoutExtension }, "author" to value("creator"),"segments" to segments,"chapters" to chapters,"locations" to JSONObject(locs),"cover" to cover,
            "memory" to "","memoryVersion" to 0,"status" to "等待接口配置","chunkResults" to JSONArray(),"conversations" to JSONArray(),"scopes" to JSONObject(),"notes" to JSONArray(),"proposals" to JSONArray(),"position" to obj("segment" to "s0","offset" to 0))
    }
}

