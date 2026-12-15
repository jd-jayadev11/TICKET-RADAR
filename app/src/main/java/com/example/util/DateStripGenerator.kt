package com.example.util

import com.example.model.CalendarDatePill
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

object DateStripGenerator {

    private val EIGHT_DIGITS_REGEX = Regex("^\\d{8}$")

    fun todayDateCode(): String {
        val fmt = SimpleDateFormat("yyyyMMdd", Locale.US)
        return fmt.format(Date())
    }

    /**
     * Returns today's local calendar date mapped to UTC midnight epoch millis,
     * matching Material 3 DatePicker's UTC day-boundary representation.
     */
    fun todayUtcMidnightMillis(): Long {
        val local = Calendar.getInstance()
        val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(
                local.get(Calendar.YEAR),
                local.get(Calendar.MONTH),
                local.get(Calendar.DAY_OF_MONTH),
                0,
                0,
                0
            )
            set(Calendar.MILLISECOND, 0)
        }
        return utc.timeInMillis
    }

    /**
     * Converts Material 3 DatePicker UTC epoch millis to a canonical yyyyMMdd date code.
     */
    fun formatUtcMillisToDateCode(utcMillis: Long): String {
        val fmt = SimpleDateFormat("yyyyMMdd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return fmt.format(Date(utcMillis))
    }

    fun isValidDateCode(dateCode: String): Boolean {
        val clean = dateCode.trim()
        if (!EIGHT_DIGITS_REGEX.matches(clean)) return false
        return runCatching {
            val fmt = SimpleDateFormat("yyyyMMdd", Locale.US).apply { isLenient = false }
            fmt.parse(clean) != null
        }.getOrDefault(false)
    }

    fun isTodayOrFutureDateCode(
        dateCode: String,
        todayCode: String = todayDateCode()
    ): Boolean {
        val clean = dateCode.trim()
        return isValidDateCode(clean) && clean >= todayCode
    }

    fun pillForDateCode(
        dateCode: String,
        todayCode: String = todayDateCode()
    ): CalendarDatePill? {
        val clean = dateCode.trim()
        if (!EIGHT_DIGITS_REGEX.matches(clean)) return null
        val parsedDate = runCatching {
            val fmt = SimpleDateFormat("yyyyMMdd", Locale.US).apply { isLenient = false }
            fmt.parse(clean)
        }.getOrNull() ?: return null

        val dowFmt = SimpleDateFormat("EEE", Locale.US)
        val dayFmt = SimpleDateFormat("dd", Locale.US)
        val monFmt = SimpleDateFormat("MMM", Locale.US)

        return CalendarDatePill(
            dateCode = clean,
            dayOfWeek = dowFmt.format(parsedDate).uppercase(Locale.US),
            dayNumber = dayFmt.format(parsedDate),
            monthShort = monFmt.format(parsedDate).uppercase(Locale.US),
            isToday = clean == todayCode
        )
    }

    fun nextTenDays(): List<CalendarDatePill> {
        val calendar = Calendar.getInstance()
        val codeFmt = SimpleDateFormat("yyyyMMdd", Locale.US)
        val dowFmt = SimpleDateFormat("EEE", Locale.US)
        val dayFmt = SimpleDateFormat("dd", Locale.US)
        val monFmt = SimpleDateFormat("MMM", Locale.US)

        return List(10) { offset ->
            val date = calendar.time
            val pill = CalendarDatePill(
                dateCode = codeFmt.format(date),
                dayOfWeek = dowFmt.format(date).uppercase(Locale.US),
                dayNumber = dayFmt.format(date),
                monthShort = monFmt.format(date).uppercase(Locale.US),
                isToday = offset == 0
            )
            calendar.add(Calendar.DAY_OF_YEAR, 1)
            pill
        }
    }

    /**
     * Merges the default 10-day rolling strip with any custom/future user-picked dates
     * (e.g. 20270101), deduplicated by dateCode and sorted chronologically.
     */
    fun mergeWithCustomDates(
        basePills: List<CalendarDatePill>,
        selectedCodes: Set<String>,
        todayCode: String = todayDateCode()
    ): List<CalendarDatePill> {
        val byCode = LinkedHashMap<String, CalendarDatePill>(basePills.size + selectedCodes.size)
        for (pill in basePills) {
            byCode[pill.dateCode] = pill
        }
        for (code in selectedCodes) {
            val clean = code.trim()
            if (clean !in byCode) {
                val customPill = pillForDateCode(clean, todayCode)
                if (customPill != null) {
                    byCode[clean] = customPill
                }
            }
        }
        return byCode.values.sortedBy { it.dateCode }
    }

    fun currentLogTimestamp(): String {
        val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
        return fmt.format(Date())
    }
}
