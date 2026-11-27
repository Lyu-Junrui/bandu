package cn.aibandu
import android.test.ActivityInstrumentationTestCase2
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import android.os.SystemClock
import java.io.File

/**
 * Verifies the answer keeps its inline source links and no longer carries a separate list of quotes below it.
 */
@Suppress("DEPRECATION")
class CitationInlineTest: ActivityInstrumentationTestCase2<MainActivity>(MainActivity::class.java) {
    fun testCitationGesturesOnlyOpenOnShortTap() {
        val a = activity
        a.runOnUiThread {
            var clicks = 0
            val text = android.text.SpannableString("正文引用原文继续阅读")
            text.setSpan(object : android.text.style.ClickableSpan() {
                override fun onClick(widget: View) { clicks++ }
            }, 2, 6, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            val body = TextView(a).apply {
                layoutParams = ViewGroup.LayoutParams(900, 300)
                textSize = 19f
                setTextIsSelectable(true)
                setText(text, TextView.BufferType.SPANNABLE)
                movementMethod = CitationMovementMethod()
            }
            body.measure(View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.AT_MOST))
            body.layout(0, 0, body.measuredWidth, body.measuredHeight)
            val buffer = body.text as android.text.Spannable
            val x = body.layout.getPrimaryHorizontal(3)
            val y = body.totalPaddingTop + body.layout.getLineBaseline(0) / 2f
            val now = SystemClock.uptimeMillis()
            fun touch(action: Int, elapsed: Long, atX: Float = x) {
                val event = android.view.MotionEvent.obtain(now, now + elapsed, action, atX, y, 0)
                body.dispatchTouchEvent(event)
                event.recycle()
            }
            touch(android.view.MotionEvent.ACTION_DOWN, 0)
            assertEquals("Pressing a citation must not select the source span", android.text.Selection.getSelectionStart(buffer), android.text.Selection.getSelectionEnd(buffer))
            touch(android.view.MotionEvent.ACTION_UP, 50)
            assertEquals("A short tap opens the source", 1, clicks)
            touch(android.view.MotionEvent.ACTION_DOWN, 0)
            touch(android.view.MotionEvent.ACTION_UP, android.view.ViewConfiguration.getLongPressTimeout().toLong() + 50)
            assertEquals("A long press must not open the source", 1, clicks)
            touch(android.view.MotionEvent.ACTION_DOWN, 0)
            touch(android.view.MotionEvent.ACTION_MOVE, 30, x + 100)
            touch(android.view.MotionEvent.ACTION_UP, 60)
            assertEquals("Dragging away and back must not open the source", 1, clicks)
            touch(android.view.MotionEvent.ACTION_DOWN, 0)
            touch(android.view.MotionEvent.ACTION_CANCEL, 30)
            touch(android.view.MotionEvent.ACTION_UP, 60)
            assertEquals("A cancelled gesture must not open the source", 1, clicks)
        }
        instrumentation.waitForIdleSync()
    }

    private fun textViews(view: View): List<TextView> = if(view is TextView)listOf(view) else if(view is ViewGroup)(0 until view.childCount).flatMap{textViews(view.getChildAt(it))} else emptyList()
    private fun buttons(view: View): List<android.widget.Button> = if(view is android.widget.Button)listOf(view) else if(view is ViewGroup)(0 until view.childCount).flatMap{buttons(view.getChildAt(it))} else emptyList()

    fun testAnswerKeepsInlineSourceLinkAndDropsTheQuoteList() {
        val a=activity;val store=Store.get(instrumentation.targetContext);val id="book:inline-citation-test";store.delete(id)
        val original=store.config().toString()
        if(Provider.configured(store.config()))store.update("config"){it.remove("encryptedKey")}
        val quote="这一句会作为原文被引用"
        val text="开头一句原话。$quote，后面继续说明这段的意思。"+"正文补足长度用于检查回答排版。".repeat(12)
        val quoteAt=text.indexOf(quote)
        val now=System.currentTimeMillis()
        val scope=JSONObject().put("id","book").put("type","book").put("title","全书 · 内联引用验证").put("start",0).put("end",1).put("revisions",JSONArray())
        val conv=JSONObject().put("id","c1").put("scope","book").put("created",now).put("draft","")
            .put("messages",JSONArray()
                .put(JSONObject().put("id","u1").put("role","user").put("text","这段话在讲什么？").put("complete",true))
                .put(JSONObject().put("id","a1").put("role","assistant").put("text","作者在这段里写道「$quote」，并进一步展开自己的看法。").put("complete",true).put("state","complete")
                    .put("citations",JSONArray().put(JSONObject().put("id","s0").put("quote",quote).put("offset",quoteAt)))))
        val b=JSONObject()
            .put("id",id).put("title","内联引用验证").put("author","测试作者").put("cover","").put("memory","").put("memoryVersion",0)
            .put("status","全书理解完成").put("analysisComplete",true).put("analysisPaused",true)
            .put("lectureDoc","讲解底稿").put("lectureDocVersion",1).put("lectureDocUpdated",now)
            .put("segments",JSONArray().put(JSONObject().put("id","s0").put("text",text).put("html","<p>$text</p>")))
            .put("chapters",JSONArray().put(JSONObject().put("id","c0").put("title","第一章").put("start",0).put("end",1)))
            .put("locations",JSONObject())
            .put("scopes",JSONObject().put("book",scope)).put("conversations",JSONArray().put(conv))
            .put("notes",JSONArray()).put("proposals",JSONArray()).put("chunkResults",JSONArray())
            .put("position",JSONObject().put("segment","s0").put("offset",0))
        store.update(id){o->b.keys().asSequence().toList().forEach{k->o.put(k,b.get(k))}}
        try {
            val chatMethod=MainActivity::class.java.getDeclaredMethod("chat",String::class.java,String::class.java,String::class.java,Boolean::class.javaPrimitiveType).apply {isAccessible=true}
            a.runOnUiThread{chatMethod.invoke(a,id,"book","c1",false)};instrumentation.waitForIdleSync()
            SystemClock.sleep(300)
            val all=buttons(a.window.decorView).map{it.text.toString()}
            assertTrue("The separate quote list must be gone",all.none{it.startsWith("原文 ·")})
            assertTrue("No quote strip may sit under the answer",textViews(a.window.decorView).none{it.text.toString().startsWith("原文 ·")})
            val body=textViews(a.window.decorView).first{it.text.toString().contains("作者在这段里写道")}
            val spanned=body.text as android.text.Spanned
            val links=spanned.getSpans(0,spanned.length,android.text.style.ClickableSpan::class.java)
            assertTrue("The quoted source must stay an inline link",links.isNotEmpty())
            assertEquals("The whole quote is the link target",quote,body.text.toString().substring(spanned.getSpanStart(links[0]),spanned.getSpanEnd(links[0])))
            val linkPaint=android.text.TextPaint().apply{color=UiKit.INK}
            links[0].updateDrawState(linkPaint)
            assertFalse("Source links use the custom dashed underline",linkPaint.isUnderlineText)
            assertEquals("Source links use the surrounding text color",UiKit.INK,linkPaint.color)
            a.runOnUiThread{val bitmap=android.graphics.Bitmap.createBitmap(body.width,body.height,android.graphics.Bitmap.Config.ARGB_8888);body.draw(android.graphics.Canvas(bitmap));File(a.filesDir,"dashed-citation.png").outputStream().use{bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()};instrumentation.waitForIdleSync()
            // The inline link still opens the original paragraph in place.
            a.runOnUiThread {
                val offset = spanned.getSpanStart(links[0]) + 1
                val line = body.layout.getLineForOffset(offset)
                val x = body.totalPaddingLeft + body.layout.getPrimaryHorizontal(offset) - body.scrollX
                val y = body.totalPaddingTop + (body.layout.getLineTop(line) + body.layout.getLineBottom(line)) / 2f - body.scrollY
                val now = SystemClock.uptimeMillis()
                listOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP).forEachIndexed { i, action ->
                    val event = android.view.MotionEvent.obtain(now, now + i * 50L, action, x, y, 0)
                    body.dispatchTouchEvent(event)
                    event.recycle()
                }
            }
            var root:android.view.accessibility.AccessibilityNodeInfo?=null
            for(i in 0..50){root=instrumentation.uiAutomation.rootInActiveWindow;if(root?.findAccessibilityNodeInfosByText(quote)?.any{it.text?.toString()==text}==true)break;SystemClock.sleep(100)}
            assertNotNull("The quote popup must open",root)
            assertTrue("The popup shows the cited paragraph",root!!.findAccessibilityNodeInfosByText(quote).any{it.text?.toString()==text})
            assertNotNull("The popup offers a way into the book",root.findAccessibilityNodeInfosByText("去原文阅读").firstOrNull())
        } finally {a.runOnUiThread{a.shelf()};store.delete(id);store.update("config"){cfg->cfg.keys().asSequence().toList().forEach{cfg.remove(it)};JSONObject(original).keys().forEach{cfg.put(it,JSONObject(original).get(it))}}}
    }
}
