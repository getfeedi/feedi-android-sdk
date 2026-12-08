package dev.feedi

import org.json.JSONException
import org.json.JSONObject

/** Decodes the feedback receipt without `java.time`, so a successful submit works on API 24 and 25. */
internal object ReceiptJson {
    fun decode(body: String): FeediReceipt {
        val json = try {
            JSONObject(body)
        } catch (_: JSONException) {
            throw FeediError.DecodingError()
        }

        val id = json.optString("id").trim()
        val receivedAt = json.optString("receivedAt").trim()
        if (id.isEmpty() || receivedAt.isEmpty()) {
            throw FeediError.DecodingError()
        }

        val timestamp = UtcTimestamp.parse(receivedAt) ?: throw FeediError.DecodingError()
        return FeediReceipt(id = id, epochSecond = timestamp.epochSecond, nanoOfSecond = timestamp.nanoOfSecond)
    }
}
