package cn.aibandu.reader

import android.os.SystemClock
import android.test.ActivityInstrumentationTestCase2
import android.view.View
import android.view.ViewGroup
import cn.aibandu.MainActivity
import cn.aibandu.ai.Rules
import cn.aibandu.content.Epub
import cn.aibandu.data.Store
import cn.aibandu.data.obj
import cn.aibandu.data.objects
import org.json.JSONObject
import org.json.JSONTokener
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@Suppress("DEPRECATION")
class EpubTypographyTest: ActivityInstrumentationTestCase2<MainActivity>(MainActivity::class.java) {
    private fun find(v:View):ReaderView? {
        if(v is ReaderView)return v
        if(v is ViewGroup)for(i in 0 until v.childCount)find(v.getChildAt(i))?.let{return it}
        return null
    }
    private fun js(r:ReaderView,code:String):String {
        val latch=CountDownLatch(1);var value=""
        activity.runOnUiThread{r.evaluateJavascript(code){value=it;latch.countDown()}}
        assertTrue(latch.await(10,TimeUnit.SECONDS));return value
    }
    private fun waitReady(r:ReaderView) {
        for(i in 0..300){if(r.ready)return;SystemClock.sleep(100)}
        fail("Publisher typography did not finish layout")
    }
    private fun withBook(action:(ReaderView,JSONObject)->Unit) {
        val store=Store.get(instrumentation.targetContext);val id="book:epub-typography";val old=store.config()
        store.delete(id);val dir=store.folder(id);dir.mkdirs()
        val real=(instrumentation as android.test.InstrumentationTestRunner).arguments.getString("typographyBookPath")
        val source=if(real!=null)File(real) else File(dir,"test.epub").also{file->
            val entries=mapOf(
                "META-INF/container.xml" to "<container><rootfiles><rootfile full-path='b.opf'/></rootfiles></container>",
                "b.opf" to "<package><metadata><title>Typography</title></metadata><manifest><item id='c' href='c.xhtml'/></manifest><spine><itemref idref='c'/></spine></package>",
                "style.css" to ".large{font-size:1.83333em}.bold{font-weight:bold}.center{text-align:center}.body{text-indent:2em} p{color:red;background:white} #book{height:1px} .bad{display:none;position:fixed}",
                "c.xhtml" to "<html id='publication' class='rooted'><head><link rel='stylesheet' href='style.css'/></head><body id='chapter'><p class='center'><span class='large'><span class='bold'>Chapter title</span></span></p><p class='body'>Alpha <strong>bold</strong> <em>italic</em> end<br/>second</p>"+(0..60).joinToString(""){"<p class='body'>第${it}段："+"中文阅读 <strong>粗体</strong>与 <em>English</em> 定位。".repeat(12)+"</p>"}+"<ol><li>One</li><li>Two</li></ol><table><tr><td>A</td><td>B</td></tr></table></body></html>")
            ZipOutputStream(file.outputStream()).use{z->entries.forEach{(name,value)->z.putNextEntry(ZipEntry(name));z.write(value.toByteArray());z.closeEntry()}}
        }
        val b=Epub.parse(source,File(dir,"content")).put("id",id).put("analysisPaused",true)
        // Simulate an already imported book: keep only its existing plain-text segment HTML.
        store.update(id){o->b.keys().forEach{o.put(it,b.get(it))}}
        store.update("config"){ReadingPreferences().writeTo(it)}
        val a=activity
        try {
            a.runOnUiThread{a.read(id)};instrumentation.waitForIdleSync()
            val r=find(a.window.decorView)!!;waitReady(r)
            action(r,b)
        } finally {
            a.runOnUiThread{a.shelf()};instrumentation.waitForIdleSync();store.delete(id)
            store.update("config"){o->o.keys().asSequence().toList().forEach{o.remove(it)};old.keys().forEach{o.put(it,old.get(it))}}
        }
    }
    fun testPublisherTitlesKeepSizeWeightAndBodyIndentWithCurrentTheme() = withBook{r,b->
        val real=b.getString("title")=="为何家会伤人"
        if(real){
            val heading=b.getJSONArray("segments").objects().first{it.optString("path").endsWith("index_split_001.html") && it.getString("text").startsWith("升级版序：")}
            activity.runOnUiThread{r.jump(heading.getString("id"),0)};instrumentation.waitForIdleSync()
            js(r,"document.querySelectorAll('.highlight').forEach(el=>el.classList.remove('highlight'))")
        }
        val titleSelector=if(real)".calibre1 .bold" else ".large .bold"
        val styles=JSONObject(JSONTokener(js(r,"JSON.stringify((()=>{const h=document.querySelector('$titleSelector'),p=document.querySelector('${if(real)"p.calibre_4" else "p.body"}');return {heading:h?parseFloat(getComputedStyle(h).fontSize):0,weight:h?getComputedStyle(h).fontWeight:'0',body:p?parseFloat(getComputedStyle(p).fontSize):0,indent:p?parseFloat(getComputedStyle(p).textIndent):0,color:p?getComputedStyle(p).color:'',height:book.clientHeight}})())")).nextValue().toString())
        assertTrue("Calibre's class-styled heading must be larger than body text: $styles",styles.getDouble("heading")>styles.getDouble("body")*1.5)
        assertTrue("Publisher bold must survive",styles.getString("weight").toInt()>=600)
        assertEquals(40.0,styles.getDouble("indent"),0.6)
        assertEquals("rgb(8, 8, 8)",styles.getString("color"))
        assertTrue(styles.getInt("height")>100)
        val image=instrumentation.uiAutomation.takeScreenshot()
        File(instrumentation.targetContext.filesDir,if(real)"epub-real-typography.png" else "epub-typography.png").outputStream().use{image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};image.recycle()
    }
    fun testNestedInlineTextStillMatchesOriginalOffsetsAfterJumpAndReflow() = withBook{r,b->
        val segments=b.getJSONArray("segments").objects();val index=segments.indexOfFirst{it.getString("text").length>150}.coerceAtLeast(0)
        val s=segments[index];val at=minOf(45,s.getString("text").length-1).coerceAtLeast(0)
        activity.runOnUiThread{r.jump(s.getString("id"),at)};instrumentation.waitForIdleSync()
        fun page()=JSONObject(JSONTokener(js(r,"JSON.stringify(capture())")).nextValue().toString())
        fun check(p:JSONObject){
            assertTrue(Rules.pageContains(obj("from" to p.getJSONObject("from"),"to" to p.getJSONObject("to")),obj("segment" to s.getString("id"),"offset" to at)))
            assertTrue(p.getJSONArray("current").length()>0)
            p.getJSONArray("window").objects().flatMap{it.getJSONArray("pieces").objects()}.forEach{piece->
                val text=segments.first{it.getString("id")==piece.getString("id")}.getString("text")
                assertEquals(text.substring(piece.getInt("start"),piece.getInt("end")),piece.getString("text"))
            }
        }
        val before=page();check(before);val anchor=before.getJSONObject("from")
        activity.runOnUiThread{r.applyPreferences(ReadingPreferences(fontSize=28,fontFamily="sans",theme="night"))};instrumentation.waitForIdleSync();waitReady(r)
        val changed=page()
        assertTrue("Reflow must preserve the first visible original text",Rules.pageContains(obj("from" to changed.getJSONObject("from"),"to" to changed.getJSONObject("to")),anchor))
        activity.runOnUiThread{r.jump(s.getString("id"),at)};instrumentation.waitForIdleSync()
        check(page())
        assertEquals("rgb(34, 40, 49)",JSONTokener(js(r,"getComputedStyle(document.body).backgroundColor")).nextValue())
        assertEquals("28px",JSONTokener(js(r,"getComputedStyle(book).fontSize")).nextValue())
    }

    fun testPublisherSpanRulesDoNotRestyleGeneratedLocatorSpans() = withBook{r,_->
        js(r,"const sheet=document.createElement('style');sheet.media='not all';sheet.dataset.publisher='epub-doc-0';sheet.textContent='span {font-size:1.25em}';document.head.appendChild(sheet);applyPublisherStyles();")
        val result=JSONObject(JSONTokener(js(r,"JSON.stringify({body:parseFloat(getComputedStyle(document.querySelector('p.body')).fontSize),text:parseFloat(getComputedStyle(document.querySelector('p.body .source')).fontSize)})")).nextValue().toString())
        assertEquals("A locator must not become an extra publisher span",result.getDouble("body"),result.getDouble("text"),0.1)
        js(r,"const sizes=document.createElement('style');sizes.media='not all';sizes.dataset.publisher='epub-doc-0';sizes.textContent='p.body {font-size:2em} p.body strong {font-size:16px}';document.head.appendChild(sizes);applyPublisherStyles();")
        assertEquals("Absolute publisher sizes scale from the reader base, not the parent",20.0,js(r,"parseFloat(getComputedStyle(document.querySelector('p.body strong')).fontSize)").toDouble(),0.1)
    }

    fun testReaderLineHeightAndParagraphSpacingOverridePublisherBodyStyles() = withBook{r,_->
        js(r,"const sheet=document.createElement('style');sheet.media='not all';sheet.dataset.publisher='epub-doc-0';sheet.textContent='p {line-height:1.1;margin-bottom:4em}';document.head.appendChild(sheet);applyPublisherStyles();")
        fun metrics()=JSONObject(JSONTokener(js(r,"JSON.stringify((()=>{const p=document.querySelector('p.body'),s=getComputedStyle(p);return {line:parseFloat(s.lineHeight),gap:parseFloat(s.marginBottom)}})())")).nextValue().toString())
        val before=metrics();assertEquals(36.0,before.getDouble("line"),0.2);assertEquals(5.0,before.getDouble("gap"),0.2)
        activity.runOnUiThread{r.applyPreferences(ReadingPreferences(fontSize=24,lineHeight=2.1,paragraphSpacing=1.0))};instrumentation.waitForIdleSync();waitReady(r)
        val after=metrics();assertEquals(50.4,after.getDouble("line"),0.2);assertEquals(24.0,after.getDouble("gap"),0.2)
    }

    fun testPublisherRootSelectorsAndInlineLineHeightRespectReaderOverrides() = withBook{r,_->
        js(r,"const sheet=document.createElement('style');sheet.media='not all';sheet.dataset.publisher='epub-doc-0';sheet.textContent='html#publication.rooted body#chapter p.body {font-style:italic}';document.head.appendChild(sheet);const span=document.querySelector('p.body strong');span.setAttribute('data-publisher-style','line-height:10px');applyPublisherStyles();")
        assertEquals("italic",JSONTokener(js(r,"getComputedStyle(document.querySelector('p.body')).fontStyle")).nextValue())
        assertEquals("36px",JSONTokener(js(r,"getComputedStyle(document.querySelector('p.body strong')).lineHeight")).nextValue())
    }
}
