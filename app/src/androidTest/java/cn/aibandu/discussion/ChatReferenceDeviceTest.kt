package cn.aibandu.discussion

import android.graphics.Bitmap
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.InsetDrawable
import android.os.SystemClock
import android.test.ActivityInstrumentationTestCase2
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.ScrollView
import android.widget.TextView
import cn.aibandu.MainActivity
import cn.aibandu.ai.AiEngine
import cn.aibandu.ai.AiTasks
import cn.aibandu.content.BookIndex
import cn.aibandu.data.Store
import cn.aibandu.data.obj
import cn.aibandu.text.AnswerText
import cn.aibandu.ui.UiKit
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

@Suppress("DEPRECATION")
class ChatReferenceDeviceTest : ActivityInstrumentationTestCase2<MainActivity>(MainActivity::class.java) {
    private val conversation = "reference-conversation"

    private fun views(view: View): List<View> = listOf(view) +
        if (view is ViewGroup) (0 until view.childCount).flatMap { views(view.getChildAt(it)) }
        else emptyList()

    private fun main(action: () -> Unit) {
        var failure: Throwable? = null
        instrumentation.runOnMainSync {
            try { action() } catch (error: Throwable) { failure = error }
        }
        instrumentation.waitForIdleSync()
        failure?.let { throw it }
    }

    private fun control(label: String) = views(activity.window.decorView).single { it.contentDescription == label }
    private fun chrome() = views(activity.window.decorView).filterIsInstance<DiscussionChrome>().single()
    private fun input() = views(chrome()).filterIsInstance<EditText>().single()

    private fun assertPersistentControlsShown() {
        listOf("本书讨论历史", "新开对话", "更多", "讨论选项", "语音输入", "发送").forEach {
            assertTrue("Chat control stays visible: $it", control(it).isShown)
        }
        assertTrue("Composer stays visible", input().isShown)
    }

    private fun moreAction(label: String) {
        main { control("更多").performClick() }
        for (attempt in 0..60) {
            val action = instrumentation.uiAutomation.rootInActiveWindow
                ?.findAccessibilityNodeInfosByText(label)?.firstOrNull {
                    it.isClickable && it.contentDescription?.toString() == label
                }
            if (action != null) {
                assertTrue(action.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK))
                instrumentation.waitForIdleSync()
                return
            }
            SystemClock.sleep(50)
        }
        fail("Missing discussion menu action: $label")
    }

    private fun contentGesture(x: Float, y: Float, deltaY: Float = 0f) {
        val start = SystemClock.uptimeMillis()
        fun event(action: Int, atY: Float) {
            main {
                val touch = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, x, atY, 0)
                chrome().dispatchTouchEvent(touch)
                touch.recycle()
            }
        }
        event(MotionEvent.ACTION_DOWN, y)
        SystemClock.sleep(40)
        if (deltaY != 0f) {
            event(MotionEvent.ACTION_MOVE, y + deltaY / 2)
            SystemClock.sleep(40)
            event(MotionEvent.ACTION_MOVE, y + deltaY)
            // Rest the finger before release so a residual fling cannot race the next assertion.
            SystemClock.sleep(250)
            event(MotionEvent.ACTION_MOVE, y + deltaY)
        }
        event(MotionEvent.ACTION_UP, y + deltaY)
    }

    private fun fixture(messages: JSONArray, action: (Store, String) -> Unit) {
        val current = activity
        val store = Store.get(current)
        val id = "book:chat-reference-${System.currentTimeMillis()}"
        val original = store.config().toString()
        val source = "阅读让我们停下来，认真理解自己的经验。".repeat(30)
        val scope = obj("id" to "book", "type" to "book", "title" to "全书", "start" to 0, "end" to 1)
        val book = obj("id" to id, "title" to "聊天样式验证", "author" to "测试", "cover" to "",
            "analysisPaused" to true, "analysisComplete" to true, "status" to "全书理解完成",
            "bookOverview" to obj("text" to "阅读与日常经验。", "at" to 1),
            "segments" to JSONArray().put(obj("id" to "s0", "text" to source, "html" to "<p>$source</p>")),
            "chapters" to JSONArray().put(obj("id" to "c0", "title" to "第一章", "start" to 0, "end" to 1)),
            "position" to obj("segment" to "s0", "offset" to 0), "locations" to JSONObject(),
            "scopes" to JSONObject().put("book", scope), "notes" to JSONArray(),
            "conversations" to JSONArray().put(obj("id" to conversation, "scope" to "book",
                "created" to System.currentTimeMillis(), "draft" to "", "messages" to messages)))
        store.update("config") { it.remove("encryptedKey") }
        store.update(id) { saved -> book.keys().forEach { saved.put(it, book.get(it)) } }
        val open = MainActivity::class.java.getDeclaredMethod("chat", String::class.java, String::class.java,
            String::class.java, Boolean::class.javaPrimitiveType).apply { isAccessible = true }
        try {
            main { open.invoke(current, id, "book", conversation, false) }
            action(store, id)
        } finally {
            main { current.shelf() }
            store.delete(id)
            store.update("config") { saved ->
                saved.keys().asSequence().toList().forEach { saved.remove(it) }
                val old = JSONObject(original)
                old.keys().forEach { saved.put(it, old.get(it)) }
            }
        }
    }

    private fun message(id: String, role: String, text: String) = obj("id" to id, "role" to role,
        "text" to text, "complete" to true, "state" to "complete", "citations" to JSONArray())

    private fun greetings() = JSONArray()
        .put(message("u1", "user", "你好"))
        .put(message("a1", "assistant", "你好呀！今天怎么样？想聊点什么？"))
        .put(message("u2", "user", "你好"))
        .put(message("a2", "assistant", "又见面啦。今天还没睡吗？想随便聊聊，还是有什么事情想和我探讨？"))

    private fun readingAnswer() = """
        ### 一、先读懂一段话

        读书时，可以先把注意力放在作者正在回答的问题上。一段文字里的例子、判断和解释，通常围绕着同一个问题展开。找到这个问题，就能理解不同句子为什么出现在这里。

        遇到熟悉的观点，也可以稍作停留。试着用自己的话复述一次，再回到原文，看看哪些条件被保留，哪些细节在复述时悄悄消失了。

        ### 二、留意观点之间的联系

        一本书的结构往往藏在段落之间。前一节提出的疑问，可能要到后一节才得到解释。把这些联系记下来，阅读的线索会逐渐清楚。

        比如，作者先写一个生活场景，随后提出概念，最后再用这个概念重新解释那个场景。再次读到开头时，我们就会发现同一件事有了更具体的含义。

        ### 三、让经验参与理解

        阅读会唤起自己的经验。某句话让人想起一次谈话，一段描写让人记起曾经走过的地方。可以先记录这种联想，再想一想它与原文在哪些地方相通。

        个人经验有具体的时间和处境。带着这些背景去对照作者的论述，有助于看清一个观点适用于怎样的情境，也有助于提出更细致的问题。

        ### 四、给暂时的疑问留个位置

        有些段落需要更多背景才能读懂。先记下疑问，继续读几页，后文可能会提供新的解释。回头再读时，可以把新的理解补在原来的记录旁边。

        笔记可以很短。一句自己的概括、一个页码，或者一个尚未想清楚的问题，都能成为下次继续阅读的起点。

        ### 五、在章节结束时回顾

        读完一章后，试着合上书，想想这一章从哪里开始，经过了哪些例子，最后走到了什么结论。这个过程能帮助我们看见内容的层次。

        如果某个环节想不起来，就带着这个具体的问题回到书中。重新阅读的范围会更明确，也更容易发现先前忽略的转折和限定条件。

        ### 六、把阅读带回日常

        一个观点进入日常生活，常常需要经过几次观察。可以在之后的谈话、工作或独处中留意它，看看它如何帮助自己描述眼前的事情。

        阅读留下的回声，也许是一种新的表达方式，也许是对他人处境多一点理解。保留这些具体的变化，书中的内容就会与自己的生活慢慢连接起来。

        ### 七、为下一次阅读留下线索

        最后，写下一句今天最想保留的话，再记一个希望继续追问的问题。下次翻开书时，可以从这里重新进入作者的思路。

        把理解整理成自己的语言，让每一次阅读都有可以继续的地方。
    """.trimIndent()

    private fun screenshot(name: String) {
        SystemClock.sleep(350)
        val image = instrumentation.uiAutomation.takeScreenshot()
        File(instrumentation.targetContext.filesDir, name).outputStream().use {
            image.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        image.recycle()
    }

    fun testStreamOnlyFollowsAtBottomAndJumpRestoresFollowing() =
        fixture(JSONArray().put(message("scroll-answer", "assistant", readingAnswer()))) { _, _ ->
            val scroll = views(chrome()).filterIsInstance<ScrollView>().single()
            val follow = MainActivity::class.java.getDeclaredMethod("followBottom").apply { isAccessible = true }
            val answer = views(scroll).filterIsInstance<TextView>().single { it.text.contains("先读懂一段话") }
            fun appendFrame() {
                main {
                    answer.append("\n" + "新增回答内容。".repeat(100))
                    follow.invoke(activity)
                }
                SystemClock.sleep(200)
                instrumentation.waitForIdleSync()
            }
            main { scroll.scrollTo(0, 200) }
            val position = scroll.scrollY
            appendFrame()
            main {
                assertEquals("Reading position stays fixed as answer grows", position, scroll.scrollY)
                assertTrue("Jump button appears above unread content", control("回到最下方").isShown)
            }
            screenshot("chat-jump-to-bottom.png")
            main { control("回到最下方").performClick() }
            appendFrame()
            main {
                assertFalse("Jump resumes following", scroll.canScrollVertically(1))
                assertFalse("Button hides at bottom", control("回到最下方").isShown)
                scroll.scrollTo(0, scroll.scrollY - UiKit(activity).dp(20))
            }
            val nearBottom = scroll.scrollY
            appendFrame()
            main { assertEquals("Even a short upward scroll stops following", nearBottom, scroll.scrollY) }
            main { scroll.scrollTo(0, scroll.getChildAt(0).bottom + scroll.paddingBottom) }
            appendFrame()
            main { assertFalse("Manually reaching bottom resumes following", scroll.canScrollVertically(1)) }
        }

    fun testReferenceToolbarAndGreetingBubbles() = fixture(greetings()) { _, _ ->
        assertFalse("Discussion starts with book and listen hidden", chrome().menuVisible)
        assertPersistentControlsShown()
        main {
            chrome().showControls(true)
            views(chrome()).filterIsInstance<ScrollView>().single().scrollTo(0, 0)
        }
        main {
            val ui = UiKit(activity)
            val metrics = activity.resources.displayMetrics
            val bodySize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 20f * ui.chatScale, metrics)
            val inputSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 18f * ui.chatScale, metrics)
            val expectedScale = (activity.resources.configuration.screenWidthDp / 421.333f).coerceAtMost(1f)
            assertEquals("Reference scale follows the viewport width", expectedScale, ui.chatScale, .001f)
            val history = control("本书讨论历史")
            val newChat = control("新开对话")
            val more = control("更多")
            val toolbar = history.parent as ViewGroup
            assertEquals("Top region follows the scaled controls", ui.chatToolbarHeight, toolbar.height)
            assertEquals("Conversation uses the reference paper surface", UiKit.CHAT_BACKGROUND,
                (chrome().background as ColorDrawable).color)
            listOf(history, newChat, more).forEach {
                assertTrue("Header controls are shown", it.isShown)
                assertEquals("Header touch target width", ui.chatControlSize, it.width)
                assertEquals("Header touch target height", ui.chatControlSize, it.height)
                assertTrue("Header touch targets keep 48dp", it.width >= ui.dp(48) && it.height >= ui.dp(48))
            }
            val capsule = newChat.parent as ViewGroup
            assertSame(capsule, more.parent)
            assertEquals("Right capsule contains the two reference controls", 2, capsule.childCount)
            assertTrue("New chat precedes more", newChat.left < more.left)
            assertTrue("History is left of the right capsule", history.right < capsule.left)
            val historyVisual = (history.background as InsetDrawable).drawable!!.bounds
            val capsuleVisual = (capsule.background as InsetDrawable).drawable!!.bounds
            assertEquals("History visual diameter follows the reference", ui.chatDp(52).toFloat(),
                historyVisual.width().toFloat(), 1f)
            assertEquals("History visual stays circular", historyVisual.width(), historyVisual.height())
            assertEquals("Capsule visual height follows the reference", ui.chatDp(52).toFloat(),
                capsuleVisual.height().toFloat(), 1f)
            assertEquals("Capsule visual width follows the two reference controls", (ui.chatDp(52) * 2).toFloat(),
                capsuleVisual.width().toFloat(), 2f)
            assertEquals("Visible history left inset follows reference", ui.chatDp(16), history.left + historyVisual.left)
            assertEquals("Visible capsule right inset follows reference", ui.chatDp(16),
                toolbar.width - capsule.left - capsuleVisual.right)
            val bubbles = views(chrome()).filter { it.tag == "chat-user-bubble" }
            assertEquals(2, bubbles.size)
            bubbles.forEach {
                val row = it.parent as ViewGroup
                assertEquals("User bubble is right aligned", row.width, it.right)
                assertTrue("User bubble keeps scaled reference height", it.height >= ui.chatDp(56) - 1)
                val text = views(it).filterIsInstance<TextView>().single { child -> child.tag == "chat-user-text" }
                assertEquals("Question text follows the reference scale", bodySize,
                    text.textSize, .1f)
            }
            val answers = views(chrome()).filter { it.tag == "chat-assistant-block" }
            assertEquals(2, answers.size)
            answers.forEach {
                assertNull("Assistant text has the page surface", it.background)
                assertFalse("Assistant text has no avatar", views(it).any { child -> child is ImageView })
                val text = views(it).filterIsInstance<TextView>().single { child -> child.isTextSelectable }
                assertEquals("Answer text follows the reference scale", bodySize,
                    text.textSize, .1f)
                val font=text.paint.fontMetricsInt
                val lineHeight=(text.textSize*UiKit.CHAT_LINE_HEIGHT).toInt()
                assertEquals("Answer keeps the reference line height", lineHeight.toFloat(),
                    font.descent-font.ascent+text.lineSpacingExtra,1f)
            }
            assertEquals("Input text follows the reference scale", inputSize, input().textSize, .1f)
            val composer = input().parent as View
            assertEquals("Empty composer follows the reference height", maxOf(ui.dp(48), ui.chatDp(56)).toFloat(),
                composer.height.toFloat(), 1f)
            val sendVisual = (control("发送").background as InsetDrawable).drawable!!.bounds
            assertEquals("Send visual diameter follows the reference", ui.chatDp(37).toFloat(), sendVisual.width().toFloat(), 1f)
            assertEquals("Send visual stays circular", sendVisual.width(), sendVisual.height())
            assertFalse("Scope row is absent from the conversation", views(chrome()).filterIsInstance<TextView>()
                .any { it.text.startsWith("正在聊：") })
            assertFalse("Opening the chat does not focus an answer action", views(chrome())
                .any { it.contentDescription == "复制" && it.isFocused })
        }
        screenshot("chat-reference-greetings.png")
    }

    fun testContentTapsOnlyToggleBookAndListenWithoutMovingThePage() {
        val answer = readingAnswer()
        fixture(JSONArray().put(message("persistent-answer", "assistant", answer))) { _, _ ->
            val scroll = views(chrome()).filterIsInstance<ScrollView>().single()
            main { scroll.scrollTo(0, 700) }
            assertEquals(700, scroll.scrollY)
            val originalPadding = scroll.paddingBottom
            val originalHeight = scroll.height
            val historyPosition = IntArray(2)
            val inputPosition = IntArray(2)
            main {
                control("本书讨论历史").getLocationOnScreen(historyPosition)
                input().getLocationOnScreen(inputPosition)
            }
            repeat(2) { tap ->
                contentGesture(chrome().width / 2f, chrome().height / 2f)
                assertEquals("Only quick actions change visibility", tap == 0, chrome().menuVisible)
                assertEquals("Book follows quick action visibility", tap == 0, control("返回阅读").isShown)
                assertEquals("Listen follows quick action visibility", tap == 0, control("朗读回答").isShown)
                assertPersistentControlsShown()
                assertEquals("Tapping keeps the current reading position", 700, scroll.scrollY)
                assertEquals("Toggling quick actions keeps bottom clearance", originalPadding, scroll.paddingBottom)
                assertEquals("Toggling quick actions keeps viewport height", originalHeight, scroll.height)
                main {
                    val actualHistory = IntArray(2).also { control("本书讨论历史").getLocationOnScreen(it) }
                    val actualInput = IntArray(2).also { input().getLocationOnScreen(it) }
                    assertTrue("History stays anchored", historyPosition.contentEquals(actualHistory))
                    assertTrue("Input stays anchored", inputPosition.contentEquals(actualInput))
                }
                SystemClock.sleep(350)
            }
            screenshot("chat-persistent-gradient.png")
        }
    }

    fun testGradientGapsPassScrollingToTheAnswer() {
        val answer = readingAnswer()
        fixture(JSONArray().put(message("gradient-answer", "assistant", answer))) { _, _ ->
            val scroll = views(chrome()).filterIsInstance<ScrollView>().single()
            val density = activity.resources.displayMetrics.density
            main { scroll.scrollTo(0, 700) }
            val toolbar = control("本书讨论历史").parent as View
            contentGesture(chrome().width / 2f, toolbar.top + 4 * density, 100 * density)
            assertTrue("Top gradient gap passes a downward drag to the answer, actual scrollY=${scroll.scrollY}", scroll.scrollY < 700)
            assertFalse("Dragging does not show quick actions", chrome().menuVisible)
            assertPersistentControlsShown()
            main { scroll.scrollTo(0, 700) }
            val composer = input().parent as View
            val composerBounds = android.graphics.Rect()
            main {
                composer.getDrawingRect(composerBounds)
                chrome().offsetDescendantRectToMyCoords(composer, composerBounds)
            }
            contentGesture(chrome().width / 2f, composerBounds.top - 12 * density, -100 * density)
            assertTrue("Bottom gradient gap passes an upward drag to the answer, actual scrollY=${scroll.scrollY}", scroll.scrollY > 700)
            assertFalse("Dragging leaves quick actions hidden", chrome().menuVisible)
            assertPersistentControlsShown()
        }
    }

    fun testInitialLongAnswerEndsAboveComposer() {
        val answer = readingAnswer()
        fixture(JSONArray().put(message("initial-long-answer", "assistant", answer))) { _, _ ->
            val scroll = views(chrome()).filterIsInstance<ScrollView>().single()
            val composer = input().parent as View
            SystemClock.sleep(350)
            val initialComposerHeight = composer.height
            main {
                val expectedBottom = maxOf(0, scroll.getChildAt(0).bottom + scroll.paddingBottom - scroll.height)
                assertTrue("Fixture has a scrollable answer", expectedBottom > 700)
                assertEquals("Opening a long answer reaches its exact bottom", expectedBottom, scroll.scrollY)
            }
            fun assertAnswerActionsAboveComposer() {
                main {
                    val composerTop = IntArray(2).also { composer.getLocationOnScreen(it) }[1]
                    val toolbar = control("本书讨论历史").parent as View
                    val toolbarBottom = IntArray(2).also { toolbar.getLocationOnScreen(it) }[1] + toolbar.height
                    listOf("复制", "朗读", "存为笔记").forEach { label ->
                        val action = control(label)
                        val top = IntArray(2).also { action.getLocationOnScreen(it) }[1]
                        assertTrue("Answer action is shown: $label", action.isShown)
                        assertTrue("Answer action is below the toolbar: $label", top >= toolbarBottom)
                        assertTrue("Answer action clears the composer: $label", top + action.height <= composerTop)
                    }
                }
            }
            assertAnswerActionsAboveComposer()
            screenshot("chat-initial-long-answer.png")
            main { input().setText("第一行\n第二行\n第三行\n第四行\n第五行") }
            SystemClock.sleep(350)
            main {
                assertEquals("Input grows to five lines", 5, input().lineCount)
                assertTrue("Five-line input grows its capsule", composer.height > initialComposerHeight)
                val dock = composer.parent as View
                val safeBottom=(dock.layoutParams as android.widget.FrameLayout.LayoutParams).bottomMargin
                assertEquals("Content clearance tracks the grown input dock", safeBottom + dock.height + UiKit(activity).chatDp(24), scroll.paddingBottom)
                scroll.scrollTo(0, scroll.getChildAt(0).bottom + scroll.paddingBottom)
            }
            assertAnswerActionsAboveComposer()
            assertPersistentControlsShown()
            screenshot("chat-five-line-input-bottom.png")
            main { scroll.scrollTo(0, 0) }
            main {
                assertEquals("Answer start remains reachable", 0, scroll.scrollY)
                val text = views(scroll).filterIsInstance<TextView>().single { it.text.contains("先读懂一段话") }
                val textTop = IntArray(2).also { text.getLocationOnScreen(it) }[1] + text.totalPaddingTop
                val toolbar = control("本书讨论历史").parent as View
                val toolbarBottom = IntArray(2).also { toolbar.getLocationOnScreen(it) }[1] + toolbar.height
                val composerTop = IntArray(2).also { composer.getLocationOnScreen(it) }[1]
                assertTrue("First line clears the toolbar", textTop + text.layout.getLineTop(0) >= toolbarBottom)
                assertTrue("First line clears the five-line composer", textTop + text.layout.getLineBottom(0) <= composerTop)
            }
            assertPersistentControlsShown()
            screenshot("chat-five-line-input-top.png")
        }
    }

    fun testHeaderDestinationsPreserveDraftAndConversation() = fixture(greetings()) { store, id ->
        val draft = "立刻保存的聊天草稿"
        main { input().setText(draft); control("本书讨论历史").performClick() }
        val history = views(activity.window.decorView).filterIsInstance<ConversationHistoryDrawer>().single()
        assertTrue(views(history).filterIsInstance<TextView>().any { it.text == "伴读" })
        assertEquals(draft, AiEngine.findConversation(store.read(id), conversation).optString("draft"))
        main { activity.onBackPressed() }
        assertEquals(draft, input().text.toString())
        moreAction("本书笔记")
        assertTrue(views(activity.window.decorView).filterIsInstance<TextView>().any { it.text == "笔记" })
        main { activity.onBackPressed() }
        assertEquals(draft, input().text.toString())
        moreAction("设置")
        assertTrue(views(activity.window.decorView).filterIsInstance<TextView>().any { it.text == "AI 配置" })
        main { activity.onBackPressed() }
        assertEquals(draft, input().text.toString())
        val before = store.read(id).getJSONArray("conversations").length()
        main { control("新开对话").performClick() }
        val saved = store.read(id)
        assertEquals(before + 1, saved.getJSONArray("conversations").length())
        assertEquals(draft, AiEngine.findConversation(saved, conversation).optString("draft"))
        assertEquals("New conversation starts with an empty draft", "", input().text.toString())
        val newest = saved.getJSONArray("conversations").getJSONObject(before)
        assertFalse(newest.optString("id") == conversation)
        assertEquals("New conversation waits for a question", 0, newest.getJSONArray("messages").length())
        assertFalse(AiTasks.active.keys.any { it.startsWith("$id:") })
        main { activity.onBackPressed() }
        assertEquals(draft, input().text.toString())
    }

    fun testReferenceTextMatchesOriginalLayout() {
        val answer = """
            从照片看，鼻梁整体比较自然，鼻头圆润度尚可，但照片角度不足以准确观察鼻翼和鼻部整体结构。

            传统相学认为鼻子与财富、事业、自我意识有关。

            按照传统说法，这类鼻部特征通常被赋予比较平和、稳妥的象征。

            但不能由此推断一个人的实际财运、事业能力或者经济观念。

            ## 四、口相：传统上象征表达与情感

            从照片看，嘴唇大小适中，唇形比较自然。

            传统相学认为口与语言表达、人际交往、情感表达有关。

            这类口相在传统解读中往往被归为：

            - 说话方式比较柔和。
            - 表达不显得特别强势。
            - 重视交流时的氛围。

            但嘴唇形态无法判断一个人是否擅长沟通、是否忠诚或者是否善于处理亲密关系。

            ---

            ## 五、综合分析

            如果只按照传统相学的象征性说法，可以把这个人的面相归纳为：
        """.trimIndent()
        fixture(JSONArray().put(message("matched-reference-answer", "assistant", answer))) { store, id ->
            main {
                val scroll = views(chrome()).filterIsInstance<ScrollView>().single()
                val text = views(scroll).filterIsInstance<TextView>().single { it.isTextSelectable }
                val styled = text.text as Spanned
                assertEquals("Chinese text uses the reference line height", text.textSize*UiKit.CHAT_LINE_HEIGHT,
                    (text.layout.getLineTop(1)-text.layout.getLineTop(0)).toFloat(),1f)
                File(activity.filesDir,"chat-reference-metrics.txt").writeText(
                    "size=${text.textSize}, spacing=${text.lineSpacingExtra}, metrics=${text.paint.fontMetricsInt}\n" +
                        (0 until minOf(text.lineCount,20)).joinToString("\n") { line ->
                            "$line top=${text.layout.getLineTop(line)} baseline=${text.layout.getLineBaseline(line)} end=${text.layout.getLineEnd(line)}"
                        })
                val heading = "四、口相：传统上象征表达与情感"
                val headingStart = styled.toString().indexOf(heading)
                assertTrue("Reference heading is present", headingStart >= 0)
                val headingEnd = headingStart + heading.length
                assertTrue("Chat heading uses the reference relative size", styled
                    .getSpans(headingStart, headingEnd, RelativeSizeSpan::class.java).any { it.sizeChange == 1.3f })
                assertTrue("Chat heading keeps the reference regular weight", styled
                    .getSpans(headingStart, headingEnd, StyleSpan::class.java).none { it.style and Typeface.BOLD != 0 })
                listOf(false, true).forEach { streaming ->
                    val body = AnswerText.render(BookIndex(store.read(id)), "普通正文与**加粗文字**", null,
                        streaming, activity.resources.displayMetrics.density, AnswerText.Typography.CHAT).text
                    val boldStart = body.toString().indexOf("加粗文字")
                    assertTrue("Explicit body bold remains available, streaming=$streaming", body
                        .getSpans(boldStart, boldStart + 4, StyleSpan::class.java).any { it.style and Typeface.BOLD != 0 })
                }
                val textLocation = IntArray(2).also { text.getLocationOnScreen(it) }
                val viewportLocation = IntArray(2).also { scroll.getLocationOnScreen(it) }
                scroll.scrollTo(0, scroll.scrollY + textLocation[1] - viewportLocation[1] + UiKit(activity).chatDp(11))
                chrome().showControls(false)
            }
            assertPersistentControlsShown()
            assertFalse("Reference screenshot keeps book and listen hidden", chrome().menuVisible)
            screenshot("chat-reference-matched-text.png")
        }
    }

    fun testLongQuestionWrapsWithinNarrowViewport() {
        val question = "在阅读中理解自己的经验。".repeat(12) + "LongUnbrokenQuestion".repeat(12)
        val messages = JSONArray().put(message("long-user", "user", question))
            .put(message("long-answer", "assistant", "长问题可以完整换行，继续阅读和输入。"))
        fixture(messages) { _, _ ->
            main {
                chrome().showControls(true)
                views(chrome()).filterIsInstance<ScrollView>().single().scrollTo(0, 0)
            }
            main {
                val bubble = views(chrome()).single { it.tag == "chat-user-bubble" }
                val text = views(bubble).filterIsInstance<TextView>().single { it.tag == "chat-user-text" }
                val scroll = views(chrome()).filterIsInstance<ScrollView>().single()
                val location = IntArray(2).also { bubble.getLocationOnScreen(it) }
                val viewport = IntArray(2).also { scroll.getLocationOnScreen(it) }
                assertTrue("Bubble stays within viewport left edge", location[0] >= viewport[0])
                assertTrue("Bubble stays within viewport right edge", location[0] + bubble.width <= viewport[0] + scroll.width)
                assertTrue("Long text wraps", text.lineCount > 1)
                assertEquals("All question characters remain laid out", question.length,
                    text.layout.getLineEnd(text.lineCount - 1))
                assertTrue("Text height accommodates every line", text.height >= text.layout.height)
                assertTrue("Text fits its padded bubble", text.width + bubble.paddingLeft + bubble.paddingRight <= bubble.width)
            }
            screenshot("chat-reference-long-question.png")
        }
    }
}
