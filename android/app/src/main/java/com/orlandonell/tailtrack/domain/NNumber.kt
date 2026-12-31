package com.orlandonell.tailtrack.domain

/**
 * Deterministic mapping between US registration numbers (N-numbers) and ICAO
 * 24-bit Mode S addresses. The FAA assigns the US block A00001–ADF7C7
 * sequentially over the ordered space of valid N-numbers, so the transponder
 * hex code of a US aircraft can be computed offline from its tail number.
 *
 * Letters I and O are never used in N-numbers. Letters may only appear as the
 * final one or two characters, and a 5-character body allows any single
 * trailing character.
 */
object NNumber {
    private val charset = "ABCDEFGHJKLMNPQRSTUVWXYZ".toList() // 24 letters, no I/O
    private val allChars = "ABCDEFGHJKLMNPQRSTUVWXYZ0123456789".toList()

    // Sizes of the allocation buckets.
    private const val SUFFIX_SIZE = 601
    private const val BUCKET4 = 35
    private const val BUCKET3 = 951
    private const val BUCKET2 = 10111
    private const val BUCKET1 = 101711
    private const val US_BLOCK_LAST = 0xDF7C7 // offset of ADF7C7 (N99999)

    private val validPattern = Regex("^N[1-9]([0-9]{0,4}|[0-9]{0,3}[A-HJ-NP-Z]|[0-9]{0,2}[A-HJ-NP-Z]{2})$")

    /**
     * Normalizes input like "n1234c " or "1234C" to "N1234C". The N prefix is
     * only added when the result is a valid US N-number, so non-US
     * registrations pass through untouched.
     */
    fun normalize(raw: String): String {
        val s = raw.trim().uppercase()
        if (s.isEmpty() || s.startsWith("N")) return s
        val candidate = "N$s"
        return if (validPattern.matches(candidate)) candidate else ForeignRegistration.hyphenated(s)
    }

    fun isValid(tailNumber: String): Boolean = validPattern.matches(normalize(tailNumber))

    /** N-number → ICAO hex (lowercase, e.g. "a061be" for N1234C). Null for non-US registrations. */
    fun icaoHex(tailNumber: String): String? {
        val tail = normalize(tailNumber)
        if (!isValid(tail)) return null
        val body = tail.drop(1).toList()
        var count = 1
        for ((i, c) in body.withIndex()) {
            if (i == 4) {
                val idx = allChars.indexOf(c)
                if (idx < 0) return null
                count += idx + 1
            } else if (c in charset) {
                val off = suffixOffset(body.drop(i)) ?: return null
                count += off
                break
            } else {
                val d = c.digitToIntOrNull() ?: return null
                when (i) {
                    0 -> count += (d - 1) * BUCKET1
                    1 -> count += d * BUCKET2 + SUFFIX_SIZE
                    2 -> count += d * BUCKET3 + SUFFIX_SIZE
                    3 -> count += d * BUCKET4 + SUFFIX_SIZE
                    else -> return null
                }
            }
        }
        return "a" + count.toString(16).padStart(5, '0')
    }

    /** ICAO hex → N-number for addresses inside the US block, else null. */
    fun tailNumber(forICAOHex: String): String? {
        val h = forICAOHex.trim().lowercase()
        if (h.length != 6 || !h.startsWith("a")) return null
        val value = h.drop(1).toIntOrNull(16) ?: return null
        if (value < 1 || value > US_BLOCK_LAST) return null
        var i = value - 1
        var out = "N"

        val d1 = i / BUCKET1 + 1
        if (d1 > 9) return null
        out += d1
        i %= BUCKET1
        if (i < SUFFIX_SIZE) return out + suffix(i)

        i -= SUFFIX_SIZE
        out += i / BUCKET2
        i %= BUCKET2
        if (i < SUFFIX_SIZE) return out + suffix(i)

        i -= SUFFIX_SIZE
        out += i / BUCKET3
        i %= BUCKET3
        if (i < SUFFIX_SIZE) return out + suffix(i)

        i -= SUFFIX_SIZE
        out += i / BUCKET4
        i %= BUCKET4
        if (i == 0) return out
        return out + allChars[i - 1]
    }

    private fun suffix(offset: Int): String {
        if (offset <= 0) return ""
        val i0 = (offset - 1) / (charset.size + 1)
        val rem = (offset - 1) % (charset.size + 1)
        val c0 = charset[i0].toString()
        return if (rem == 0) c0 else c0 + charset[rem - 1]
    }

    private fun suffixOffset(s: List<Char>): Int? {
        if (s.isEmpty()) return 0
        if (s.size > 2) return null
        val i0 = charset.indexOf(s[0])
        if (i0 < 0) return null
        var count = (charset.size + 1) * i0 + 1
        if (s.size == 2) {
            val i1 = charset.indexOf(s[1])
            if (i1 < 0) return null
            count += i1 + 1
        }
        return count
    }
}
