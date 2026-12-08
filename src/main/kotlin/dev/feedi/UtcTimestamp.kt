package dev.feedi

/**
 * ISO-8601 UTC timestamps without `java.time`, which only exists on API 26+.
 *
 * [parse] accepts exactly what `java.time.Instant.parse` accepts for timestamps that end in `Z`
 * (`uuuu-MM-dd'T'HH:mm:ss[.fffffffff]Z`, `T` and `Z` in either case, signed years beyond four digits,
 * `24:00:00` as the next midnight, and a `23:59:60` leap second read as `23:59:59`), except that it also
 * rejects instants whose epoch milliseconds do not fit in a `Long` (years beyond about ±292 million),
 * because [FeediReceipt.receivedAtEpochMillis] must always be readable for a decoded receipt.
 *
 * [format] prints the same text as `Instant.toString()`.
 */
internal object UtcTimestamp {
    /** `Instant.MIN.epochSecond` and `Instant.MAX.epochSecond`. */
    private const val MIN_EPOCH_SECOND = -31_557_014_167_219_200L
    private const val MAX_EPOCH_SECOND = 31_556_889_864_403_199L

    private const val SECONDS_PER_DAY = 86_400L
    private const val NANOS_PER_MILLI = 1_000_000
    private const val MAX_FRACTION_DIGITS = 9
    private const val MAX_YEAR_DIGITS = 10

    class Parsed(val epochSecond: Long, val nanoOfSecond: Int)

    /** Returns the parsed instant, or `null` if [text] is not a valid UTC timestamp. */
    fun parse(text: String): Parsed? {
        val reader = Reader(text)
        val year = reader.year() ?: return null
        if (!reader.char('-')) return null
        val month = reader.digits(2) ?: return null
        if (!reader.char('-')) return null
        val day = reader.digits(2) ?: return null
        if (!reader.charIgnoringCase('T')) return null
        var hour = reader.digits(2) ?: return null
        if (!reader.char(':')) return null
        val minute = reader.digits(2) ?: return null
        if (!reader.char(':')) return null
        var second = reader.digits(2) ?: return null
        val nano = reader.fraction() ?: return null
        if (!reader.charIgnoringCase('Z') || !reader.atEnd) return null

        if (month !in 1..12 || day !in 1..lengthOfMonth(year, month)) return null
        var extraDays = 0
        if (hour == 24 && minute == 0 && second == 0 && nano == 0) {
            hour = 0
            extraDays = 1
        } else if (hour == 23 && minute == 59 && second == 60) {
            second = 59
        }
        if (hour !in 0..23 || minute !in 0..59 || second !in 0..59) return null

        val epochDay = epochDay(year, month, day) + extraDays
        val epochSecond = epochDay * SECONDS_PER_DAY + hour * 3_600L + minute * 60L + second
        if (epochSecond !in MIN_EPOCH_SECOND..MAX_EPOCH_SECOND) return null
        try {
            epochMilli(epochSecond, nano)
        } catch (_: ArithmeticException) {
            return null
        }
        return Parsed(epochSecond, nano)
    }

    /** Same result and overflow behaviour as `Instant.toEpochMilli()`. */
    @Throws(ArithmeticException::class)
    fun epochMilli(epochSecond: Long, nanoOfSecond: Int): Long {
        return if (epochSecond < 0 && nanoOfSecond > 0) {
            val millis = Math.multiplyExact(epochSecond + 1, 1_000L)
            Math.addExact(millis, (nanoOfSecond / NANOS_PER_MILLI - 1_000).toLong())
        } else {
            val millis = Math.multiplyExact(epochSecond, 1_000L)
            Math.addExact(millis, (nanoOfSecond / NANOS_PER_MILLI).toLong())
        }
    }

    /** Same text as `Instant.toString()`. */
    fun format(epochSecond: Long, nanoOfSecond: Int): String {
        val epochDay = epochSecond.floorDiv(SECONDS_PER_DAY)
        val secondOfDay = epochSecond.mod(SECONDS_PER_DAY).toInt()

        // Civil-from-days, Howard Hinnant's algorithm (proleptic Gregorian, March-based years).
        val shifted = epochDay + 719_468L
        val era = shifted.floorDiv(146_097L)
        val dayOfEra = shifted - era * 146_097L
        val yearOfEra = (dayOfEra - dayOfEra / 1_460 + dayOfEra / 36_524 - dayOfEra / 146_096) / 365
        val dayOfYear = dayOfEra - (365 * yearOfEra + yearOfEra / 4 - yearOfEra / 100)
        val marchMonth = (5 * dayOfYear + 2) / 153
        val day = (dayOfYear - (153 * marchMonth + 2) / 5 + 1).toInt()
        val month = (if (marchMonth < 10) marchMonth + 3 else marchMonth - 9).toInt()
        val year = yearOfEra + era * 400 + if (month <= 2) 1 else 0

        val builder = StringBuilder(32)
        // Year rules of LocalDate.toString(): at least four digits, '+' above 9999.
        when {
            year > 9_999 -> builder.append('+').append(year)
            year < 0 -> builder.append('-').pad(-year, 4)
            else -> builder.pad(year, 4)
        }
        builder.append('-').pad(month.toLong(), 2)
        builder.append('-').pad(day.toLong(), 2)
        builder.append('T').pad((secondOfDay / 3_600).toLong(), 2)
        builder.append(':').pad((secondOfDay / 60 % 60).toLong(), 2)
        builder.append(':').pad((secondOfDay % 60).toLong(), 2)
        if (nanoOfSecond > 0) {
            builder.append('.')
            when {
                nanoOfSecond % 1_000_000 == 0 -> builder.pad((nanoOfSecond / 1_000_000).toLong(), 3)
                nanoOfSecond % 1_000 == 0 -> builder.pad((nanoOfSecond / 1_000).toLong(), 6)
                else -> builder.pad(nanoOfSecond.toLong(), 9)
            }
        }
        return builder.append('Z').toString()
    }

    /** Days since 1970-01-01, Howard Hinnant's days-from-civil algorithm. */
    private fun epochDay(year: Long, month: Int, day: Int): Long {
        val marchYear = if (month <= 2) year - 1 else year
        val era = marchYear.floorDiv(400L)
        val yearOfEra = marchYear - era * 400
        val dayOfYear = (153 * (if (month > 2) month - 3 else month + 9) + 2) / 5 + day - 1
        val dayOfEra = yearOfEra * 365 + yearOfEra / 4 - yearOfEra / 100 + dayOfYear
        return era * 146_097L + dayOfEra - 719_468L
    }

    private fun lengthOfMonth(year: Long, month: Int): Int = when (month) {
        2 -> if (isLeapYear(year)) 29 else 28
        4, 6, 9, 11 -> 30
        else -> 31
    }

    private fun isLeapYear(year: Long): Boolean = year % 4 == 0L && (year % 100 != 0L || year % 400 == 0L)

    private fun StringBuilder.pad(value: Long, width: Int): StringBuilder {
        val digits = value.toString()
        repeat(width - digits.length) { append('0') }
        return append(digits)
    }

    private class Reader(private val text: String) {
        private var position = 0

        val atEnd: Boolean get() = position == text.length

        fun char(expected: Char): Boolean {
            if (position >= text.length || text[position] != expected) return false
            position++
            return true
        }

        fun charIgnoringCase(expected: Char): Boolean {
            if (position >= text.length || !text[position].equals(expected, ignoreCase = true)) return false
            position++
            return true
        }

        /** Exactly [count] ASCII digits. */
        fun digits(count: Int): Int? {
            if (position + count > text.length) return null
            var value = 0
            for (index in position until position + count) {
                val char = text[index]
                if (char !in '0'..'9') return null
                value = value * 10 + (char - '0')
            }
            position += count
            return value
        }

        /**
         * `Instant.parse` year rules: four unsigned digits, or a sign followed by up to ten digits,
         * where '+' needs more than four digits and '-' needs at least four and a non-zero value.
         */
        fun year(): Long? {
            val sign = text.getOrNull(position)
            if (sign != '+' && sign != '-') return digits(4)?.toLong()
            position++
            val start = position
            var value = 0L
            while (position < text.length && position - start < MAX_YEAR_DIGITS && text[position] in '0'..'9') {
                value = value * 10 + (text[position] - '0')
                position++
            }
            val count = position - start
            return when {
                sign == '+' && count > 4 -> value
                sign == '-' && count >= 4 && value != 0L -> -value
                else -> null
            }
        }

        /** Optional '.' followed by zero to nine digits, as nanoseconds. */
        fun fraction(): Int? {
            if (!char('.')) return 0
            var value = 0
            var count = 0
            while (position < text.length && count < MAX_FRACTION_DIGITS && text[position] in '0'..'9') {
                value = value * 10 + (text[position] - '0')
                position++
                count++
            }
            repeat(MAX_FRACTION_DIGITS - count) { value *= 10 }
            return value
        }
    }
}
