package com.orlandonell.tailtrack.domain

import java.text.DecimalFormat
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.math.roundToInt

/** Aviation-flavored display formatting. Times are epoch milliseconds. */
object Format {
    /** 5430 s → "1h 30m"; 95 s → "1m 35s" under an hour. */
    fun duration(seconds: Double): String {
        val total = seconds.roundToInt()
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return when {
            h > 0 -> "${h}h ${m}m"
            m > 0 -> "${m}m ${s}s"
            else -> "${s}s"
        }
    }

    /** Hours as a logbook decimal, e.g. "1.5 h". */
    fun logbookHours(seconds: Double): String = String.format(Locale.US, "%.1f h", seconds / 3600)

    private fun zone(): ZoneId = ZoneId.systemDefault()

    /** Always the phone's local time, for things people outside the cockpit read. */
    fun localTime(ms: Long): String =
        DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).format(Instant.ofEpochMilli(ms).atZone(zone()))

    private val zulu = DateTimeFormatter.ofPattern("HH:mm", Locale.US).withZone(ZoneOffset.UTC)

    /** The pilot's chosen clock: local "2:30 PM" or Zulu "14:30Z". */
    fun clockTime(ms: Long, useZulu: Boolean): String =
        if (useZulu) zulu.format(Instant.ofEpochMilli(ms)) + "Z" else localTime(ms)

    fun dayAndTime(ms: Long): String =
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
            .format(Instant.ofEpochMilli(ms).atZone(zone()))

    fun date(ms: Long): String =
        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).format(Instant.ofEpochMilli(ms).atZone(zone()))

    fun nm(value: Double): String =
        if (value >= 100) String.format(Locale.US, "%.0f nm", value) else String.format(Locale.US, "%.1f nm", value)

    fun knots(value: Double): String = String.format(Locale.US, "%.0f kt", value)

    fun feet(value: Double): String {
        val rounded = (Math.round(value / 25.0) * 25).toInt()
        return DecimalFormat("#,###").format(rounded) + " ft"
    }

    fun fpm(value: Double): String {
        val rounded = (Math.round(value / 25.0) * 25).toInt()
        return if (rounded > 0) "+$rounded fpm" else "$rounded fpm"
    }

    fun degrees(value: Double): String = String.format(Locale.US, "%03.0f°", value)

    /** "4s ago" / "2m 05s ago" style staleness label. */
    fun age(seconds: Double): String {
        val total = seconds.roundToInt()
        if (total < 60) return "${total}s ago"
        return String.format(Locale.US, "%dm %02ds ago", total / 60, total % 60)
    }
}
