package dev.feedi

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.test.assertEquals
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Test

/** Exercises the real `HttpURLConnection` transport against a loopback server. */
class UrlConnectionHttpTransportTest {
    @Test
    fun `client posts the api contract over the real transport`() = runTest {
        LoopbackServer(status = 201, body = """{"id":"fb_wire","receivedAt":"2026-05-27T18:00:00Z"}""").use { server ->
            val client = FeediClient(
                configuration = FeediConfiguration(apiKey = "feedi_eu_pk_wire", apiBaseUrl = server.baseUrl),
                transport = UrlConnectionHttpTransport(),
                metadataProvider = StaticMetadataProvider(),
                ioDispatcher = Dispatchers.IO,
            )

            val receipt = client.submitFeedback(message = "Héllo from the wire")

            assertEquals("fb_wire", receipt.id)
            assertEquals("POST /v1/feedback HTTP/1.1", server.requestLine)
            assertEquals("Bearer feedi_eu_pk_wire", server.requestHeaders["authorization"])
            assertEquals("application/json; charset=utf-8", server.requestHeaders["content-type"])
            // The platform default agent (device model, build id, OS version) must never be sent.
            assertEquals("feedi-android-sdk/${SdkInfo.version}", server.requestHeaders["user-agent"])
            val body = JSONObject(server.requestBody)
            assertEquals("Héllo from the wire", body.getString("message"))
            assertEquals("com.example.app", body.getString("appIdentifier"))
        }
    }

    @Test
    fun `transport returns error status and body`() {
        LoopbackServer(status = 403, body = """{"error":"app_identifier_mismatch"}""").use { server ->
            val response = UrlConnectionHttpTransport().execute(server.request())

            assertEquals(403, response.statusCode)
            assertEquals("""{"error":"app_identifier_mismatch"}""", response.body)
        }
    }

    @Test
    fun `transport does not follow redirects`() {
        LoopbackServer(status = 302, body = "", locationPath = "/elsewhere").use { server ->
            val response = UrlConnectionHttpTransport().execute(server.request())

            assertEquals(302, response.statusCode)
            assertEquals(1, server.connectionCount)
        }
    }

    @Test
    fun `transport caps the response body it reads`() {
        val oversized = "x".repeat(UrlConnectionHttpTransport.maxResponseBytes * 3)
        LoopbackServer(status = 200, body = oversized).use { server ->
            val response = UrlConnectionHttpTransport().execute(server.request())

            assertEquals(200, response.statusCode)
            assertEquals(UrlConnectionHttpTransport.maxResponseBytes, response.body.length)
        }
    }
}

/** Minimal single-threaded HTTP/1.1 server; answers every connection with the same response. */
private class LoopbackServer(
    private val status: Int,
    private val body: String,
    private val locationPath: String? = null,
) : AutoCloseable {
    private val socket = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
    private val connections = AtomicInteger()

    @Volatile var requestLine: String = ""
        private set

    @Volatile var requestHeaders: Map<String, String> = emptyMap()
        private set

    @Volatile var requestBody: String = ""
        private set

    val baseUrl: String = "http://127.0.0.1:${socket.localPort}"
    val connectionCount: Int get() = connections.get()

    init {
        thread(isDaemon = true, name = "feedi-loopback-server") {
            try {
                while (true) {
                    socket.accept().use(::serve)
                }
            } catch (_: IOException) {
                // Closed by the test, or the client stopped reading early.
            }
        }
    }

    fun request(): HttpRequest = HttpRequest(
        url = "$baseUrl/v1/feedback",
        method = "POST",
        headers = mapOf("Content-Type" to "application/json; charset=utf-8"),
        body = "{}",
    )

    override fun close() {
        socket.close()
    }

    private fun serve(client: Socket) {
        connections.incrementAndGet()
        val input = client.getInputStream()
        val head = input.readHead().split("\r\n")
        val headers = head.drop(1)
            .filter { it.contains(':') }
            .associate { it.substringBefore(':').trim().lowercase() to it.substringAfter(':').trim() }
        val length = headers["content-length"]?.toIntOrNull() ?: 0
        val payload = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val read = input.read(payload, offset, length - offset)
            if (read < 0) break
            offset += read
        }
        requestLine = head.first()
        requestHeaders = headers
        requestBody = String(payload, Charsets.UTF_8)

        val bytes = body.toByteArray(Charsets.UTF_8)
        val location = locationPath?.let { "Location: $baseUrl$it\r\n" }.orEmpty()
        val responseHead = "HTTP/1.1 $status Status\r\n" +
            "Content-Type: application/json\r\n" +
            "Content-Length: ${bytes.size}\r\n" +
            location +
            "Connection: close\r\n\r\n"
        try {
            client.getOutputStream().apply {
                write(responseHead.toByteArray(Charsets.US_ASCII))
                write(bytes)
                flush()
            }
        } catch (_: IOException) {
            // The transport stops reading once it hits its response cap.
        }
    }

    private fun InputStream.readHead(): String {
        val buffer = ByteArrayOutputStream()
        while (true) {
            val next = read()
            if (next < 0) break
            buffer.write(next)
            val bytes = buffer.toByteArray()
            val size = bytes.size
            if (size >= 4 && bytes[size - 4] == CR && bytes[size - 3] == LF && bytes[size - 2] == CR && bytes[size - 1] == LF) {
                break
            }
        }
        return String(buffer.toByteArray(), Charsets.US_ASCII).trimEnd()
    }

    private companion object {
        const val CR: Byte = 13
        const val LF: Byte = 10
    }
}
