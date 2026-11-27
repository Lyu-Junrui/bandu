package cn.aibandu

import android.graphics.Bitmap
import android.os.SystemClock
import android.test.ActivityInstrumentationTestCase2
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.ScrollView
import android.widget.TextView
import java.io.File

@Suppress("DEPRECATION")
class StartupLayoutDeviceTest : ActivityInstrumentationTestCase2<MainActivity>(MainActivity::class.java) {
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

    private fun showStartup(): MainActivity {
        val current = activity
        SystemClock.sleep(1200)
        val method = MainActivity::class.java.getDeclaredMethod("showStartup").apply { isAccessible = true }
        main { method.invoke(current) }
        SystemClock.sleep(150)
        return current
    }

    fun testBrandCentersAboveMidpointAndAdvancesToShelf() {
        val current = showStartup()
        main {
            val all = views(current.window.decorView)
            val title = all.filterIsInstance<TextView>().single { it.text == current.getString(R.string.app_name) }
            val tagline = all.filterIsInstance<TextView>().single { it.text == current.getString(R.string.brand_tagline) }
            val brand = title.parent as ViewGroup
            val logo = views(brand).filterIsInstance<ImageView>().single()
            val scroll = all.filterIsInstance<ScrollView>().single()
            val density = current.resources.displayMetrics.density
            val viewport = IntArray(2).also { scroll.getLocationOnScreen(it) }
            val center = viewport[0] + scroll.width / 2f
            listOf(logo, title, tagline).forEach { view ->
                val location = IntArray(2).also { view.getLocationOnScreen(it) }
                assertEquals("Each brand element stays horizontally centered", center,
                    location[0] + view.width / 2f, 2f * density)
            }
            assertEquals(Gravity.CENTER, title.gravity)
            assertEquals(Gravity.CENTER, tagline.gravity)
            val brandFont = android.graphics.Typeface.create(
                android.graphics.Typeface.createFromAsset(current.assets, "fonts/NotoSerifSC-Regular.otf"),
                android.graphics.Typeface.BOLD)
            assertEquals("Title uses the bundled Chinese display font", brandFont, title.typeface)
            assertEquals("Tagline uses the regular Chinese font", android.graphics.Typeface.createFromAsset(
                current.assets, "fonts/NotoSerifSC-Regular.otf"), tagline.typeface)
            assertTrue("Title is bold", title.typeface.isBold)
            assertFalse("Tagline uses regular weight", tagline.typeface.isBold)
            assertFalse("Tagline omits the final full stop", tagline.text.endsWith("。"))
            assertFalse("Title has no extra font padding", title.includeFontPadding)
            assertFalse("Tagline has no extra font padding", tagline.includeFontPadding)
            assertEquals("Tagline may wrap without losing text", tagline.text.length,
                tagline.layout.getLineEnd(tagline.lineCount - 1))
            if (brand.height < scroll.height) {
                val location = IntArray(2).also { brand.getLocationOnScreen(it) }
                val expectedTop = viewport[1] + (scroll.height - brand.height) * .4f
                assertEquals("Spare height lifts the complete brand group", expectedTop, location[1].toFloat(), 2f * density)
            } else {
                scroll.fullScroll(View.FOCUS_DOWN)
            }
        }
        val screenshot = instrumentation.uiAutomation.takeScreenshot()
        File(instrumentation.targetContext.filesDir, "startup-layout.png").outputStream().use {
            screenshot.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        screenshot.recycle()
        SystemClock.sleep(1200)
        main {
            assertTrue("Startup automatically reaches the shelf", views(current.window.decorView).any {
                it.contentDescription == "搜索书架"
            })
        }
    }

    fun testLeavingStartupKeepsShelfVisible() {
        val current = showStartup()
        main { current.onBackPressed() }
        SystemClock.sleep(1200)
        main {
            assertTrue("Delayed startup callback preserves the current shelf", views(current.window.decorView).any {
                it.contentDescription == "搜索书架"
            })
        }
    }
}
