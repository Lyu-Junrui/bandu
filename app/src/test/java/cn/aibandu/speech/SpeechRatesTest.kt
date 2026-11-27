package cn.aibandu.speech

import cn.aibandu.data.obj
import org.junit.Assert.*
import org.junit.Test

class SpeechRatesTest {
    @Test fun progressEndpointsMatchSettingsRange() {
        assertEquals(.5f,SpeechRates.fromProgress(0),0.0001f)
        assertEquals(2f,SpeechRates.fromProgress(SpeechRates.MAX_PROGRESS),0.0001f)
        assertEquals(1f,SpeechRates.fromProgress(5),0.0001f)
    }
    @Test fun everyStepRoundTripsToTheSameProgress() {
        for(p in 0..SpeechRates.MAX_PROGRESS) {
            val rate=SpeechRates.fromProgress(p)
            assertEquals("progress $p -> $rate",p,SpeechRates.progressOf(rate))
        }
    }
    @Test fun everyStepProducesAValidSpeechSetting() {
        for(p in 0..SpeechRates.MAX_PROGRESS) SpeechSettings(rate=SpeechRates.fromProgress(p)).copy(engine="system").validate()
    }
    @Test fun outOfRangeProgressIsClampedNotRejected() {
        assertEquals(.5f,SpeechRates.fromProgress(-40),0.0001f)
        assertEquals(2f,SpeechRates.fromProgress(999),0.0001f)
        assertEquals(0,SpeechRates.progressOf(-1f))
        assertEquals(SpeechRates.MAX_PROGRESS,SpeechRates.progressOf(8f))
    }
    @Test fun nonFiniteRatesFallBackToNormalSpeed() {
        assertEquals(1f,SpeechRates.clamp(Float.NaN),0.0001f)
        assertEquals(1f,SpeechRates.clamp(Float.POSITIVE_INFINITY),0.0001f)
        assertEquals(5,SpeechRates.progressOf(Float.NaN))
    }
    @Test fun labelIsAStableOneDecimalMultiple() {
        assertEquals("0.5×",SpeechRates.label(.5f))
        assertEquals("1.0×",SpeechRates.label(1f))
        assertEquals("2.0×",SpeechRates.label(2f))
        assertEquals("1.2×",SpeechRates.label(SpeechRates.fromProgress(7)))
    }
    @Test fun settingsSheetAndFloatLabelShareTheSameScale() {
        val configured=SpeechSettings.from(obj("tts" to obj("rate" to 1.6)))
        assertEquals(1.6f,configured.rate,0.0001f)
        assertEquals("1.6×",SpeechRates.label(SpeechRates.fromProgress(SpeechRates.progressOf(configured.rate))))
    }
}
