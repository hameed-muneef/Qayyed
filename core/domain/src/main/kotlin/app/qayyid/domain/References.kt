package app.qayyid.domain

import java.math.BigInteger

/**
 * The order two ledger references are read in.
 *
 * The app writes a reference as one letter, a dash and six zero-padded digits: D-000001 for a debt, P-000002 for a
 * payment, R-000003 for a cancellation (LedgerRepository.reference). A row that arrived from another phone carries that
 * phone's own reference from its own counter, and a hand-edited file can carry anything at all.
 *
 * Three cases, in this order:
 * 1. Both strings are plain integers ("9", "10"): compared as numbers, so 10 comes after 9.
 * 2. Both end in digits after their last dash ("D-000009", "D-000010"): the part before the dash is compared as text
 *    first, then the digits as numbers. So two references with different prefixes are never ordered by their number:
 *    D-000005 and P-000005 are ordered by D and P.
 * 3. Anything else is compared as text.
 *
 * For a reference the app itself wrote, case 2 is the same order as plain text would give, because the digits are
 * padded to six. The two part company only above a million rows of one kind, where a seven-digit number sorts before a
 * six-digit one as text; case 2 is what keeps that right.
 */
object References {
    /** For use as a tie-break: [compare] as a [Comparator]. */
    val order: Comparator<String> = Comparator { a, b -> compare(a, b) }

    fun compare(a: String, b: String): Int {
        if (a == b) return 0
        val na = a.toLongOrNull()
        val nb = b.toLongOrNull()
        if (na != null && nb != null) return na.compareTo(nb)
        val pa = parts(a)
        val pb = parts(b)
        if (pa != null && pb != null) {
            val byPrefix = pa.first.compareTo(pb.first)
            if (byPrefix != 0) return byPrefix
            return BigInteger(pa.second).compareTo(BigInteger(pb.second))
        }
        return a.compareTo(b)
    }

    /** Prefix and digit tail of a prefixed reference, or null when there is no dash or the tail is not all digits. */
    private fun parts(s: String): Pair<String, String>? {
        val dash = s.lastIndexOf('-')
        if (dash < 0 || dash == s.length - 1) return null
        val tail = s.substring(dash + 1)
        if (!tail.all { it in '0'..'9' }) return null
        return s.substring(0, dash) to tail
    }
}
