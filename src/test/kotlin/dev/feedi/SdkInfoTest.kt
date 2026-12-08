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
        assertEquals("en-US", Locale.forLanguageTag("en-US-a-abc-t-de-u-ca-gregory-x-y").metadataLanguageTag())
        assertEquals("de-DE-1996", Locale.forLanguageTag("de-DE-1996").metadataLanguageTag())
        assertEquals("sl-rozaj-biske-1994", Locale.forLanguageTag("sl-rozaj-biske-1994-u-ca-gregory").metadataLanguageTag())
        assertEquals("und-US", Locale.forLanguageTag("und-US").metadataLanguageTag())
        assertEquals("und", Locale.forLanguageTag("x-private").metadataLanguageTag())
        // Legacy Java variants become private use (x-lvariant-JP) in the tag, so they are dropped too.
        @Suppress("DEPRECATION")
        assertEquals("ja-JP", Locale("ja", "JP", "JP").metadataLanguageTag())
    }
}
