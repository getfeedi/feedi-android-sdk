package dev.feedi

import java.io.File
import java.time.Instant
import java.util.concurrent.Callable
import java.util.zip.ZipFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ReceiptJsonTest {
    @Test
    fun `decodes the backend receipt to the millisecond`() {
        val receipt = ReceiptJson.decode("""{"id":"fb_123","receivedAt":"2026-05-27T18:00:00.123Z"}""")
        assertEquals("fb_123", receipt.id)
        assertEquals(1_779_904_800_123L, receipt.receivedAtEpochMillis)
        assertEquals(Instant.parse("2026-05-27T18:00:00.123Z"), receipt.receivedAt)
    }

    @Test
    fun `keeps sub millisecond precision for receivedAt`() {
        val receipt = ReceiptJson.decode("""{"id":"fb_1","receivedAt":" 2026-05-27T18:00:00.123456789Z "}""")
        assertEquals(Instant.parse("2026-05-27T18:00:00.123456789Z"), receipt.receivedAt)
        assertEquals(1_779_904_800_123L, receipt.receivedAtEpochMillis)
    }

    @Test
    fun `invalid receipts throw decoding error`() {
        listOf(
            "",
            "not json",
            """{"receivedAt":"2026-05-27T18:00:00Z"}""",
            """{"id":" ","receivedAt":"2026-05-27T18:00:00Z"}""",
            """{"id":"fb_1"}""",
            """{"id":"fb_1","receivedAt":1779904800000}""",
            """{"id":"fb_1","receivedAt":"2026-05-27T18:00:00"}""",
            """{"id":"fb_1","receivedAt":"2026-05-27T18:00:00+00:00"}""",
            """{"id":"fb_1","receivedAt":"2026-02-30T18:00:00Z"}""",
            """{"id":"fb_1","receivedAt":"+292278994-08-17T07:12:55.808Z"}""",
        ).forEach { body ->
            assertFailsWith<FeediError.DecodingError>(body) { ReceiptJson.decode(body) }
        }
    }

    /** Only FeediReceipt may mention java.time, and only in members documented as API 26+. */
    @Test
    fun `no main class except FeediReceipt references java time`() {
        val location = File(FeediReceipt::class.java.protectionDomain.codeSource.location.toURI())
        val classes: Map<String, ByteArray> = if (location.isDirectory) {
            location.walkTopDown().filter { it.extension == "class" }
                .associate { it.relativeTo(location).invariantSeparatorsPath to it.readBytes() }
        } else {
            ZipFile(location).use { zip ->
                zip.entries().toList().filter { it.name.endsWith(".class") }
                    .associate { it.name to zip.getInputStream(it).readBytes() }
            }
        }
        assertTrue(classes.keys.any { it.startsWith("dev/feedi/") }, "main classes not found at $location")
        val referencing = classes.filter { (_, bytes) -> String(bytes, Charsets.ISO_8859_1).contains("java/time") }.keys
        assertEquals(setOf("dev/feedi/FeediReceipt.class"), referencing)
    }

    /**
     * Simulates an API 24/25 device without desugaring: the SDK classes are loaded by a class loader
     * that cannot see java.time, then a full submit is run and the receipt read through its
     * every-API members. JVM class loading is lazy like ART's, so any java.time use on that path fails.
     */
    @Test
    fun `submit and receipt work without java time`() {
        val loader = JavaTimeHidingClassLoader(javaClass.classLoader!!)
        @Suppress("UNCHECKED_CAST")
        val probe = loader.loadClass(JavaTimeFreeProbe::class.java.name).getDeclaredConstructor().newInstance() as Callable<String>

        assertEquals(
            "fb_123|1779904800123|true|${FeediReceipt("fb_123", 1_779_904_800_123L).hashCode()}|" +
                "FeediReceipt(id=fb_123, receivedAt=2026-05-27T18:00:00.123Z)|NoClassDefFoundError",
            probe.call(),
        )
    }

    private class JavaTimeHidingClassLoader(private val source: ClassLoader) : ClassLoader(source) {
        override fun loadClass(name: String, resolve: Boolean): Class<*> = synchronized(this) {
            if (name.startsWith("java.time.")) throw ClassNotFoundException(name)
            if (!name.startsWith("dev.feedi.")) return super.loadClass(name, resolve)
            findLoadedClass(name) ?: run {
                val bytes = source.getResourceAsStream(name.replace('.', '/') + ".class")?.use { it.readBytes() }
                    ?: throw ClassNotFoundException(name)
                defineClass(name, bytes, 0, bytes.size)
            }
        }
    }
}

/** Runs inside [ReceiptJsonTest]'s java.time-hiding class loader; must not use java.time itself. */
internal class JavaTimeFreeProbe : Callable<String> {
    override fun call(): String {
        val client = FeediClient(
            configuration = FeediConfiguration(apiKey = "feedi_pk_test"),
            transport = object : HttpTransport {
                override fun execute(request: HttpRequest): HttpResponse =
                    HttpResponse(statusCode = 201, body = """{"id":"fb_123","receivedAt":"2026-05-27T18:00:00.123Z"}""")
            },
            metadataProvider = StaticMetadataProvider(),
            ioDispatcher = Dispatchers.Unconfined,
        )
        val receipt = runBlocking { client.submitFeedback("Hello") }
        val sameReceipt = receipt == FeediReceipt(id = "fb_123", receivedAtEpochMillis = 1_779_904_800_123L)
        // Control: the Instant accessor must fail here, proving java.time really is hidden.
        val instantAccess = try {
            receipt.receivedAt.toString()
        } catch (error: NoClassDefFoundError) {
            error.javaClass.simpleName
        }
        return listOf(receipt.id, receipt.receivedAtEpochMillis, sameReceipt, receipt.hashCode(), receipt, instantAccess)
            .joinToString("|")
    }
}
