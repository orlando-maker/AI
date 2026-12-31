package com.orlandonell.tailtrack.data

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * A small rolling diagnostic log for "Report a Problem": the last 200 lines, kept in memory and in a file in the
 * cache folder (so a problem that crashed the app is still there on relaunch). Lines hold a time, a category and a
 * short event, never names, coordinates, tail numbers, photos or logbook entries. It leaves the phone only if the
 * user sends a problem report, and is wiped by "Erase all TailTrack data".
 */
object AppLog {
    const val MAX_LINES = 200
    private val lines = ArrayDeque<String>()
    private var file: File? = null
    private var unsaved = 0
    private val clock = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }

    @Synchronized fun init(context: Context) {
        val f = File(context.cacheDir, "app-log.txt")
        file = f
        if (lines.isEmpty() && f.exists()) runCatching { f.readLines().takeLast(MAX_LINES).forEach { lines.addLast(it) } }
    }

    @Synchronized fun log(category: String, message: String) {
        lines.addLast("${clock.format(Date())} $category: ${message.replace('\n', ' ')}")
        while (lines.size > MAX_LINES) lines.removeFirst()
        unsaved++
        if (unsaved >= 10 || message.contains("error", true) || message.contains("failed", true)) flush()
    }

    /** The last ~200 lines, oldest first. */
    @Synchronized fun recentText(): String = if (lines.isEmpty()) "(no log lines yet)" else lines.joinToString("\n")

    @Synchronized fun flush() {
        unsaved = 0
        runCatching { file?.writeText(lines.joinToString("\n")) }
    }

    @Synchronized fun clear() {
        lines.clear(); unsaved = 0
        runCatching { file?.delete() }
    }
}
