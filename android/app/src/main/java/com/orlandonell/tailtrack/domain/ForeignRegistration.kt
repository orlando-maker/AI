package com.orlandonell.tailtrack.domain

/**
 * Registrations from TailTrack's neighbors: Canada, Mexico, Central America,
 * the Caribbean and Bermuda. (Guam, the Northern Marianas, Puerto Rico and the
 * US Virgin Islands are on the US register, so they're plain N-numbers.)
 */
object ForeignRegistration {
    private val rules: List<Pair<Regex, Int>> = listOf(
        Regex("^C[FGI][A-Z]{3}$") to 1,   // Canada: C-FABC, C-GABC, C-IABC
        Regex("^X[ABC][A-Z]{3}$") to 2,   // Mexico: XA-, XB-, XC-
        Regex("^V[PQ][A-Z]{3}$") to 2,    // British territories: Cayman, Bermuda, Turks & Caicos
        // Bahamas, Jamaica, Trinidad, Barbados, Guyana, Antigua, Belize, St Kitts, Grenada, St Lucia,
        // Dominica, St Vincent, Haiti, Aruba, Curaçao/St Maarten, Suriname, Panama, Costa Rica,
        // Nicaragua, Guatemala, El Salvador, Honduras
        Regex("^(C6|6Y|9Y|8P|8R|V2|V3|V4|J3|J6|J7|J8|HH|P4|PJ|PZ|HP|TI|YN|TG|YS|HR)[A-Z]{3}$") to 2,
    )

    /**
     * Adds the hyphen people often skip when typing: "CFABC" → "C-FABC",
     * "XAABC" → "XA-ABC". Anything else passes through unchanged.
     */
    fun hyphenated(registration: String): String {
        for ((pattern, prefixLength) in rules) {
            if (pattern.matches(registration)) {
                return registration.substring(0, prefixLength) + "-" + registration.substring(prefixLength)
            }
        }
        return registration
    }

    /**
     * Canada's C-F and C-G blocks follow a regular pattern worked out by the
     * open-source tar1090 project. Only used for looking up past flights,
     * never to steer live tracking.
     */
    fun canadianHex(registration: String): String? {
        val reg = registration.uppercase()
        val start = when {
            reg.startsWith("C-F") -> 0xC00001
            reg.startsWith("C-G") -> 0xC044A9
            else -> return null
        }
        val letters = reg.drop(3)
        if (letters.length != 3 || !letters.all { it in 'A'..'Z' }) return null
        val v = letters.map { it - 'A' }
        return (start + v[0] * 676 + v[1] * 26 + v[2]).toString(16).padStart(6, '0')
    }
}
