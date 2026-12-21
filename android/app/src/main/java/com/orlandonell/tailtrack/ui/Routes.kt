package com.orlandonell.tailtrack.ui

object Routes {
    const val FLY = "fly"
    const val LOGBOOK = "logbook"
    const val AIRCRAFT = "aircraft"
    const val PROFILE = "profile"
    const val SETTINGS = "settings"
    const val PAYWALL = "paywall"
    const val CUSTOMIZE = "customize"
    const val LEGAL = "legal"
    const val LEGAL_DOC = "legal/{doc}"
    const val RECEIVERS = "receivers"
    const val FLIGHT = "flight/{id}"
    const val ADD_PAST = "addPast"
    const val SCAN = "scan"
    const val STATS = "stats"
    const val PASSPORT = "passport"
    const val WRAPPED = "wrapped"
    const val ACHIEVEMENTS = "achievements"
    const val TRAINING = "training"
    const val AIRCRAFT_EDIT = "aircraftEdit/{id}"
    const val CLUB_ADD = "clubAdd"
    const val AIRCRAFT_HISTORY = "aircraftHistory/{id}"
    const val PROFILE_EDIT = "profileEdit"
    const val SETUP = "setup"
    const val LIVE_MAP = "liveMap"

    fun flight(id: String) = "flight/$id"
    fun legalDoc(doc: String) = "legal/$doc"
    fun aircraftEdit(id: String) = "aircraftEdit/$id"
    fun aircraftHistory(id: String) = "aircraftHistory/$id"

    val topLevel = setOf(FLY, LOGBOOK, AIRCRAFT, PROFILE, SETTINGS)
}
