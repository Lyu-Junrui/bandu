package cn.aibandu

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ReadingPreferencesTest {
    @Test fun appearanceChoicesRoundTripAndUnknownValuesFallBack() {
        val original=ReadingPreferences(background="blue",firstLineIndent=true,pageTurn="instant")
        assertEquals(original,ReadingPreferences.from(original.toJson()))
        val fallback=ReadingPreferences.from(JSONObject("""{"readerBackground":"url(evil)","readerPageTurn":"invalid"}"""))
        assertEquals("none",fallback.background)
        assertEquals("slide",fallback.pageTurn)
        assertFalse(fallback.firstLineIndent)
    }
    @Test fun legacySizeIsKeptAndNewSettingsWorkOfflineByDefault() {
        val p=ReadingPreferences.from(JSONObject("{\"fontSize\":26}"))
        assertEquals(26,p.fontSize)
        assertEquals("sans",p.fontFamily)
        assertEquals(24,p.margin)
        assertEquals(0.25,p.paragraphSpacing,0.001)
        assertTrue(p.fullscreen)
        assertEquals(-1f,p.brightness)
    }
    @Test fun corruptPreferencesCannotBreakLayoutOrInjectCss() {
        val p=ReadingPreferences.from(JSONObject("""{"fontSize":999,"readerFont":"url(evil)","readerTheme":"unknown","readerLineHeight":-1,"readerMargin":500,"readerParagraph":999,"readerBrightness":4}"""))
        assertEquals(34,p.fontSize)
        assertEquals("serif",p.fontFamily)
        assertEquals("paper",p.theme)
        assertEquals(1.4,p.lineHeight,0.001)
        assertEquals(36,p.margin)
        assertEquals(1.2,p.paragraphSpacing,0.001)
        assertEquals(1f,p.brightness)
        assertEquals(20,ReadingPreferences.from(JSONObject("{\"fontSize\":null}")).fontSize)
    }
    @Test fun savingReadingChoicesPreservesProviderConfigAndRoundTrips() {
        val config=JSONObject("{\"model\":\"existing-model\",\"readerFont\":\"sans\",\"readerTheme\":\"night\",\"readerFullscreen\":false,\"readerBrightness\":0.3,\"readerMargin\":18}")
        val p=ReadingPreferences.from(config)
        p.writeTo(config)
        assertEquals("existing-model",config.getString("model"))
        assertEquals(p,ReadingPreferences.from(config))
        assertEquals("sans",p.fontFamily)
        assertEquals("night",p.theme)
        assertFalse(p.fullscreen)
        assertEquals(0.3f,p.brightness)
    }
}
