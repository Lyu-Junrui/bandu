package cn.aibandu.discussion

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.test.ActivityInstrumentationTestCase2
import android.view.View
import android.view.ViewGroup
import android.view.Gravity
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ScrollView
import android.widget.TextView
import cn.aibandu.MainActivity
import cn.aibandu.ai.AiEngine
import cn.aibandu.ai.AiTasks
import cn.aibandu.data.Store
import cn.aibandu.data.obj
import cn.aibandu.ui.UiKit
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

@Suppress("DEPRECATION")
class ConversationHistoryDeviceTest : ActivityInstrumentationTestCase2<MainActivity>(MainActivity::class.java) {
    private val currentConversation = "history-current"
    private val titles = listOf(
        "解释半结构化面试", "分析面相性格", "问候交流", "问候交流", "新聊天", "新聊天",
        "分析心理模式与原生家庭", "分析头像心理模式", "提升认知交流", "缓解夜晚寂寞 siunners?",
        "面试问独生子女目的", "手掌筋疼询问", "练肩前束动作推荐", "鸡蛋摄入建议", "前锯肌训练动作推荐",
        "如何安排阅读时间", "讨论书中的人物关系"
    )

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

    private fun drawer() = views(activity.window.decorView).filterIsInstance<ConversationHistoryDrawer>().single()
    private fun drawerControl(label: String) = views(drawer()).single { it.contentDescription == label }
    private fun chat() = views(activity.window.decorView).filterIsInstance<DiscussionChrome>().single()
    private fun input() = views(chat()).filterIsInstance<EditText>().single()
    private fun historyTitle(title: String) = views(drawer()).filterIsInstance<TextView>().first { it.text.toString() == title }
    private fun heading() = views(drawer()).filterIsInstance<TextView>()
        .single { it.text.toString() == "伴读" }.parent as View

    private fun topFade(): View {
        val panel = heading().parent as ViewGroup
        return (0 until panel.childCount).map { panel.getChildAt(it) }.single {
            it.background is GradientDrawable && (it.layoutParams as? FrameLayout.LayoutParams)?.gravity == Gravity.TOP
        }
    }

    private fun visibleBounds(view: View): Rect = Rect().also {
        assertTrue("View has visible geometry: ${view.javaClass.simpleName}", view.getGlobalVisibleRect(it))
        assertTrue("Visible geometry has positive dimensions", it.width() > 0 && it.height() > 0)
    }

    private fun lineBounds(text: TextView): Rect {
        val origin = IntArray(2)
        text.getLocationOnScreen(origin)
        val layout = text.layout
        return Rect(
            origin[0] + text.totalPaddingLeft + layout.getLineLeft(0).toInt(),
            origin[1] + text.totalPaddingTop + layout.getLineTop(0),
            origin[0] + text.totalPaddingLeft + layout.getLineRight(0).toInt(),
            origin[1] + text.totalPaddingTop + layout.getLineBottom(0)
        )
    }

    private fun assertBelowHeading(text: TextView) {
        val header = visibleBounds(heading())
        val row = visibleBounds(text)
        val line = lineBounds(text)
        assertTrue("The first history row has space below the complete heading", row.top > header.bottom)
        assertTrue("Unscrolled history text clears the top fade", line.top >= visibleBounds(topFade()).bottom)
    }

    private fun darkPixelsInLine(text: TextView): Int {
        SystemClock.sleep(150)
        val line = lineBounds(text)
        val image = instrumentation.uiAutomation.takeScreenshot()
        try {
            var count = 0
            for (y in line.top.coerceAtLeast(0) until line.bottom.coerceAtMost(image.height)) {
                for (x in line.left.coerceAtLeast(0) until line.right.coerceAtMost(image.width)) {
                    val pixel = image.getPixel(x, y)
                    if (Color.red(pixel) < 48 && Color.green(pixel) < 48 && Color.blue(pixel) < 48) count++
                }
            }
            return count
        } finally { image.recycle() }
    }

    private fun openDrawer() {
        main { views(chat()).single { it.contentDescription == "本书讨论历史" }.performClick() }
        assertTrue("History drawer is attached", drawer().isShown)
    }

    private fun screen(): String = MainActivity::class.java.getDeclaredField("screen").apply {
        isAccessible = true
    }.get(activity) as String

    private fun fixture(empty: Boolean = false, action: (Store, String) -> Unit) {
        val current = activity
        val store = Store.get(current)
        val id = "book:history-drawer-${System.currentTimeMillis()}"
        val originalConfig = store.config().toString()
        val source = "阅读让我们停下来，认真理解自己的经验。".repeat(30)
        val now = System.currentTimeMillis()
        fun message(id: String, role: String, text: String) = obj("id" to id, "role" to role,
            "text" to text, "complete" to true, "state" to "complete", "citations" to JSONArray())
        fun conversation(index: Int, title: String): JSONObject {
            val messages = JSONArray()
            if (title != "新聊天") {
                messages.put(message("u$index", "user", title))
                messages.put(message("a$index", "assistant", "这是一段用于保留滚动位置的回答。\n\n".repeat(60)))
            }
            return obj("id" to if (index == 0) currentConversation else "history-$index",
                "scope" to "book", "created" to now - index * 1000L, "draft" to "", "messages" to messages)
        }
        val conversations = JSONArray()
        if (!empty) titles.forEachIndexed { index, title -> conversations.put(conversation(index, title)) }
        val book = obj("id" to id, "title" to "历史记录样式验证", "author" to "测试", "cover" to "",
            "analysisPaused" to true, "analysisComplete" to true, "status" to "全书理解完成",
            "bookOverview" to obj("text" to "阅读与日常经验。", "at" to 1),
            "segments" to JSONArray().put(obj("id" to "s0", "text" to source, "html" to "<p>$source</p>")),
            "chapters" to JSONArray().put(obj("id" to "c0", "title" to "第一章", "start" to 0, "end" to 1)),
            "position" to obj("segment" to "s0", "offset" to 0), "locations" to JSONObject(),
            "scopes" to JSONObject().put("book", obj("id" to "book", "type" to "book", "title" to "全书", "start" to 0, "end" to 1)),
            "notes" to JSONArray(), "conversations" to conversations)
        store.update("config") { it.remove("encryptedKey") }
        store.update(id) { saved -> book.keys().forEach { saved.put(it, book.get(it)) } }
        val openChat = MainActivity::class.java.getDeclaredMethod("chat", String::class.java, String::class.java,
            String::class.java, Boolean::class.javaPrimitiveType).apply { isAccessible = true }
        try {
            if (empty) {
                main {
                    current.shelf()
                    val history = MainActivity::class.java.getDeclaredMethod("conversationHistory", String::class.java,
                        String::class.java).apply { isAccessible = true }
                    history.invoke(current, id, "*")
                }
            } else main { openChat.invoke(current, id, "book", currentConversation, false) }
            action(store, id)
        } finally {
            main { current.shelf() }
            store.delete(id)
            store.update("config") { saved ->
                saved.keys().asSequence().toList().forEach { saved.remove(it) }
                val old = JSONObject(originalConfig)
                old.keys().forEach { saved.put(it, old.get(it)) }
            }
        }
    }

    private fun screenshot(name: String) {
        SystemClock.sleep(350)
        val image = instrumentation.uiAutomation.takeScreenshot()
        val folder = File(instrumentation.targetContext.getExternalFilesDir(null), "history-drawer")
        folder.mkdirs()
        File(folder, name).outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        image.recycle()
    }

    fun testHistoryUsesChatPaletteAndButtonSurfaces() = fixture { _, _ ->
        val discussion = chat()
        val historyButton = views(discussion).single { it.contentDescription == "本书讨论历史" }
        val sendButton = views(discussion).single { it.contentDescription == "发送" }
        screenshot("chat-palette.png")
        openDrawer()
        main {
            val panel = heading().parent as ViewGroup
            assertEquals("History and chat share the page background",
                (discussion.background as ColorDrawable).color, (panel.background as ColorDrawable).color)
            listOf(Gravity.TOP, Gravity.BOTTOM).forEach { gravity ->
                fun gradient(parent: ViewGroup) = (0 until parent.childCount).map { parent.getChildAt(it) }
                    .single { it.background is GradientDrawable && (it.layoutParams as? FrameLayout.LayoutParams)?.gravity == gravity }
                    .background as GradientDrawable
                assertTrue("History and chat share gradient colors and opacity for $gravity",
                    gradient(discussion).colors!!.contentEquals(gradient(panel).colors!!))
            }
            fun fill(view: View): Int {
                val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
                try {
                    view.background.draw(Canvas(bitmap))
                    return bitmap.getPixel(view.width / 2, view.height / 2)
                } finally { bitmap.recycle() }
            }
            val searchButton = drawerControl("搜索对话")
            assertEquals("Search and chat history buttons share the white fill", fill(historyButton), fill(searchButton))
            assertEquals("Search and chat history buttons share elevation", historyButton.elevation, searchButton.elevation, 0f)
            assertEquals("New chat and send share the primary blue", fill(sendButton), fill(drawerControl("新开对话")))
        }
        screenshot("history-palette.png")
    }

    fun testReferenceHistoryDrawerShowsPlainTitlesAndBrand() = fixture { _, _ ->
        openDrawer()
        main {
            assertEquals("Drawer keeps the underlying chat active", "chat", screen())
            assertTrue(views(drawer()).filterIsInstance<TextView>().any { it.text.toString() == "伴读" })
            titles.filter { it != "新聊天" }.forEach { title ->
                val row = historyTitle(title)
                assertEquals("History titles stay single-line", 1, row.maxLines)
            }
            listOf("搜索对话", "关闭历史记录", "新开对话").forEach {
                assertTrue("Drawer control has an accessible name: $it", drawerControl(it).isShown)
            }
            val overlay = drawer()
            val brand = views(overlay).filterIsInstance<TextView>().single { it.text.toString() == "伴读" }
            assertEquals(24f * UiKit(activity).chatScale * activity.resources.displayMetrics.scaledDensity, brand.textSize, 0.1f)
            assertEquals(android.graphics.Typeface.createFromAsset(activity.assets, "fonts/SourceHanSerifCN-Bold.otf"), brand.typeface)
            assertFalse("Unsent conversations are hidden", views(overlay).filterIsInstance<TextView>().any { it.text.toString() == "新聊天" })
            val panel = brand.parent.parent as View
            val panelWidth = ((overlay.width - overlay.paddingLeft - overlay.paddingRight) * .8f).toInt()
            assertEquals("The reference panel occupies eighty percent of the viewport", panelWidth, panel.width)
            assertTrue("The panel leaves a shaded area on the right", panel.width < overlay.width)
            val brandRect = Rect()
            assertTrue("Brand is rendered in the viewport", brand.getGlobalVisibleRect(brandRect))
            assertTrue("Brand has a nonempty visible rectangle", brandRect.width() > 0 && brandRect.height() > 0)
            val firstRow = historyTitle(titles.first())
            val rowRect = Rect()
            assertTrue("First conversation is rendered in the viewport", firstRow.getGlobalVisibleRect(rowRect))
            assertTrue("First conversation has a nonempty visible rectangle", rowRect.width() > 0 && rowRect.height() > 0)
            val newChat = drawerControl("新开对话")
            val chatRect = Rect()
            assertTrue("New-chat button is rendered in the viewport", newChat.getGlobalVisibleRect(chatRect))
            assertEquals("New-chat button is fully visible horizontally", newChat.width, chatRect.width())
            assertEquals("New-chat button is fully visible vertically", newChat.height, chatRect.height())
            assertEquals("New-chat height matches the chat toolbar", UiKit(activity).chatControlSize, newChat.height)
            assertEquals("Search height matches the chat toolbar", UiKit(activity).chatControlSize, drawerControl("搜索对话").height)
            assertTrue("New-chat button clears the brand", chatRect.top >= brandRect.bottom)
            assertFalse("History omits legacy date group headings",
                views(drawer()).filterIsInstance<TextView>().any { it.text.toString() in listOf("今天", "昨天", "本周") })
        }
        screenshot("history-reference-standard.png")
    }

    fun testInitialHistoryClearsHeadingAndFadesOnlyAfterScrolling() = fixture { _, _ ->
        openDrawer()
        val firstRow = historyTitle(titles.first())
        val scroller = views(drawer()).filterIsInstance<ScrollView>().single()
        main {
            assertEquals("Newly opened history starts at the top", 0, scroller.scrollY)
            assertBelowHeading(firstRow)
        }
        val initialLine = lineBounds(firstRow)
        val initialHeader = visibleBounds(heading())
        val initialDarkPixels = darkPixelsInLine(firstRow)
        assertTrue("Initial first-row glyphs render in dark ink", initialDarkPixels > 10)
        screenshot("history-initial.png")
        main { scroller.scrollTo(0, firstRow.height) }
        main {
            val fade = visibleBounds(topFade())
            val scrolledLine = lineBounds(firstRow)
            assertEquals("Scrolling one row reproduces the reference header overlap", firstRow.height, scroller.scrollY)
            assertTrue("Scrolled first-row glyphs enter the top fade", scrolledLine.top < fade.bottom && scrolledLine.bottom > fade.top)
            assertEquals("Heading remains anchored while history scrolls", initialHeader, visibleBounds(heading()))
        }
        val scrolledDarkPixels = darkPixelsInLine(firstRow)
        assertTrue("The header fade removes most dark first-row glyph pixels: initial=$initialDarkPixels, scrolled=$scrolledDarkPixels",
            scrolledDarkPixels < initialDarkPixels / 2)
        screenshot("history-scrolled.png")
        main { scroller.scrollTo(0, 0) }
        main { assertBelowHeading(firstRow) }
        assertEquals("Scrolling back restores the first row", initialLine, lineBounds(firstRow))
        assertTrue("Scrolling back restores dark first-row glyphs", darkPixelsInLine(firstRow) > 10)
    }

    fun testBackClosesDrawerAndPreservesDraftScrollAndView() = fixture { store, id ->
        val draft = "尚未发送的历史侧栏草稿"
        val composer = input()
        val scroller = views(chat()).filterIsInstance<ScrollView>().single()
        main { composer.setText(draft); scroller.scrollTo(0, 220) }
        val position = scroller.scrollY
        openDrawer()
        assertEquals(draft, AiEngine.findConversation(store.read(id), currentConversation).optString("draft"))
        main { activity.onBackPressed() }
        assertTrue("Back closes only the history drawer", views(activity.window.decorView).none { it is ConversationHistoryDrawer })
        assertEquals("chat", screen())
        assertSame("Closing history keeps the original input", composer, input())
        assertEquals(draft, input().text.toString())
        assertEquals("Closing history retains the exact scroll position", position, scroller.scrollY)
    }

    fun testOutsideControlClosesDrawer() = fixture { _, _ ->
        val composer = input()
        openDrawer()
        main { drawerControl("关闭历史记录").performClick() }
        assertTrue(views(activity.window.decorView).none { it is ConversationHistoryDrawer })
        assertSame(composer, input())
        assertEquals("chat", screen())
    }

    fun testSearchFiltersNoResultsAndClearRestoresTitles() = fixture { _, _ ->
        openDrawer()
        main { drawerControl("搜索对话").performClick() }
        val search = views(drawer()).filterIsInstance<EditText>().single()
        assertEquals("搜索对话", search.hint.toString())
        main { search.setText("原生家庭") }
        assertTrue(historyTitle("分析心理模式与原生家庭").isShown)
        main { assertBelowHeading(historyTitle("分析心理模式与原生家庭")) }
        assertTrue("Unmatched history titles are filtered", views(drawer()).filterIsInstance<TextView>()
            .none { it.isShown && it.text.toString() == "分析面相性格" })
        main { search.setText("完全没有对应会话的关键词") }
        assertTrue("No-result search has no conversation rows", views(drawer()).filterIsInstance<TextView>()
            .none { it.isShown && it.text.toString() in titles })
        main { assertBelowHeading(views(drawer()).filterIsInstance<TextView>().single { it.text.toString() == "未找到相关对话" }) }
        screenshot("history-search-empty.png")
        main { drawerControl("清空搜索").performClick() }
        assertEquals("", search.text.toString())
        assertTrue("Clear restores focus to search", search.hasFocus())
        titles.filter { it != "新聊天" }.forEach { historyTitle(it) }
        screenshot("history-search-cleared.png")
    }

    fun testSelectingHistoryOpensSavedConversation() = fixture { store, id ->
        main { input().setText("切换前的草稿") }
        openDrawer()
        main { historyTitle("分析面相性格").performClick() }
        assertTrue("Picking a conversation closes the drawer", views(activity.window.decorView).none { it is ConversationHistoryDrawer })
        assertEquals("chat", screen())
        val saved = store.read(id)
        assertEquals("history-1", saved.optString("lastConversation"))
        assertEquals("切换前的草稿", AiEngine.findConversation(saved, currentConversation).optString("draft"))
        assertTrue(views(chat()).filterIsInstance<TextView>().any { it.text.toString() == "分析面相性格" })
        assertFalse("Opening history never starts a model request", AiTasks.active.keys.any { it.startsWith("$id:") })
    }

    fun testNewChatPreservesOldConversationsAndStartsEmpty() = fixture { store, id ->
        val count = store.read(id).getJSONArray("conversations").length()
        main { input().setText("创建新聊天前的草稿") }
        openDrawer()
        main { drawerControl("新开对话").performClick() }
        assertTrue(views(activity.window.decorView).none { it is ConversationHistoryDrawer })
        val saved = store.read(id)
        assertEquals(count + 1, saved.getJSONArray("conversations").length())
        assertEquals("创建新聊天前的草稿", AiEngine.findConversation(saved, currentConversation).optString("draft"))
        val newest = AiEngine.findConversation(saved, saved.getString("lastConversation"))
        assertEquals(0, newest.getJSONArray("messages").length())
        assertEquals("", input().text.toString())
        assertFalse(AiTasks.active.keys.any { it.startsWith("$id:") })
    }

    fun testEmptyHistoryStillOffersSearchAndNewChat() = fixture(empty = true) { store, id ->
        assertTrue(drawer().isShown)
        assertTrue(views(drawer()).filterIsInstance<TextView>().any { it.text.toString() == "伴读" })
        assertTrue(drawerControl("搜索对话").isShown)
        main { assertBelowHeading(views(drawer()).filterIsInstance<TextView>().single { it.text.toString() == "还没有对话" }) }
        screenshot("history-empty.png")
        main { drawerControl("新开对话").performClick() }
        assertEquals(1, store.read(id).getJSONArray("conversations").length())
        assertEquals("chat", screen())
    }

    fun testDraftAndBlankUserMessagesStayOutOfHistory() = fixture { store, id ->
        store.update(id) { book ->
            AiEngine.findConversation(book, "history-4").put("draft", "尚未发送的内容")
            AiEngine.findConversation(book, "history-5").getJSONArray("messages")
                .put(obj("role" to "user", "text" to " \n\t"))
                .put(obj("role" to "assistant", "text" to "只有助手消息"))
        }
        openDrawer()
        assertFalse(views(drawer()).filterIsInstance<TextView>().any { it.text.toString() == "新聊天" })
        main { drawerControl("搜索对话").performClick() }
        main { views(drawer()).filterIsInstance<EditText>().single().setText("新聊天") }
        historyTitle("未找到相关对话")
        assertEquals("尚未发送的内容", AiEngine.findConversation(store.read(id), "history-4").optString("draft"))
    }
}
