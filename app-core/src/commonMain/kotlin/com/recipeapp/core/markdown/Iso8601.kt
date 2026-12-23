package com.recipeapp.core.markdown

/** UTC timestamps as `2026-12-01T18:30:00Z`, with `.123` only when the milliseconds are non-zero. */
internal object Iso8601 {
    fun format(epochMillis: Long): String {
        val days = (epochMillis).floorDiv(86_400_000L)
        val msOfDay = (epochMillis).mod(86_400_000L)
        val (y, m, d) = civilFromDays(days)
        val h = msOfDay / 3_600_000
        val min = msOfDay / 60_000 % 60
        val s = msOfDay / 1000 % 60
        val ms = msOfDay % 1000
        val frac = if (ms == 0L) "" else "." + ms.toString().padStart(3, '0')
        return "${p(y, 4)}-${p(m, 2)}-${p(d, 2)}T${p(h, 2)}:${p(min, 2)}:${p(s, 2)}$frac" + "Z"
    }

    private val pattern = Regex("""^(\d{4})-(\d{2})-(\d{2})(?:[T ](\d{2}):(\d{2})(?::(\d{2})(?:\.(\d{1,3}))?)?Z?)?$""")

    /** Accepts a bare date (midnight UTC) too. Null when [text] is not a date. */
    fun parse(text: String): Long? {
        val g = pattern.matchEntire(text.trim())?.groupValues ?: return null
        fun n(i: Int) = g[i].takeIf { it.isNotEmpty() }?.toLong() ?: 0L
        val month = n(2)
        val day = n(3)
        if (month !in 1..12 || day !in 1..31 || n(4) > 23 || n(5) > 59 || n(6) > 59) return null
        val ms = g[7].padEnd(3, '0').takeIf { g[7].isNotEmpty() }?.toLong() ?: 0L
        return daysFromCivil(n(1), month, day) * 86_400_000L + n(4) * 3_600_000 + n(5) * 60_000 + n(6) * 1000 + ms
    }

    private fun p(v: Long, w: Int) = v.toString().padStart(w, '0')

    // Howard Hinnant's civil-calendar algorithms.
    private fun daysFromCivil(y0: Long, m: Long, d: Long): Long {
        val y = if (m <= 2) y0 - 1 else y0
        val era = (y).floorDiv(400L)
        val yoe = y - era * 400
        val doy = (153 * (if (m > 2) m - 3 else m + 9) + 2) / 5 + d - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146097 + doe - 719468
    }

    private fun civilFromDays(z0: Long): Triple<Long, Long, Long> {
        val z = z0 + 719468
        val era = (z).floorDiv(146097L)
        val doe = z - era * 146097
        val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val d = doy - (153 * mp + 2) / 5 + 1
        val m = if (mp < 10) mp + 3 else mp - 9
        return Triple(yoe + era * 400 + (if (m <= 2) 1 else 0), m, d)
    }
}
