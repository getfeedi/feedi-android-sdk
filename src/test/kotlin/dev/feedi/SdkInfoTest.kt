package dev.feedi

import java.util.Locale
import org.junit.Test
import kotlin.test.assertEquals

class SdkInfoTest {
    @Test
    fun `sdk version matches the published artifact version`() {
        assertEquals(System.getProperty("feedi.sdkVersion"), SdkInfo.version)
        assertEquals("feedi-android-sdk/${SdkInfo.version}", SdkInfo.userAgent)
    }

    @Test
    fun `locale metadata drops per user extensions`() {
        assertEquals("en-US", Locale.forLanguageTag("en-US-u-fw-mon-mu-celsius").metadataLanguageTag())
        assertEquals("ar-EG", Locale.forLanguageTag("ar-EG-u-nu-latn-ca-islamic").metadataLanguageTag())
        assertEquals("de-DE", Locale.forLanguageTag("de-DE-x-private").metadataLanguageTag())
        assertEquals("zh-Hant-TW", Locale.forLanguageTag("zh-Hant-TW").metadataLanguageTag())
        assertEquals("und", Locale.ROOT.metadataLanguageTag())
    }
}
