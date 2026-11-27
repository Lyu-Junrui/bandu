package cn.aibandu.ui

import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.test.ActivityInstrumentationTestCase2
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.os.SystemClock
import cn.aibandu.MainActivity

@Suppress("DEPRECATION")
class UiKitDeviceTest:ActivityInstrumentationTestCase2<MainActivity>(MainActivity::class.java) {
    fun testWideInlineIconAndLabelStayTogetherAndReflow() {
        val a=activity
        val ui=UiKit(a)
        lateinit var button:Button
        main {
            button=ui.button("朗读总览",Action.TEXT,"audio"){}
            a.setContentView(LinearLayout(a).apply {
                addView(button,LinearLayout.LayoutParams(ui.dp(320),ui.dp(56)))
            })
        }
        waitForButtonLayouts(listOf(button))
        main {
            assertInlineContentCentered(button,ui)
            button.text="原文"
            val replacement=ui.icon("font",UiKit.TOOL).apply{setBounds(0,0,ui.dp(24),ui.dp(24))}
            button.setCompoundDrawablesRelative(replacement,null,null,null)
        }
        waitForButtonLayouts(listOf(button))
        main {
            assertInlineContentCentered(button,ui)
            button.text="保存语音设置并返回阅读"
            button.layoutParams=LinearLayout.LayoutParams(ui.dp(112),LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        waitForButtonLayouts(listOf(button))
        main {
            assertEquals(ui.dp(14),button.paddingLeft)
            assertEquals(ui.dp(14),button.paddingRight)
            assertTrue("Narrow inline actions must wrap naturally",button.layout.lineCount>1)
            assertTrue("Wrapped labels must remain inside the button",button.totalPaddingTop+button.layout.height+button.totalPaddingBottom<=button.height)
        }
    }

    fun testNavigationIconAndLabelFormOneCenteredBlock() {
        val a=activity
        val ui=UiKit(a)
        lateinit var button:Button
        main {
            button=ui.navigationItem("shelf","书架",true){}
            a.setContentView(LinearLayout(a).apply {
                addView(button,LinearLayout.LayoutParams(ui.dp(112),ui.dp(76)))
            })
        }
        val doubleSize=24f/a.resources.configuration.fontScale
        listOf(12f,doubleSize).forEach { textSize ->
            main { button.textSize=textSize }
            waitForButtonLayouts(listOf(button))
            main {
                val icon=button.compoundDrawablesRelative[1]!!
                val label=button.layout
                val iconTop=button.paddingTop
                val iconBottom=iconTop+icon.bounds.height()
                val labelTop=button.baseline-label.getLineBaseline(0)
                val labelBottom=labelTop+label.height
                assertEquals("Navigation icon and label need a real 5dp gap",ui.dp(5),labelTop-iconBottom)
                assertTrue("Navigation content must be centered as a whole",kotlin.math.abs(iconTop-(button.height-labelBottom))<=1)
                assertTrue("Large navigation labels must stay inside the button",labelBottom<=button.height)
                assertEquals(1,label.lineCount)
            }
        }
    }

    fun testFixedSizeInlineButtonRecentersAfterOnlyTextChanges() {
        val a=activity
        val ui=UiKit(a)
        val buttons=mutableListOf<Button>()
        main {
            val host=LinearLayout(a).apply{orientation=LinearLayout.VERTICAL}
            listOf(200,320).forEach { width ->
                val button=ui.button("朗读本书总览",Action.TEXT,"audio"){}
                assertTrue("Native button text must retain String equality",button.text=="朗读本书总览")
                buttons.add(button)
                host.addView(button,LinearLayout.LayoutParams(ui.dp(width),ui.dp(56)))
            }
            a.setContentView(host)
        }
        waitForButtonLayouts(buttons)
        val initialInsets=mutableListOf<Int>()
        val initialSizes=mutableListOf<Pair<Int,Int>>()
        main {
            buttons.forEach { button ->
                assertInlineContentCentered(button,ui)
                initialInsets.add(button.paddingLeft)
                initialSizes.add(button.width to button.height)
                button.text="原文"
            }
        }
        waitForButtonLayouts(buttons)
        main {
            buttons.forEachIndexed { index,button ->
                assertEquals("Text changes must preserve fixed control dimensions",initialSizes[index],button.width to button.height)
                assertTrue("A shorter label needs its own centered inset",button.paddingLeft>initialInsets[index])
                assertInlineContentCentered(button,ui)
            }
        }
    }

    private fun assertInlineContentCentered(button:Button,ui:UiKit) {
        val icon=button.compoundDrawablesRelative[0]!!
        val label=button.layout
        val iconLeft=button.paddingLeft
        val iconRight=iconLeft+icon.bounds.width()
        val labelLeft=button.totalPaddingLeft+label.getLineLeft(0)
        val labelRight=labelLeft+label.getLineWidth(0)
        assertEquals("Inline icon and label need a real 7dp gap",ui.dp(7).toFloat(),labelLeft-iconRight,.5f)
        assertTrue("Inline content must be centered as a whole",kotlin.math.abs(iconLeft-(button.width-labelRight))<=1f)
    }

    private fun waitForButtonLayouts(buttons:List<Button>) {
        for(attempt in 0 until 250) {
            var ready=false
            main { ready=buttons.all{it.isAttachedToWindow && it.isLaidOut && !it.isLayoutRequested && it.layout!=null} }
            if(ready)return
            SystemClock.sleep(20)
        }
        fail("Button content did not settle after native layout")
    }

    fun testExpandedIconControlCentersBothAxes() {
        val a=activity
        main {
            val ui=UiKit(a)
            val button=ui.iconButton("font","阅读设置"){}
            ui.styleIconButton(button,"font",UiKit.TOOL,26)
            val width=ui.dp(88)
            val height=ui.dp(52)
            button.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY))
            button.layout(0,0,width,height)
            val icon=button.compoundDrawablesRelative[0]!!
            assertEquals((width-icon.bounds.width())/2,button.paddingLeft)
            assertEquals((height-icon.bounds.height())/2,button.paddingTop)
            assertEquals(button.paddingLeft,button.paddingRight)
            assertEquals(button.paddingTop,button.paddingBottom)
            assertFalse(button.includeFontPadding)
        }
    }

    fun testButtonDisabledAndFocusedStatesUseSharedMaterial() {
        val a=activity
        lateinit var button:android.widget.Button
        main {
            val ui=UiKit(a)
            button=ui.button("保存",Action.PRIMARY,"note"){}
            val host=android.widget.LinearLayout(a).apply {
                orientation=android.widget.LinearLayout.VERTICAL
                addView(button,android.widget.LinearLayout.LayoutParams(ui.dp(200),ui.dp(56)))
            }
            a.setContentView(host)
            button.measure(View.MeasureSpec.makeMeasureSpec(ui.dp(200),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(ui.dp(56),View.MeasureSpec.EXACTLY))
            button.layout(0,0,ui.dp(200),ui.dp(56))
        }
        main {
            assertTrue("Stateful button must be attached before checking native drawable states",button.isAttachedToWindow)
            assertTrue("Stateful button must complete measurement and layout",button.isLaidOut)
            val background=button.background as RippleDrawable
            val surfaces=background.getDrawable(0) as StateListDrawable
            val icon=button.compoundDrawablesRelative[0]!!
            background.state=intArrayOf(android.R.attr.state_enabled)
            val normal=surfaces.current
            background.state=intArrayOf(android.R.attr.state_enabled,android.R.attr.state_focused)
            assertNotSame(normal,surfaces.current)
            button.isEnabled=false
            button.refreshDrawableState()
            assertNotSame(normal,surfaces.current)
            assertTrue(icon.alpha<255)
            assertTrue(button.textColors.isStateful)
            assertFalse(button.currentTextColor==Color.WHITE)
        }
    }

    fun testCustomIconHonorsNativeStatefulTint() {
        val a=activity
        main {
            val icon=UiKit(a).icon("play",Color.BLACK)
            icon.setBounds(0,0,48,48)
            icon.setTintList(ColorStateList(arrayOf(intArrayOf(-android.R.attr.state_enabled),intArrayOf()),intArrayOf(Color.RED,Color.BLUE)))
            fun centerColor(enabled:Boolean):Int {
                icon.state=if(enabled)intArrayOf(android.R.attr.state_enabled) else intArrayOf()
                val bitmap=Bitmap.createBitmap(48,48,Bitmap.Config.ARGB_8888)
                icon.draw(Canvas(bitmap))
                val color=bitmap.getPixel(24,24)
                bitmap.recycle()
                return color
            }
            val enabled=centerColor(true)
            val disabled=centerColor(false)
            assertTrue(Color.blue(enabled)>Color.red(enabled))
            assertTrue(Color.red(disabled)>Color.blue(disabled))
            assertTrue(Color.alpha(disabled)<Color.alpha(enabled))
        }
    }

    private fun main(action:()->Unit) {
        var failure:Throwable?=null
        instrumentation.runOnMainSync {
            try { action() } catch(error:Throwable) { failure=error }
        }
        instrumentation.waitForIdleSync()
        failure?.let{throw it}
    }
}
