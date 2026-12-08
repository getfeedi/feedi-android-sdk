package dev.feedi

import java.time.Instant
import java.time.format.DateTimeParseException
import kotlin.random.Random
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class UtcTimestampTest {
    @Test
    fun `parses the backend toISOString form and the form without fractional seconds`() {
        assertParsed("2026-05-27T18:00:00.000Z", 1_779_904_800L, 0)
        assertParsed("2026-05-27T18:00:00Z", 1_779_904_800L, 0)
        assertParsed("1970-01-01T00:00:00Z", 0L, 0)
    }

    @Test
    fun `keeps fractional precision down to the nanosecond`() {
        assertParsed("2026-05-27T18:00:00.1Z", 1_779_904_800L, 100_000_000)
        assertParsed("2026-05-27T18:00:00.123Z", 1_779_904_800L, 123_000_000)
        assertParsed("2026-05-27T18:00:00.12345678Z", 1_779_904_800L, 123_456_780)
        assertParsed("2026-05-27T18:00:00.123456789Z", 1_779_904_800L, 123_456_789)
        assertParsed("2026-05-27T18:00:00.000000001Z", 1_779_904_800L, 1)
        assertParsed("1969-12-31T23:59:59.999Z", -1L, 999_000_000)
    }

    @Test
    fun `accepts the same edge forms as Instant parse`() {
        assertParsed("2026-05-27t18:00:00z", 1_779_904_800L, 0)
        assertParsed("2026-05-27T18:00:00.Z", 1_779_904_800L, 0)
        assertParsed("2024-02-29T00:00:00Z", 1_709_164_800L, 0)
        assertParsed("2026-05-27T24:00:00Z", 1_779_926_400L, 0)
        assertParsed("2026-12-31T23:59:60.5Z", 1_798_761_599L, 500_000_000)
        assertParsed("-0001-01-01T00:00:00Z", -62_198_755_200L, 0)
        assertParsed("+12026-05-27T18:00:00Z", 317_349_424_800L, 0)
        assertParsed("+02026-05-27T18:00:00Z", 1_779_904_800L, 0)
    }

    @Test
    fun `rejects invalid and non UTC timestamps`() {
        listOf(
            "",
            "not a date",
            "2026-05-27",
            "2026-05-27T18:00Z",
            "2026-05-27T18:00:00",
            "2026-05-27 18:00:00Z",
            "2026-05-27T18:00:00+00:00",
            "2026-05-27T18:00:00+01:00",
            "2026-05-27T18:00:00.1234567890Z",
            "2026-05-27T18:00:00,1Z",
            "2026-05-27T18:00:00ZZ",
            "2026-5-27T18:00:00Z",
            "2026-05-27T8:00:00Z",
            "2026-02-29T00:00:00Z",
            "2026-04-31T00:00:00Z",
            "2026-13-01T00:00:00Z",
            "2026-00-01T00:00:00Z",
            "2026-05-27T24:00:01Z",
            "2026-05-27T24:00:00.001Z",
            "2026-05-27T23:58:60Z",
            "2026-05-27T18:60:00Z",
            "+2026-05-27T18:00:00Z",
            "12026-05-27T18:00:00Z",
            "-0000-01-01T00:00:00Z",
            "202٦-05-27T18:00:00Z",
            "2026-05-27T18:00:00Z ",
            "+1000000001-01-01T00:00:00Z",
        ).forEach { text -> assertNull(UtcTimestamp.parse(text), text) }
    }

    @Test
    fun `rejects instants whose epoch millis overflow a long`() {
        // Instant.parse accepts these, but receivedAtEpochMillis could not report them.
        assertNotNull(Instant.parse("+292278994-08-17T07:12:55.808Z"))
        assertNull(UtcTimestamp.parse("+292278994-08-17T07:12:55.808Z"))
        assertNull(UtcTimestamp.parse("+1000000000-12-31T23:59:59.999999999Z"))
        assertNull(UtcTimestamp.parse("-1000000000-01-01T00:00:00Z"))
        assertParsed("+292278994-08-17T07:12:55.807Z", Long.MAX_VALUE.floorDiv(1_000L), 807_000_000)
    }

    @Test
    fun `matches Instant parse on generated UTC timestamps`() {
        val years = listOf(
            "2026", "1970", "1969", "0000", "9999", "2000", "1900", "2024", "-0001", "-0004", "-2026",
            "+10000", "+02026", "+00000", "-00000", "-0000", "+2026", "12026", "026", "-001",
            "+999999999", "-999999999", "+292278993", "-292275054", "+0012345678", "+12345678901",
        )
        val months = listOf("00", "01", "02", "03", "04", "12", "13", "1")
        val days = listOf("00", "01", "28", "29", "30", "31", "32")
        val hours = listOf("00", "12", "23", "24", "25", "8")
        val minutes = listOf("00", "59", "60")
        val seconds = listOf("00", "59", "60", "61")
        val fractions = listOf("", ".", ".0", ".1", ".123", ".000000001", ".12345678", ".123456789", ".1234567890")
        val random = Random(20261208)
        repeat(50_000) {
            val text = buildString {
                append(years.random(random)).append('-').append(months.random(random)).append('-')
                append(days.random(random)).append(listOf('T', 't', ' ').random(random))
                append(hours.random(random)).append(':').append(minutes.random(random)).append(':')
                append(seconds.random(random)).append(fractions.random(random)).append(listOf('Z', 'z').random(random))
            }
            assertMatchesInstantParse(text)
        }
    }

    @Test
    fun `formats like Instant toString and round trips`() {
        val random = Random(42)
        val instants = listOf(Instant.EPOCH, Instant.MIN, Instant.MAX, Instant.ofEpochMilli(-1)) +
            List(20_000) {
                val second = when (it % 3) {
                    0 -> random.nextLong(-100_000_000_000L, 300_000_000_000L)
                    1 -> random.nextLong(Instant.MIN.epochSecond, Instant.MAX.epochSecond + 1)
                    else -> random.nextLong(-1_000L, 1_000L)
                }
                val nano = when (it % 4) {
                    0 -> 0
                    1 -> random.nextInt(1_000) * 1_000_000
                    2 -> random.nextInt(1_000_000) * 1_000
                    else -> random.nextInt(1_000_000_000)
                }
                Instant.ofEpochSecond(second, nano.toLong())
            }
        instants.forEach { instant ->
            val text = UtcTimestamp.format(instant.epochSecond, instant.nano)
            assertEquals(instant.toString(), text)
            val millis = runCatching { instant.toEpochMilli() }
            assertEquals(millis.getOrNull(), runCatching { UtcTimestamp.epochMilli(instant.epochSecond, instant.nano) }.getOrNull())
            if (millis.isSuccess) {
                assertMatchesInstantParse(text)
            } else {
                assertFailsWith<ArithmeticException> { UtcTimestamp.epochMilli(instant.epochSecond, instant.nano) }
            }
        }
    }

    private fun assertParsed(text: String, epochSecond: Long, nano: Int) {
        val parsed = assertNotNull(UtcTimestamp.parse(text), text)
        assertEquals(epochSecond, parsed.epochSecond, text)
        assertEquals(nano, parsed.nanoOfSecond, text)
        assertMatchesInstantParse(text)
    }

    private fun assertMatchesInstantParse(text: String) {
        val expected = try {
            Instant.parse(text).takeIf { runCatching { it.toEpochMilli() }.isSuccess }
        } catch (_: DateTimeParseException) {
            null
        }
        val actual = UtcTimestamp.parse(text)
        assertEquals(expected?.epochSecond, actual?.epochSecond, text)
        assertEquals(expected?.nano, actual?.nanoOfSecond, text)
    }
}
