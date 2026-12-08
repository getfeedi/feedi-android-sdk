package dev.feedi

import androidx.annotation.RequiresApi
import java.time.Instant

/**
 * Feedi's receipt for accepted feedback: the feedback [id] and the time the server received it.
 *
 * Read the time with [receivedAtEpochMillis], which works on every supported Android version.
 * [receivedAt] returns a `java.time.Instant`, which exists only on API 26+ (or in apps that enable
 * core library desugaring); on API 24 and 25 without desugaring it throws `NoClassDefFoundError`.
 *
 * Receipts compare equal when their ids and received times match to the nanosecond.
 */
public class FeediReceipt internal constructor(
    public val id: String,
    private val epochSecond: Long,
    private val nanoOfSecond: Int,
) {
    init {
        require(nanoOfSecond in 0..999_999_999) { "nanoOfSecond out of range: $nanoOfSecond" }
    }

    /** Creates a receipt from milliseconds since the Unix epoch; works on every API level. */
    public constructor(id: String, receivedAtEpochMillis: Long) : this(
        id = id,
        epochSecond = receivedAtEpochMillis.floorDiv(1_000L),
        nanoOfSecond = receivedAtEpochMillis.mod(1_000L).toInt() * 1_000_000,
    )

    /** Creates a receipt from an `Instant`, keeping its full nanosecond precision. */
    @RequiresApi(26)
    public constructor(id: String, receivedAt: Instant) : this(
        id = id,
        epochSecond = receivedAt.epochSecond,
        nanoOfSecond = receivedAt.nano,
    )

    /**
     * When Feedi received the feedback, in milliseconds since the Unix epoch (UTC). Feedi reports
     * millisecond precision, so this is exact for receipts returned by `submitFeedback`.
     *
     * Works on every API level. Throws `ArithmeticException` only for a receipt constructed from an
     * `Instant` outside the `Long` millisecond range, like `Instant.toEpochMilli()`.
     */
    public val receivedAtEpochMillis: Long
        get() = UtcTimestamp.epochMilli(epochSecond, nanoOfSecond)

    /**
     * When Feedi received the feedback, as an `Instant`.
     *
     * Requires API 26+, or core library desugaring on API 24 and 25. Use [receivedAtEpochMillis] otherwise.
     */
    @get:RequiresApi(26)
    public val receivedAt: Instant
        get() = Instant.ofEpochSecond(epochSecond, nanoOfSecond.toLong())

    public operator fun component1(): String = id

    /** Returns [receivedAt]; requires API 26+ or core library desugaring. */
    @RequiresApi(26)
    public operator fun component2(): Instant = receivedAt

    /** Requires API 26+ or core library desugaring; use the `(id, receivedAtEpochMillis)` constructor otherwise. */
    @RequiresApi(26)
    public fun copy(id: String = this.id, receivedAt: Instant = this.receivedAt): FeediReceipt =
        FeediReceipt(id = id, receivedAt = receivedAt)

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is FeediReceipt) return false
        return id == other.id && epochSecond == other.epochSecond && nanoOfSecond == other.nanoOfSecond
    }

    /** Same value as 1.1.1's data class: `31 * id.hashCode() + receivedAt.hashCode()`. */
    override fun hashCode(): Int {
        val instantHash = (epochSecond xor (epochSecond ushr 32)).toInt() + 51 * nanoOfSecond
        return 31 * id.hashCode() + instantHash
    }

    /** Same text as 1.1.1's data class, for example `FeediReceipt(id=fb_123, receivedAt=2026-05-27T18:00:00Z)`. */
    override fun toString(): String =
        "FeediReceipt(id=$id, receivedAt=${UtcTimestamp.format(epochSecond, nanoOfSecond)})"
}
