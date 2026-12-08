package dev.feedi

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import java.time.Instant
import java.util.concurrent.Executors
import org.junit.Test
import org.json.JSONObject
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

@OptIn(ExperimentalCoroutinesApi::class)
class FeediClientTest {
    @Test
    fun `metadata opt out skips provider metadata but preserves app id email and custom metadata`() = runTest {
        val provider = CountingMetadataProvider()
        val transport = RecordingTransport()
        val client = FeediClient(
            configuration = FeediConfiguration(apiKey = "feedi_pk_test"),
            transport = transport,
            metadataProvider = provider,
            ioDispatcher = StandardTestDispatcher(testScheduler),
            includeBuiltInMetadata = false,
        )

        client.submitFeedback("Hello", "person@example.com", mapOf("screen" to "home"))

        val body = JSONObject(transport.request.body)
        assertEquals(0, provider.metadataCalls)
        assertEquals(1, provider.appIdentifierCalls)
        assertEquals(0, body.getJSONObject("metadata").length())
        assertEquals("com.example.app", body.getString("appIdentifier"))
        assertEquals("person@example.com", body.getString("email"))
        assertEquals("home", body.getJSONObject("customMetadata").getString("screen"))
    }

    @Test
    fun `explicit true includes built in metadata`() = runTest {
        listOf(true).forEach { enabled ->
            val transport = RecordingTransport()
            val client = FeediClient(
                configuration = FeediConfiguration(apiKey = "feedi_pk_test"),
                transport = transport,
                metadataProvider = StaticMetadataProvider(mapOf("appVersion" to "1.2.3")),
                ioDispatcher = StandardTestDispatcher(testScheduler),
                includeBuiltInMetadata = enabled,
            )

            client.submitFeedback("Hello")

            assertEquals("1.2.3", JSONObject(transport.request.body).getJSONObject("metadata").getString("appVersion"))
        }
    }

    @Test
    fun `reconfigure without metadata flag restores default enabled behavior`() = runTest {
        val transport = RecordingTransport()
        val client = FeediClient(
            configuration = FeediConfiguration(apiKey = "feedi_pk_test"),
            transport = transport,
            metadataProvider = StaticMetadataProvider(mapOf("appVersion" to "1.2.3")),
            ioDispatcher = StandardTestDispatcher(testScheduler),
            includeBuiltInMetadata = false,
        )

        client.configure(apiKey = "feedi_pk_new")
        client.submitFeedback("Hello")

        val body = JSONObject(transport.request.body)
        assertEquals("Bearer feedi_pk_new", transport.request.headers["Authorization"])
        assertEquals("1.2.3", body.getJSONObject("metadata").getString("appVersion"))
        // Context-free reconfiguration keeps the provider the client was built with.
        assertEquals("com.example.app", body.getString("appIdentifier"))
    }

    @Test
    fun `submit feedback without an app identifier fails locally before transport`() = runTest {
        val transport = RecordingTransport()
        val client = FeediClient(
            configuration = null,
            transport = transport,
            metadataProvider = EmptyMetadataProvider,
            ioDispatcher = StandardTestDispatcher(testScheduler),
        )
        client.configure(apiKey = "feedi_eu_pk_test")

        val error = assertFailsWith<FeediError.InvalidConfiguration> {
            client.submitFeedback(message = "Hello")
        }

        assertEquals(true, error.message.orEmpty().contains("Context"))
        assertEquals(0, transport.callCount)
    }

    @Test
    fun `email validation matches the api rule`() = runTest {
        val transport = RecordingTransport()
        val client = FeediClient(
            configuration = FeediConfiguration(apiKey = "feedi_pk_test"),
            transport = transport,
            metadataProvider = StaticMetadataProvider(),
            ioDispatcher = StandardTestDispatcher(testScheduler),
        )
        // Verdicts recorded from the API's own validator; keep both in sync.
        val accepted = listOf(
            "founder@example.com",
            "first.last+tag@sub.example.co",
            "o'brien@example.com",
            "USER_1@EXAMPLE.IO",
            "a-b@x-y.dev",
            "a@1.com",
            "_@x.io",
            "user@x-.com",
        )
        val rejected = listOf(
            "a@b.c",
            "jörg@example.com",
            "user@müller.de",
            "a..b@x.com",
            ".a@x.com",
            "a.@x.com",
            "a!b@x.com",
            "'@x.io",
            "user@host.123",
            "user@x_y.com",
            "user@-x.com",
            "user@example",
            "a b@x.com",
            "a@b@c.com",
            "user@.com",
            "user@example.com.",
        )

        accepted.forEach { email ->
            client.submitFeedback(message = "Hello", userEmail = email)
            assertEquals(email, JSONObject(transport.request.body).getString("email"))
        }
        rejected.forEach { email ->
            assertFailsWith<FeediError.InvalidEmail>(email) {
                client.submitFeedback(message = "Hello", userEmail = email)
            }
        }
        assertEquals(accepted.size, transport.callCount)
    }

    @Test
    fun `submit feedback sends authorized api contract payload and returns receipt`() = runTest {
        val transport = RecordingTransport(
            response = HttpResponse(
                statusCode = 201,
                body = """{"id":"fb_123","receivedAt":"2026-05-27T18:00:00.000Z"}""",
            ),
        )
        val client = FeediClient(
            configuration = FeediConfiguration(apiKey = "feedi_pk_test", apiBaseUrl = "https://api.feedi.dev"),
            transport = transport,
            metadataProvider = StaticMetadataProvider(
                mapOf(
                    "appVersion" to "1.2.3",
                    "buildNumber" to "42",
                    "androidVersion" to "15",
                    "locale" to "en-DE",
                ),
            ),
            ioDispatcher = StandardTestDispatcher(testScheduler),
        )

        val receipt = client.submitFeedback(
            message = "  The import screen is confusing.  ",
            userEmail = " founder@example.com ",
            customMetadata = mapOf(" screen " to " import "),
        )

        assertEquals(
            FeediReceipt(id = "fb_123", receivedAt = Instant.parse("2026-05-27T18:00:00.000Z")),
            receipt,
        )
        assertEquals("https://api.feedi.dev/v1/feedback", transport.request.url)
        assertEquals("POST", transport.request.method)
        assertEquals("Bearer feedi_pk_test", transport.request.headers["Authorization"])
        assertEquals("application/json; charset=utf-8", transport.request.headers["Content-Type"])
        assertEquals("feedi-android-sdk/${SdkInfo.version}", transport.request.headers["User-Agent"])
        val body = JSONObject(transport.request.body)
        assertEquals("The import screen is confusing.", body.getString("message"))
        assertEquals("founder@example.com", body.getString("email"))
        assertEquals("com.example.app", body.getString("appIdentifier"))
        assertEquals("1.2.3", body.getJSONObject("metadata").getString("appVersion"))
        assertEquals("42", body.getJSONObject("metadata").getString("buildNumber"))
        assertEquals("15", body.getJSONObject("metadata").getString("androidVersion"))
        assertEquals("en-DE", body.getJSONObject("metadata").getString("locale"))
        assertEquals("import", body.getJSONObject("customMetadata").getString("screen"))
    }

    @Test
    fun `submit feedback requires configure before using shared facade`() = runTest {
        Feedi.resetForTesting()

        assertFailsWith<FeediError.NotConfigured> {
            Feedi.submitFeedback(message = "Hello")
        }
    }

    @Test
    fun `submit feedback reports not configured before validating input`() = runTest {
        val transport = RecordingTransport()
        val client = FeediClient(
            configuration = null,
            transport = transport,
            metadataProvider = StaticMetadataProvider(),
            ioDispatcher = StandardTestDispatcher(testScheduler),
        )

        assertFailsWith<FeediError.NotConfigured> {
            client.submitFeedback(message = "  ")
        }
        assertEquals(0, transport.callCount)
    }

    @Test
    fun `submit feedback validates message email and metadata before transport`() = runTest {
        val transport = RecordingTransport()
        val client = FeediClient(
            configuration = FeediConfiguration(apiKey = "feedi_pk_test"),
            transport = transport,
            metadataProvider = StaticMetadataProvider(),
            ioDispatcher = StandardTestDispatcher(testScheduler),
        )

        assertFailsWith<FeediError.InvalidMessage> {
            client.submitFeedback(message = "  ")
        }
        assertFailsWith<FeediError.InvalidEmail> {
            client.submitFeedback(message = "Hello", userEmail = "not-email")
        }
        assertFailsWith<FeediError.InvalidCustomMetadata> {
            client.submitFeedback(
                message = "Hello",
                customMetadata = (1..11).associate { "key$it" to "value" },
            )
        }
        assertEquals(0, transport.callCount)
    }

    @Test
    fun `configure rejects invalid public keys and unsafe api base urls`() = runTest {
        val client = FeediClient()

        assertFailsWith<FeediError.InvalidConfiguration> {
            client.configure(apiKey = "  ")
        }
        assertFailsWith<FeediError.InvalidConfiguration> {
            client.configure(apiKey = "secret_key")
        }
        assertFailsWith<FeediError.InvalidConfiguration> {
            client.configure(apiKey = "feedi_pk_test", apiBaseUrl = "http://api.example.com")
        }
        assertFailsWith<FeediError.InvalidConfiguration> {
            client.configure(apiKey = "feedi_pk_test", apiBaseUrl = "not a url")
        }
    }

    @Test
    fun `configure accepts region segmented public write keys`() = runTest {
        val transport = RecordingTransport()
        val client = FeediClient(
            configuration = null,
            transport = transport,
            metadataProvider = StaticMetadataProvider(),
            ioDispatcher = StandardTestDispatcher(testScheduler),
        )

        client.configure(apiKey = " feedi_us_pk_live ")

        client.submitFeedback(message = "Hello")

        assertEquals("Bearer feedi_us_pk_live", transport.request.headers["Authorization"])
    }

    @Test
    fun `configure allows explicit local http api base url for integration tests`() = runTest {
        val transport = RecordingTransport()
        val client = FeediClient(
            configuration = null,
            transport = transport,
            metadataProvider = StaticMetadataProvider(),
            ioDispatcher = StandardTestDispatcher(testScheduler),
        )

        client.configure(apiKey = " feedi_pk_test ", apiBaseUrl = " http://127.0.0.1:8787/ ")

        client.submitFeedback(message = "Hello")

        assertEquals("http://127.0.0.1:8787/v1/feedback", transport.request.url)
        assertEquals("Bearer feedi_pk_test", transport.request.headers["Authorization"])

        client.configure(apiKey = "feedi_pk_test", apiBaseUrl = "http://[::1]:8787")
        client.submitFeedback(message = "Hello")

        assertEquals("http://[::1]:8787/v1/feedback", transport.request.url)
    }

    @Test
    fun `submit feedback maps invalid receipts to decoding error`() = runTest {
        val client = FeediClient(
            configuration = FeediConfiguration(apiKey = "feedi_pk_test"),
            transport = RecordingTransport(HttpResponse(statusCode = 201, body = """{"id":"fb_missing_date"}""")),
            metadataProvider = StaticMetadataProvider(),
            ioDispatcher = StandardTestDispatcher(testScheduler),
        )

        assertFailsWith<FeediError.DecodingError> {
            client.submitFeedback(message = "Hello")
        }
    }

    @Test
    fun `submit feedback maps api failures`() = runTest {
        val rateLimited = FeediClient(
            configuration = FeediConfiguration(apiKey = "feedi_pk_test"),
            transport = RecordingTransport(HttpResponse(statusCode = 429, body = """{"error":"rate_limited"}""")),
            metadataProvider = StaticMetadataProvider(),
            ioDispatcher = StandardTestDispatcher(testScheduler),
        )
        val unavailable = FeediClient(
            configuration = FeediConfiguration(apiKey = "feedi_pk_test"),
            transport = RecordingTransport(HttpResponse(statusCode = 503, body = """{"error":"unavailable"}""")),
            metadataProvider = StaticMetadataProvider(),
            ioDispatcher = StandardTestDispatcher(testScheduler),
        )
        val failed = FeediClient(
            configuration = FeediConfiguration(apiKey = "feedi_pk_test"),
            transport = RecordingTransport(HttpResponse(statusCode = 400, body = """{"error":"bad_request"}""")),
            metadataProvider = StaticMetadataProvider(),
            ioDispatcher = StandardTestDispatcher(testScheduler),
        )
        val mismatch = FeediClient(
            configuration = FeediConfiguration(apiKey = "feedi_pk_test"),
            transport = RecordingTransport(HttpResponse(statusCode = 403, body = """{"error":"app_identifier_mismatch"}""")),
            metadataProvider = StaticMetadataProvider(),
            ioDispatcher = StandardTestDispatcher(testScheduler),
        )

        assertFailsWith<FeediError.RateLimited> {
            rateLimited.submitFeedback(message = "Hello")
        }
        assertFailsWith<FeediError.AppIdentifierMismatch> {
            mismatch.submitFeedback(message = "Hello")
        }
        assertFailsWith<FeediError.ServerUnavailable> {
            unavailable.submitFeedback(message = "Hello")
        }
        val error = assertFailsWith<FeediError.RequestFailed> {
            failed.submitFeedback(message = "Hello")
        }
        assertEquals(400, error.statusCode)
    }

    @Test
    fun `submit feedback runs blocking transport on configured dispatcher`() = runTest {
        val executor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "feedi-test-io")
        }
        val dispatcher = executor.asCoroutineDispatcher()
        val transport = RecordingTransport(
            response = HttpResponse(
                statusCode = 200,
                body = """{"id":"fb_dispatcher","receivedAt":"2026-05-27T18:00:00Z"}""",
            ),
        )
        val client = FeediClient(
            configuration = FeediConfiguration(apiKey = "feedi_pk_test"),
            transport = transport,
            metadataProvider = StaticMetadataProvider(),
            ioDispatcher = dispatcher,
        )

        val receipt = try {
            client.submitFeedback(message = "Hello")
        } finally {
            dispatcher.close()
            executor.shutdown()
        }

        assertEquals("fb_dispatcher", receipt.id)
        assertEquals("feedi-test-io", transport.threadName)
    }

    private class RecordingTransport(
        private val response: HttpResponse = HttpResponse(
            statusCode = 200,
            body = """{"id":"fb_default","receivedAt":"2026-05-27T18:00:00Z"}""",
        ),
    ) : HttpTransport {
        lateinit var request: HttpRequest
        var callCount: Int = 0
            private set
        var threadName: String = ""
            private set

        override fun execute(request: HttpRequest): HttpResponse {
            this.request = request
            callCount += 1
            threadName = Thread.currentThread().name
            return response
        }
    }
}

internal class StaticMetadataProvider(
    private val values: Map<String, String> = mapOf(
        "appVersion" to "unknown",
        "buildNumber" to "unknown",
        "androidVersion" to "unknown",
        "locale" to "und",
    ),
    private val appId: String = "com.example.app",
) : MetadataProvider {
    override fun metadata(): Map<String, String> = values

    override fun appIdentifier(): String = appId
}

private class CountingMetadataProvider : MetadataProvider {
    var metadataCalls: Int = 0
    var appIdentifierCalls: Int = 0

    override fun metadata(): Map<String, String> {
        metadataCalls += 1
        error("metadata must not be read when opted out")
    }

    override fun appIdentifier(): String {
        appIdentifierCalls += 1
        return "com.example.app"
    }
}
