package cn.aibandu.speech

import java.util.Locale
import kotlin.math.roundToInt

/** The single 0.5–2.0x scale shared by the settings sheet and the floating speech label. */
object SpeechRates {
    const val MIN=0.5f
    const val MAX=2f
    const val STEP=0.1f
    const val MAX_PROGRESS=15
    fun clamp(value:Float):Float=if(!value.isFinite())1f else value.coerceIn(MIN,MAX)
    fun fromProgress(progress:Int):Float=clamp(MIN+progress.coerceIn(0,MAX_PROGRESS)*STEP)
    fun progressOf(rate:Float):Int=((clamp(rate)-MIN)/STEP).roundToInt().coerceIn(0,MAX_PROGRESS)
    fun label(rate:Float):String=String.format(Locale.ROOT,"%.1f×",clamp(rate))
}
