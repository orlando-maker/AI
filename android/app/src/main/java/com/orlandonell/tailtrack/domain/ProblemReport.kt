package com.orlandonell.tailtrack.domain

/** Builds the "Report a Problem" email text. Pure, so it can be unit tested. */
data class ProblemReport(
    val deviceModel: String,
    val androidVersion: String,
    val appVersion: String,
    val appBuild: String,
    val language: String,
    val isPro: Boolean,
    /** The flight tracked right now, e.g. "N152TT · KSQL → KPAO (En route)". */
    val trackedFlight: String? = null,
) {
    companion object { const val RECIPIENT = "cs@orlandonell.com"; const val LOG_FILE_NAME = "tailtrack-log.txt" }

    val subject: String get() = "TailTrack bug report – v$appVersion ($appBuild)"

    val details: String
        get() = buildList {
            add("Device: $deviceModel")
            add("Android: $androidVersion")
            add("App: $appVersion ($appBuild)")
            add("Language: $language")
            add("TailTrack Pro: ${if (isPro) "active" else "not active"}")
            trackedFlight?.let { add("Tracking: $it") }
        }.joinToString("\n")

    /** The email body: the prompts first, then the details. */
    val body: String
        get() = "What went wrong?\n\n\n\nWhat did you expect to happen?\n\n\n\n——— Details (added automatically) ———\n$details"

    /** Everything in one block, for the clipboard and share-sheet fallbacks. */
    fun plainText(log: String?): String =
        "To: $RECIPIENT\nSubject: $subject\n\nWhat went wrong?\n\n\n\n$details" + (log?.let { "\n\n——— Recent log ———\n$it" } ?: "")
}
