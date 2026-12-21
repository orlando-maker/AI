package com.orlandonell.tailtrack.domain

import com.orlandonell.tailtrack.model.Airport
import java.util.Calendar

/** One logbook line read from a scanned page, editable before import. */
data class ScannedEntry(
    val id: String = java.util.UUID.randomUUID().toString(),
    val include: Boolean = true,
    val date: Long,
    val tailNumber: String,
    val fromIdent: String,
    val toIdent: String,
    val hours: Double,
)

/** Turns OCR'd logbook rows into entries. Pure, so it can be unit tested without a camera. */
object LogbookScanParser {
    // Year optional: many logbooks write "9/2" and put the year once at the top of the column.
    // Slash or dash only, so an hours value like "1.3" never reads as a date.
    private val dateRegex = Regex("\\b(\\d{1,2})[/\\-](\\d{1,2})(?:[/\\-](\\d{2,4}))?\\b")
    private val yearRegex = Regex("\\b(20\\d{2})\\b")
    private val hoursRegex = Regex("\\b(\\d{1,2}\\.\\d)\\b")

    fun parse(rows: List<String>, lookup: (String) -> Airport?, now: Long = System.currentTimeMillis()): List<ScannedEntry> {
        var pageYear: Int? = null
        val out = ArrayList<ScannedEntry>()
        for (row in rows) {
            val line = row.uppercase()
            if (yearRegex.find(line) != null && dateRegex.find(line) == null) {
                pageYear = yearRegex.find(line)!!.groupValues[1].toInt(); continue
            }
            val dm = dateRegex.find(line) ?: continue
            val date = date(dm, pageYear, now) ?: continue
            val tokens = line.split(Regex("[^A-Z0-9]+")).filter { it.isNotEmpty() }
            // A bare number like "25" is a date fragment or an hours column, never a tail number.
            val tail = tokens.firstOrNull { NNumber.isValid(it) && it.length >= 2 && it.any { ch -> ch.isLetter() } } ?: ""
            val idents = ArrayList<String>()
            for (t in tokens) {
                if (t.length in 3..4 && t != tail && lookup(t) != null && t !in idents) idents += t
                if (idents.size == 2) break
            }
            val hours = hoursRegex.findAll(line).lastOrNull()?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0
            val signals = (if (tail.isEmpty()) 0 else 1) + (if (idents.isEmpty()) 0 else 1) + (if (hours > 0) 1 else 0)
            if (signals < 1) continue
            out += ScannedEntry(date = date, tailNumber = tail, fromIdent = idents.firstOrNull() ?: "",
                toIdent = idents.getOrNull(1) ?: "", hours = hours)
        }
        return out
    }

    private fun date(m: MatchResult, fallbackYear: Int?, now: Long): Long? {
        val month = m.groupValues[1].toIntOrNull() ?: return null
        val day = m.groupValues[2].toIntOrNull() ?: return null
        if (month !in 1..12 || day !in 1..31) return null
        fun at(year: Int) = Calendar.getInstance().apply { clear(); set(year, month - 1, day, 12, 0, 0) }.timeInMillis
        m.groupValues[3].toIntOrNull()?.let { y0 ->
            val y = if (y0 < 100) y0 + 2000 else y0
            if (y !in 1990..2100) return null
            return at(y)
        }
        val thisYear = Calendar.getInstance().apply { timeInMillis = now }.get(Calendar.YEAR)
        val year = fallbackYear ?: thisYear
        val dated = at(year)
        return if (fallbackYear == null && dated > now) at(year - 1) else dated
    }
}
