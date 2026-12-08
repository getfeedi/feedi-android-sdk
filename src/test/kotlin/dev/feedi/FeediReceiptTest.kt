package dev.feedi

import java.time.Instant
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals

class FeediReceiptTest {
    private val instants = listOf(
        Instant.parse("2026-05-27T18:00:00Z"),
        Instant.parse("2026-05-27T18:00:00.123Z"),
        Instant.parse("2026-05-27T18:00:00.123456789Z"),
        Instant.parse("1969-12-31T23:59:59.999Z"),
        Instant.EPOCH,
        Instant.MIN,
        Instant.MAX,
    )

    @Test
    fun `instant constructor round trips with full precision`() {
        instants.forEach { instant ->
            assertEquals(instant, FeediReceipt(id = "fb_1", receivedAt = instant).receivedAt)
        }
    }

    @Test
    fun `epoch millis constructor matches Instant ofEpochMilli`() {
        listOf(0L, 1L, -1L, -999L, -1_000L, -1_001L, 1_779_904_800_123L, Long.MAX_VALUE, Long.MIN_VALUE).forEach { millis ->
            val receipt = FeediReceipt(id = "fb_1", receivedAtEpochMillis = millis)
            assertEquals(millis, receipt.receivedAtEpochMillis)
            assertEquals(Instant.ofEpochMilli(millis), receipt.receivedAt)
            assertEquals(FeediReceipt(id = "fb_1", receivedAt = Instant.ofEpochMilli(millis)), receipt)
        }
    }

    @Test
    fun `epoch millis floors like Instant toEpochMilli and overflows like it`() {
        val receipt = FeediReceipt(id = "fb_1", receivedAt = Instant.parse("2026-05-27T18:00:00.123456789Z"))
        assertEquals(1_779_904_800_123L, receipt.receivedAtEpochMillis)
        assertEquals(-1L, FeediReceipt("fb_1", Instant.parse("1969-12-31T23:59:59.999999Z")).receivedAtEpochMillis)
        assertFailsWith<ArithmeticException> { FeediReceipt(id = "fb_1", receivedAt = Instant.MAX).receivedAtEpochMillis }
    }

    @Test
    fun `equality hashCode and toString match the 1_1_1 data class`() {
        instants.forEach { instant ->
            val receipt = FeediReceipt(id = "fb_123", receivedAt = instant)
            assertEquals(FeediReceipt(id = "fb_123", receivedAt = instant), receipt)
            assertEquals(31 * "fb_123".hashCode() + instant.hashCode(), receipt.hashCode())
            assertEquals("FeediReceipt(id=fb_123, receivedAt=$instant)", receipt.toString())
            assertNotEquals(FeediReceipt(id = "fb_124", receivedAt = instant), receipt)
        }
        assertNotEquals(
            FeediReceipt(id = "fb_1", receivedAt = Instant.ofEpochSecond(0, 1)),
            FeediReceipt(id = "fb_1", receivedAt = Instant.ofEpochSecond(0, 2)),
        )
        assertNotEquals<Any>("fb_1", FeediReceipt(id = "fb_1", receivedAtEpochMillis = 0L))
    }

    @Test
    fun `copy and destructuring keep working`() {
        val instant = Instant.parse("2026-05-27T18:00:00.123456789Z")
        val later = instant.plusSeconds(60)
        val receipt = FeediReceipt(id = "fb_1", receivedAt = instant)

        assertEquals(receipt, receipt.copy())
        assertEquals(FeediReceipt(id = "fb_2", receivedAt = instant), receipt.copy(id = "fb_2"))
        assertEquals(FeediReceipt(id = "fb_1", receivedAt = later), receipt.copy(receivedAt = later))
        assertEquals(FeediReceipt(id = "fb_2", receivedAt = later), receipt.copy("fb_2", later))

        val (id, receivedAt) = receipt
        assertEquals("fb_1", id)
        assertEquals(instant, receivedAt)
    }
}
