package cn.aibandu.ui

import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Typeface
import android.graphics.drawable.Drawable

internal class LineIcon(private val name: String,color: Int,private val size: Int): Drawable() {
    private var requestedAlpha=255
    private var stateAlpha=255
    private var tint:ColorStateList?=null
    private var iconTintMode:PorterDuff.Mode?=PorterDuff.Mode.SRC_IN
    private var explicitFilter:ColorFilter?=null
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply {this.color=color;style=Paint.Style.STROKE;strokeWidth=1.65f;strokeCap=Paint.Cap.ROUND;strokeJoin=Paint.Join.ROUND}
    override fun getIntrinsicWidth()=size
    override fun getIntrinsicHeight()=size
    override fun draw(canvas: Canvas) {
        canvas.save();canvas.translate(bounds.left.toFloat(),bounds.top.toFloat());canvas.scale(bounds.width()/24f,bounds.height()/24f)
        val p=Path()
        when(name) {
            "shelf-filled"->{
                p.moveTo(21f,3f);p.lineTo(6f,3f);p.cubicTo(1f,3f,1f,10.5f,6f,10.5f);p.lineTo(21f,10.5f);p.cubicTo(18f,8.5f,18f,5f,21f,3f);p.close()
                p.moveTo(3f,13.5f);p.lineTo(18f,13.5f);p.cubicTo(23f,13.5f,23f,21f,18f,21f);p.lineTo(3f,21f);p.cubicTo(6f,19f,6f,15.5f,3f,13.5f);p.close()
                paint.style=Paint.Style.FILL
            }
            "user-filled"->{p.moveTo(12f,2.5f);p.cubicTo(5f,2.5f,7f,12f,9f,13.5f);p.lineTo(9f,16f);p.lineTo(3.5f,19.5f);p.quadTo(2.5f,20f,2.5f,22f);p.lineTo(21.5f,22f);p.quadTo(21.5f,20f,20.5f,19.5f);p.lineTo(15f,16f);p.lineTo(15f,13.5f);p.cubicTo(17f,12f,19f,2.5f,12f,2.5f);p.close();paint.style=Paint.Style.FILL}
            "listen-filled"->{canvas.drawCircle(12f,12f,9.5f,paint);p.moveTo(10f,7f);p.lineTo(17f,12f);p.lineTo(10f,17f);p.close();paint.style=Paint.Style.FILL}
            "book-filled"->{p.moveTo(11.4f,5f);p.quadTo(6f,2.5f,3f,4f);p.lineTo(3f,20f);p.quadTo(7f,18f,11.4f,21f);p.close();p.moveTo(12.6f,5f);p.quadTo(18f,2.5f,21f,4f);p.lineTo(21f,20f);p.quadTo(17f,18f,12.6f,21f);p.close();paint.style=Paint.Style.FILL}
            "chat-filled"->{p.addRoundRect(3f,4.5f,21f,18f,3.5f,3.5f,Path.Direction.CW);p.moveTo(7f,17f);p.lineTo(7f,21.5f);p.lineTo(13f,17f);p.close();paint.style=Paint.Style.FILL}
            "note-filled"->{p.fillType=Path.FillType.EVEN_ODD;p.addRoundRect(5f,2.5f,19f,21.5f,2f,2f,Path.Direction.CW);for(y in listOf(7.5f,11.5f,15.5f))p.addRoundRect(8f,y,16f,y+1.2f,.6f,.6f,Path.Direction.CW);paint.style=Paint.Style.FILL}
            "listen"->{canvas.drawCircle(12f,12f,10f,paint);p.moveTo(10f,7f);p.lineTo(17f,12f);p.lineTo(10f,17f);p.close()}
            "shelf"->{p.moveTo(20f,3f);p.lineTo(6f,3f);p.cubicTo(1f,3f,1f,10f,6f,10f);p.lineTo(20f,10f);p.moveTo(6f,3f);p.cubicTo(3f,5f,3f,8f,6f,10f);p.moveTo(4f,14f);p.lineTo(18f,14f);p.cubicTo(23f,14f,23f,21f,18f,21f);p.lineTo(4f,21f);p.moveTo(18f,14f);p.cubicTo(21f,16f,21f,19f,18f,21f)}
            "user"->{p.addOval(8f,3f,16f,13f,Path.Direction.CW);p.moveTo(9f,13f);p.lineTo(9f,16f);p.lineTo(3f,20f);p.lineTo(3f,22f);p.lineTo(21f,22f);p.lineTo(21f,20f);p.lineTo(15f,16f);p.lineTo(15f,13f)}
            "add-circle"->{canvas.drawCircle(12f,12f,9f,paint);p.moveTo(12f,7f);p.lineTo(12f,17f);p.moveTo(7f,12f);p.lineTo(17f,12f)}
            "check-circle"->{canvas.drawCircle(12f,12f,9f,paint);p.moveTo(7f,12f);p.lineTo(10f,15f);p.lineTo(17f,8f)}
            "undo"->{p.moveTo(8f,4f);p.lineTo(3f,9f);p.lineTo(8f,14f);p.moveTo(3f,9f);p.lineTo(12f,9f);p.cubicTo(18f,9f,21f,12f,21f,19f)}
            "redo"->{p.moveTo(16f,4f);p.lineTo(21f,9f);p.lineTo(16f,14f);p.moveTo(21f,9f);p.lineTo(12f,9f);p.cubicTo(6f,9f,3f,12f,3f,19f)}
            "share"->{canvas.drawCircle(5f,12f,3f,paint);canvas.drawCircle(19f,4f,3f,paint);canvas.drawCircle(19f,20f,3f,paint);p.moveTo(8f,10.5f);p.lineTo(16f,5.5f);p.moveTo(8f,13.5f);p.lineTo(16f,18.5f)}
            "progress-filled"->{val kept=paint.style;paint.style=Paint.Style.FILL;canvas.drawCircle(12f,12f,7f,paint);paint.style=kept;p.moveTo(1f,12f);p.lineTo(3f,12f);p.moveTo(21f,12f);p.lineTo(23f,12f)}
            "progress"->{canvas.drawCircle(12f,12f,6.5f,paint);p.moveTo(1f,12f);p.lineTo(3f,12f);p.moveTo(21f,12f);p.lineTo(23f,12f)}
            "reader-note"->{canvas.drawCircle(12f,12f,10f,paint);p.moveTo(6f,18f);p.cubicTo(6.5f,10f,10f,6f,18f,6f);p.cubicTo(17.5f,13f,14f,17.5f,6f,18f);p.close();p.moveTo(6f,18f);p.lineTo(13.5f,10.5f)}
            "reader-ai"->{p.moveTo(2.5f,21f);p.lineTo(8f,5f);p.lineTo(13.5f,21f);p.moveTo(4.7f,15f);p.lineTo(11.5f,15f);p.moveTo(18f,12f);p.lineTo(18f,21f);p.moveTo(18f,2f);p.quadTo(18.5f,6f,21.5f,6.5f);p.quadTo(18.5f,7f,18f,11f);p.quadTo(17.5f,7f,14.5f,6.5f);p.quadTo(17.5f,6f,18f,2f)}
            "compass"->{canvas.drawCircle(12f,12f,10f,paint);p.moveTo(17.5f,6.5f);p.lineTo(14f,14f);p.lineTo(6.5f,17.5f);p.lineTo(10f,10f);p.close()}
            "bottom"->{p.moveTo(6f,7f);p.lineTo(12f,13f);p.lineTo(18f,7f);p.moveTo(5f,18f);p.lineTo(19f,18f)}
            "moon"->{p.moveTo(19f,16f);p.cubicTo(7f,20f,4f,6f,13f,3f);p.cubicTo(0f,0f,-2f,19f,10f,22f);p.cubicTo(16f,23f,20f,20f,21f,16f);p.close()}
            "moon-filled"->{p.addCircle(12f,12f,9f,Path.Direction.CW);val cut=Path().apply{addCircle(8f,8f,9f,Path.Direction.CW)};p.op(cut,Path.Op.DIFFERENCE);paint.style=Paint.Style.FILL}
            "sun"->{canvas.drawCircle(12f,12f,5.5f,paint);for(i in 0..7){val a=i*Math.PI/4;canvas.drawLine((12+8*kotlin.math.cos(a)).toFloat(),(12+8*kotlin.math.sin(a)).toFloat(),(12+10.5*kotlin.math.cos(a)).toFloat(),(12+10.5*kotlin.math.sin(a)).toFloat(),paint)}}
            "sun-filled"->{val kept=paint.style;paint.style=Paint.Style.FILL;canvas.drawCircle(12f,12f,6.5f,paint);paint.style=kept;for(i in 0..7){val a=i*Math.PI/4;canvas.drawLine((12+8.5*kotlin.math.cos(a)).toFloat(),(12+8.5*kotlin.math.sin(a)).toFloat(),(12+11*kotlin.math.cos(a)).toFloat(),(12+11*kotlin.math.sin(a)).toFloat(),paint)}}
            "font"->{p.moveTo(4f,21f);p.lineTo(12f,3f);p.lineTo(20f,21f);p.moveTo(7f,15f);p.lineTo(17f,15f)}
            "reader-font"->{paint.style=Paint.Style.FILL;paint.typeface=Typeface.create("sans-serif",Typeface.NORMAL);paint.textSize=25f;paint.textAlign=Paint.Align.CENTER;canvas.drawText("A",12f,21.5f,paint)}
            "previous-track"->{p.addRoundRect(4f,5f,6f,19f,.6f,.6f,Path.Direction.CW);p.moveTo(19f,5f);p.lineTo(8f,12f);p.lineTo(19f,19f);p.close();paint.style=Paint.Style.FILL}
            "next-track"->{p.addRoundRect(18f,5f,20f,19f,.6f,.6f,Path.Direction.CW);p.moveTo(5f,5f);p.lineTo(16f,12f);p.lineTo(5f,19f);p.close();paint.style=Paint.Style.FILL}
            "speed"->{p.addArc(3f,3f,21f,21f,145f,250f);p.moveTo(12f,13f);p.lineTo(9f,7f)}
            "text-source"->{p.moveTo(4f,5f);p.lineTo(20f,5f);p.moveTo(12f,5f);p.lineTo(12f,20f);p.moveTo(8f,20f);p.lineTo(16f,20f)}
            "close"->{p.moveTo(6f,6f);p.lineTo(18f,18f);p.moveTo(18f,6f);p.lineTo(6f,18f)}
            "search"->{canvas.drawCircle(10.5f,10.5f,6.5f,paint);p.moveTo(15.5f,15.5f);p.lineTo(21f,21f)}
            "delete"->{p.moveTo(4f,6f);p.lineTo(20f,6f);p.moveTo(9f,6f);p.lineTo(9f,3f);p.lineTo(15f,3f);p.lineTo(15f,6f);p.moveTo(6f,6f);p.lineTo(7f,21f);p.lineTo(17f,21f);p.lineTo(18f,6f);p.moveTo(10f,10f);p.lineTo(10f,17f);p.moveTo(14f,10f);p.lineTo(14f,17f)}
            "chat-delete"->{
                paint.strokeWidth=2f
                p.moveTo(3.5f,6.5f);p.lineTo(20.5f,6.5f)
                p.moveTo(8f,6.5f);p.cubicTo(8f,.5f,16f,.5f,16f,6.5f)
                p.moveTo(5.5f,6.5f);p.lineTo(6.5f,19f)
                p.quadTo(6.7f,21f,8.5f,21f);p.lineTo(15.5f,21f)
                p.quadTo(17.3f,21f,17.5f,19f);p.lineTo(18.5f,6.5f)
                p.moveTo(10f,10.5f);p.lineTo(10f,17f)
                p.moveTo(14f,10.5f);p.lineTo(14f,17f)
            }
            "pause"->{p.addRoundRect(7f,5f,10f,19f,.8f,.8f,Path.Direction.CW);p.addRoundRect(14f,5f,17f,19f,.8f,.8f,Path.Direction.CW);paint.style=Paint.Style.FILL}
            "play"->{val kept=paint.style;paint.style=Paint.Style.FILL;p.moveTo(8f,5f);p.lineTo(8f,19f);p.lineTo(19f,12f);p.close();canvas.drawPath(p,paint);p.reset();paint.style=kept}
            "audio"->{p.moveTo(4f,9f);p.lineTo(8f,9f);p.lineTo(13f,5f);p.lineTo(13f,19f);p.lineTo(8f,15f);p.lineTo(4f,15f);p.close();p.addArc(12f,7f,20f,17f,-65f,130f);p.addArc(10f,3f,24f,21f,-55f,110f)}
            "edit"->{p.moveTo(4f,16f);p.lineTo(16f,4f);p.lineTo(20f,8f);p.lineTo(8f,20f);p.lineTo(4f,21f);p.close();p.moveTo(13f,7f);p.lineTo(17f,11f)}
            "chat-history"->{paint.strokeWidth=2.2f;p.moveTo(4.5f,8f);p.lineTo(20f,8f);p.moveTo(4.5f,16f);p.lineTo(14f,16f)}
            "chat-new"->{
                paint.strokeWidth=2.1f
                p.moveTo(9f,4f);p.lineTo(6f,4f);p.quadTo(3f,4f,3f,7f);p.lineTo(3f,18f)
                p.quadTo(3f,21f,6f,21f);p.lineTo(17f,21f);p.quadTo(20f,21f,20f,18f);p.lineTo(20f,15f)
                p.moveTo(8f,16f);p.lineTo(9f,11.5f);p.lineTo(18f,2.5f)
                p.cubicTo(20f,.5f,23.5f,4f,21.5f,6f);p.lineTo(12.5f,15f);p.close()
            }
            "reader-back"->{
                p.moveTo(15.5f,2.5f);p.lineTo(6f,12f);p.lineTo(15.5f,21.5f)
                p.lineTo(17.5f,19.5f);p.lineTo(10f,12f);p.lineTo(17.5f,4.5f)
                p.close();paint.style=Paint.Style.FILL
            }
            "back"->{p.moveTo(14f,5f);p.lineTo(7f,12f);p.lineTo(14f,19f)}
            "next"->{p.moveTo(9f,5f);p.lineTo(16f,12f);p.lineTo(9f,19f)}
            "chevron-down"->{p.moveTo(6f,9f);p.lineTo(12f,15f);p.lineTo(18f,9f)}
            "chevron-right"->{p.moveTo(9f,6f);p.lineTo(15f,12f);p.lineTo(9f,18f)}
            "settings-chevron"->{
                paint.strokeWidth=2.6f;paint.strokeCap=Paint.Cap.BUTT;paint.strokeJoin=Paint.Join.MITER
                p.moveTo(9f,6.5f);p.lineTo(15f,12f);p.lineTo(9f,17.5f)
            }
            "add"->{p.moveTo(12f,5f);p.lineTo(12f,19f);p.moveTo(5f,12f);p.lineTo(19f,12f)}
            "camera"->{
                paint.strokeWidth=2.1f
                p.moveTo(8f,5.5f);p.lineTo(9.3f,3.5f);p.lineTo(14.7f,3.5f);p.lineTo(16f,5.5f)
                p.lineTo(19f,5.5f);p.quadTo(22f,5.5f,22f,8.5f);p.lineTo(22f,19f)
                p.quadTo(22f,21.5f,19f,21.5f);p.lineTo(5f,21.5f);p.quadTo(2f,21.5f,2f,19f)
                p.lineTo(2f,8.5f);p.quadTo(2f,5.5f,5f,5.5f);p.close()
                canvas.drawCircle(12f,13.2f,4f,paint)
            }
            "photo"->{
                paint.strokeWidth=2.1f
                p.addRoundRect(2f,3.5f,22f,21.5f,3f,3f,Path.Direction.CW)
                canvas.drawCircle(15.5f,9.5f,2.3f,paint)
                p.moveTo(2.5f,16.5f);p.lineTo(7f,12.5f);p.quadTo(8f,11.8f,9f,12.8f);p.lineTo(17.5f,21f)
            }
            "paperclip"->{
                paint.strokeWidth=2.1f
                p.moveTo(5f,8.5f);p.lineTo(5f,16f);p.cubicTo(5f,25f,18f,25f,18f,16f)
                p.lineTo(18f,7f);p.cubicTo(18f,-1f,9f,-1f,9f,7f);p.lineTo(9f,16f)
                p.cubicTo(9f,20f,14f,20f,14f,16f);p.lineTo(14f,6.5f)
            }
            "mic"->{p.addRoundRect(8f,2f,16f,16f,4f,4f,Path.Direction.CW);p.addArc(5f,7f,19f,20f,0f,180f);p.moveTo(12f,20f);p.lineTo(12f,23f)}
            "book"->{p.moveTo(12f,5f);p.cubicTo(8f,3f,4f,3f,3f,4f);p.lineTo(3f,19f);p.cubicTo(6f,18f,9f,18f,12f,20f);p.cubicTo(15f,18f,18f,18f,21f,19f);p.lineTo(21f,4f);p.cubicTo(18f,3f,15f,3f,12f,5f);p.lineTo(12f,20f)}
            "notebook", "notebook-filled"->{
                p.addRoundRect(5f,3f,20f,21f,2f,2f,Path.Direction.CW)
                if(name=="notebook-filled") {
                    p.addRect(6f,17.5f,21f,18.5f,Path.Direction.CCW)
                    p.fillType=Path.FillType.EVEN_ODD
                    paint.style=Paint.Style.FILL
                } else {p.moveTo(5f,18f);p.lineTo(20f,18f)}
            }
            "layers"->{
                p.moveTo(3f,8f);p.lineTo(12f,3f);p.lineTo(21f,8f);p.lineTo(12f,13f);p.close()
                paint.style=Paint.Style.FILL;canvas.drawPath(p,paint);p.reset();paint.style=Paint.Style.STROKE
                p.moveTo(3f,13f);p.lineTo(12f,18f);p.lineTo(21f,13f)
                p.moveTo(3f,18f);p.lineTo(12f,23f);p.lineTo(21f,18f)
            }
            "spark"->{p.moveTo(12f,2f);p.quadTo(13f,10f,21f,12f);p.quadTo(13f,13f,12f,22f);p.quadTo(11f,14f,3f,12f);p.quadTo(11f,11f,12f,2f)}
            "menu"->{for(y in listOf(6f,12f,18f)){p.moveTo(4f,y);p.lineTo(20f,y)}}
            "more"->{for(x in listOf(5f,12f,19f))canvas.drawCircle(x,12f,1f,paint)}
            "more-vertical"->{paint.style=Paint.Style.FILL;for(y in listOf(5f,12f,19f))canvas.drawCircle(12f,y,1.5f,paint)}
            "grip"->{paint.style=Paint.Style.FILL;for(x in listOf(9f,15f))for(y in listOf(6f,12f,18f))canvas.drawCircle(x,y,1.25f,paint)}
            "settings"->{canvas.drawCircle(12f,12f,7f,paint);canvas.drawCircle(12f,12f,2.5f,paint);for(i in 0..7){val a=i*Math.PI/4;canvas.drawLine((12+8*kotlin.math.cos(a)).toFloat(),(12+8*kotlin.math.sin(a)).toFloat(),(12+10*kotlin.math.cos(a)).toFloat(),(12+10*kotlin.math.sin(a)).toFloat(),paint)}}
            "tune"->{canvas.drawCircle(8f,7f,2.5f,paint);canvas.drawCircle(16f,17f,2.5f,paint);p.moveTo(3f,7f);p.lineTo(5.5f,7f);p.moveTo(10.5f,7f);p.lineTo(21f,7f);p.moveTo(3f,17f);p.lineTo(13.5f,17f);p.moveTo(18.5f,17f);p.lineTo(21f,17f)}
            "send"->{p.moveTo(4f,12f);p.lineTo(20f,4f);p.lineTo(15f,21f);p.lineTo(11f,14f);p.lineTo(20f,4f);p.moveTo(4f,12f);p.lineTo(11f,14f)}
            "up"->{p.moveTo(12f,19.5f);p.lineTo(12f,5f);p.moveTo(5.5f,11.5f);p.lineTo(12f,5f);p.lineTo(18.5f,11.5f)}
            "down"->{p.moveTo(12f,4.5f);p.lineTo(12f,19f);p.moveTo(5.5f,12.5f);p.lineTo(12f,19f);p.lineTo(18.5f,12.5f)}
            "stop"->{val kept=paint.style;paint.style=Paint.Style.FILL;canvas.drawRoundRect(android.graphics.RectF(8f,8f,16f,16f),2.2f,2.2f,paint);paint.style=kept}
            "copy"->{p.addRoundRect(9f,9f,20f,20f,2.5f,2.5f,Path.Direction.CW);p.moveTo(15f,9f);p.lineTo(15f,5.5f);p.quadTo(15f,4f,13.5f,4f);p.lineTo(5.5f,4f);p.quadTo(4f,4f,4f,5.5f);p.lineTo(4f,13.5f);p.quadTo(4f,15f,5.5f,15f);p.lineTo(9f,15f)}
            "history"->{canvas.drawCircle(12f,12f,8f,paint);p.moveTo(12f,7f);p.lineTo(12f,12.2f);p.lineTo(15.4f,14.2f)}
            "chat"->{p.addRoundRect(4f,5f,20f,17.5f,3f,3f,Path.Direction.CW);p.moveTo(8.5f,17.5f);p.lineTo(8.5f,21f);p.lineTo(12.5f,17.5f)}
            "reload"->{p.addArc(4f,4f,20f,20f,-40f,290f);p.moveTo(17.5f,3.5f);p.lineTo(19.6f,8.6f);p.lineTo(14.4f,9.2f)}
            "note"->{p.addRoundRect(5f,3f,19f,21f,2f,2f,Path.Direction.CW);for(y in listOf(8f,12f,16f)){p.moveTo(9f,y);p.lineTo(15f,y)}}
            else->{p.addRoundRect(4f,4f,20f,20f,4f,4f,Path.Direction.CW);p.moveTo(8f,12f);p.lineTo(16f,12f)}
        }
        canvas.drawPath(p,paint);paint.style=Paint.Style.STROKE;paint.strokeWidth=1.65f;canvas.restore()
    }
    override fun isStateful()=true
    override fun onStateChange(state:IntArray):Boolean {
        val alpha=if(state.contains(android.R.attr.state_enabled))255 else 92
        val changed=stateAlpha!=alpha || tint?.isStateful==true
        stateAlpha=alpha;paint.alpha=requestedAlpha*stateAlpha/255
        updateFilter(state)
        if(changed)invalidateSelf()
        return changed
    }
    override fun setAlpha(alpha: Int){requestedAlpha=alpha;paint.alpha=alpha*stateAlpha/255;invalidateSelf()}
    override fun getAlpha()=paint.alpha
    override fun setColorFilter(colorFilter: ColorFilter?){explicitFilter=colorFilter;updateFilter(state);invalidateSelf()}
    override fun setTintList(tint:ColorStateList?){this.tint=tint;updateFilter(state);invalidateSelf()}
    override fun setTintMode(tintMode:PorterDuff.Mode?){iconTintMode=tintMode;updateFilter(state);invalidateSelf()}
    private fun updateFilter(state:IntArray) {
        val mode=iconTintMode
        paint.colorFilter=explicitFilter?:if(mode==null)null else tint?.let{PorterDuffColorFilter(it.getColorForState(state,it.defaultColor),mode)}
    }
    @Deprecated("Drawable opacity") override fun getOpacity()=PixelFormat.TRANSLUCENT
}
