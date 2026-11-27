package cn.aibandu

import android.test.ActivityInstrumentationTestCase2
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import org.json.JSONObject
import java.io.File

@Suppress("DEPRECATION")
class LibraryDeviceTest:ActivityInstrumentationTestCase2<MainActivity>(MainActivity::class.java) {
    private fun nodes(view:View):List<View> = listOf(view)+if(view is ViewGroup)
        (0 until view.childCount).flatMap{nodes(view.getChildAt(it))} else emptyList()

    private fun main(action:()->Unit) {
        instrumentation.runOnMainSync(action)
        instrumentation.waitForIdleSync()
    }

    fun testShelfSearchClearsAndCoverActionsRemainReachable() {
        val a=activity
        val state=LibraryState()
        val books=listOf(
            JSONObject().put("id","book:one").put("title","第一性原理").put("author","作者甲"),
            JSONObject().put("id","book:two").put("title","学会提问").put("author","作者乙")
        )
        var opened=""
        var managed=""
        var imported=false
        lateinit var library:LibraryView
        try {
            main {
                a.shelf()
                library=LibraryView(a,books,{_,_->File(a.cacheDir,"missing-cover")},{0L},
                    {opened=it},{managed=it},{imported=true},state)
                a.setContentView(library)
            }
            assertTrue(nodes(library).filterIsInstance<Button>().none{it.text.toString() in listOf("默认","更新","进度","书名")})
            val search=nodes(library).filterIsInstance<EditText>().single()
            main{search.setText("作者乙")}
            assertEquals("作者乙",state.query)
            assertEquals(1,nodes(library).filterIsInstance<BookCoverView>().size)
            main{nodes(library).filterIsInstance<BookCoverView>().single().performClick()}
            assertEquals("book:two",opened)
            main{search.setText("没有这本书")}
            assertTrue(nodes(library).filterIsInstance<BookCoverView>().isEmpty())
            main{nodes(library).first{it.contentDescription=="清除书架搜索"}.performClick()}
            assertEquals("",state.query)
            assertEquals(2,nodes(library).filterIsInstance<BookCoverView>().size)
            assertTrue(nodes(library).filterIsInstance<Button>().none{it.text=="继续阅读"})
            main{nodes(library).filterIsInstance<BookCoverView>().first().performLongClick()}
            assertTrue(managed.isNotBlank())
            main{nodes(library).first{it.contentDescription=="导入 EPUB"}.performClick()}
            assertTrue(imported)
        } finally {main{a.shelf()}}
    }

    fun testBrightnessSheetUsesSavedWindowBrightness() {
        val a=activity
        val store=Store.get(a)
        val original=store.config()
        var dialog:android.app.AlertDialog?=null
        try {
            main {
                a.shelf()
                store.update("config"){it.put("readerBrightness",0.3)}
                val method=MainActivity::class.java.getDeclaredMethod("readingBrightness").apply{isAccessible=true}
                dialog=method.invoke(a) as android.app.AlertDialog
            }
            assertEquals(0.3f,dialog!!.window!!.attributes.screenBrightness)
        } finally {
            main {
                dialog?.dismiss()
                store.update("config"){config->config.keys().asSequence().toList().forEach{config.remove(it)};original.keys().forEach{config.put(it,original.get(it))}}
                a.shelf()
            }
        }
    }
}
