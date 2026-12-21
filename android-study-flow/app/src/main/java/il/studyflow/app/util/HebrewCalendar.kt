package il.studyflow.app.util

import java.time.LocalDate

/**
 * ממיר תאריך לועזי ↔ עברי 100% אופליין לפי אלגוריתם הלוח העברי המקובל (מולד, דחיות, עיבור וחסר/כסדרה/שלם).
 * אינו דורש אינטרנט או ספריות חיצוניות.
 */
object HebrewCalendar {

    private const val HEBREW_EPOCH_RD = -1373427L // א' בתשרי שנה א'
    private const val UNIX_EPOCH_RD = 719163L     // 1970-01-01

    data class HebrewDate(
        val year: Int,
        val month: Int, // 1=ניסן .. 6=אלול, 7=תשרי .. 12=אדר/אדר א', 13=אדר ב'
        val day: Int
    ) {
        val monthName: String
            get() = when (month) {
                1 -> "ניסן"
                2 -> "אייר"
                3 -> "סיוון"
                4 -> "תמוז"
                5 -> "אב"
                6 -> "אלול"
                7 -> "תשרי"
                8 -> "חשוון"
                9 -> "כסלו"
                10 -> "טבת"
                11 -> "שבט"
                12 -> if (isLeapYear(year)) "אדר א׳" else "אדר"
                13 -> "אדר ב׳"
                else -> ""
            }

        fun formatHebrew(includeYear: Boolean = true): String {
            val dayStr = formatGematria(day)
            return if (includeYear) {
                val yearShort = year % 1000
                "$dayStr ב$monthName ${formatGematria(yearShort)}"
            } else {
                "$dayStr ב$monthName"
            }
        }
    }

    fun fromLocalDate(date: LocalDate): HebrewDate = fromEpochDay(date.toEpochDay())

    fun fromEpochDay(epochDay: Long): HebrewDate = fromRd(epochDay + UNIX_EPOCH_RD)

    fun toLocalDate(date: HebrewDate): LocalDate = LocalDate.ofEpochDay(toRd(date.year, date.month, date.day) - UNIX_EPOCH_RD)

    fun isLeapYear(year: Int): Boolean = ((7 * year + 1) % 19) < 7

    fun monthsInYear(year: Int): Int = if (isLeapYear(year)) 13 else 12

    fun monthDays(year: Int, month: Int): Int {
        if (month == 2 || month == 4 || month == 6 || month == 10 || month == 13) return 29
        if (month == 12 && !isLeapYear(year)) return 29
        val daysInYear = yearDays(year)
        if (month == 8 && (daysInYear % 10 != 5)) return 29
        if (month == 9 && (daysInYear % 10 == 3)) return 29
        return 30
    }

    private fun yearDays(year: Int): Int =
        (toRd(year + 1, 7, 1) - toRd(year, 7, 1)).toInt()

    private fun delay1(year: Int): Long {
        val months = ((235L * year) - 234L) / 19L
        val parts = 12084L + 13753L * months
        var day = months * 29L + parts / 25920L
        if ((3L * (day + 1L)) % 7L < 3L) {
            day += 1L
        }
        return day
    }

    private fun delay2(year: Int): Long {
        val last = delay1(year - 1)
        val present = delay1(year)
        val next = delay1(year + 1)
        if (next - present == 356L) return 2L
        if (present - last == 382L) return 1L
        return 0L
    }

    private fun toRd(year: Int, month: Int, day: Int): Long {
        var elapsed = delay1(year) + delay2(year)
        if (month < 7) {
            for (m in 7..monthsInYear(year)) {
                elapsed += monthDays(year, m)
            }
            for (m in 1 until month) {
                elapsed += monthDays(year, m)
            }
        } else {
            for (m in 7 until month) {
                elapsed += monthDays(year, m)
            }
        }
        return HEBREW_EPOCH_RD + elapsed + day - 1L
    }

    private fun fromRd(rd: Long): HebrewDate {
        val approx = (((rd - HEBREW_EPOCH_RD) * 98496L) / 35975351L).toInt()
        var year = approx - 1
        while (toRd(year + 1, 7, 1) <= rd) {
            year += 1
        }
        var month = if (rd < toRd(year, 1, 1)) 7 else 1
        while (rd > toRd(year, month, monthDays(year, month))) {
            month += 1
        }
        val day = (rd - toRd(year, month, 1) + 1L).toInt()
        return HebrewDate(year, month, day)
    }

    /**
     * המרת מספר לגימטריה עברית תקינה (כולל ט״ו וט״ז, גרש וגרשיים).
     */
    fun formatGematria(number: Int): String {
        if (number <= 0) return ""
        var n = number
        val sb = StringBuilder()

        val hundreds = arrayOf("", "ק", "ר", "ש", "ת")
        while (n >= 400) {
            sb.append("ת")
            n -= 400
        }
        if (n >= 100) {
            sb.append(hundreds[n / 100])
            n %= 100
        }
        when (n) {
            15 -> sb.append("טו")
            16 -> sb.append("טז")
            else -> {
                val tens = arrayOf("", "י", "כ", "ל", "מ", "נ", "ס", "ע", "פ", "צ")
                val ones = arrayOf("", "א", "ב", "ג", "ד", "ה", "ו", "ז", "ח", "ט")
                if (n >= 10) {
                    sb.append(tens[n / 10])
                    n %= 10
                }
                if (n > 0) {
                    sb.append(ones[n])
                }
            }
        }

        val raw = sb.toString()
        return when (raw.length) {
            0 -> ""
            1 -> "$raw׳"
            else -> "${raw.dropLast(1)}״${raw.last()}"
        }
    }
}
