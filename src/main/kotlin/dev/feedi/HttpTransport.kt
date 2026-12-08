package dev.feedi

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URI

internal interface HttpTransport {
    fun execute(request: HttpRequest): HttpResponse
}

internal data class HttpRequest(
    val url: String,
    val method: String,
    val headers: Map<String, String>,
    val body: String,
)

internal data class HttpResponse(
    val statusCode: Int,
    val body: String,
)

internal class UrlConnectionHttpTransport : HttpTransport {
    override fun execute(request: HttpRequest): HttpResponse {
        val connection = URI(request.url).toURL().openConnection() as HttpURLConnection
        try {
            connection.requestMethod = request.method
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            // A redirected POST is replayed as a GET without the payload, so a
            // redirect can never deliver feedback; surface the status instead.
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.doOutput = true
            request.headers.forEach { (name, value) ->
                connection.setRequestProperty(name, value)
            }

            OutputStreamWriter(connection.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(request.body)
            }

            val statusCode = connection.responseCode
            val stream = if (statusCode in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.use { it.readUtf8(maxResponseBytes) }.orEmpty()

            return HttpResponse(statusCode = statusCode, body = body)
        } finally {
            connection.disconnect()
        }
    }

    internal companion object {
        /** A receipt is ~100 bytes; anything past this is not a Feedi response. */
        const val maxResponseBytes: Int = 64 * 1024
    }
}

/** Reads at most [limit] bytes so an unexpected response cannot exhaust memory. */
private fun InputStream.readUtf8(limit: Int): String {
    val buffer = ByteArrayOutputStream()
    val chunk = ByteArray(4_096)
    while (buffer.size() < limit) {
        val read = read(chunk, 0, minOf(chunk.size, limit - buffer.size()))
        if (read < 0) {
            break
        }
        buffer.write(chunk, 0, read)
    }
    return String(buffer.toByteArray(), Charsets.UTF_8)
}
