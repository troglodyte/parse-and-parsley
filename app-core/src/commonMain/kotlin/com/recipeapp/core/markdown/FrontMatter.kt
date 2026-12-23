package com.recipeapp.core.markdown

/**
 * The fixed front-matter format: `key: value` lines between `---` lines. A value is a bare or
 * double-quoted string, or a list `[a, "b, c"]`. Not YAML; we read and write it by hand.
 */
internal object FrontMatter {
    fun scalar(s: String): String = if (needsQuotes(s, inList = false)) quote(s) else s

    fun list(items: List<String>): String = items.joinToString(", ", "[", "]") { if (needsQuotes(it, inList = true)) quote(it) else it }

    private fun needsQuotes(s: String, inList: Boolean): Boolean =
        s.isEmpty() || s != s.trim() || s[0] in "-!&*'%@`|>?{}" || s.endsWith(":") || ": " in s || " #" in s ||
            s.any { it in "[]\"\\\n\r\t" || (inList && it == ',') }

    private fun quote(s: String): String = buildString {
        append('"')
        for (c in s) when (c) {
            '"' -> append("\\\"")
            '\\' -> append("\\\\")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> append(c)
        }
        append('"')
    }

    fun write(fields: List<Pair<String, String>>): String =
        if (fields.isEmpty()) "" else "---\n" + fields.joinToString("") { "${it.first}: ${it.second}\n" } + "---\n"

    /** Raw (unparsed) values by key, and the body that follows. No closing `---` means there is no front matter. */
    fun split(text: String): Pair<Map<String, String>, String> {
        val lines = text.removePrefix("\uFEFF").lines()
        val start = lines.indexOfFirst { it.isNotBlank() }
        if (start < 0 || lines[start].trim() != "---") return emptyMap<String, String>() to text
        val end = (start + 1 until lines.size).firstOrNull { lines[it].trim() == "---" || lines[it].trim() == "..." }
            ?: return emptyMap<String, String>() to text
        val map = LinkedHashMap<String, String>()
        for (i in start + 1 until end) {
            val line = lines[i]
            val colon = line.indexOf(':')
            if (colon <= 0 || line[0] == '#') continue
            map[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
        }
        return map to lines.drop(end + 1).joinToString("\n")
    }

    fun parseScalar(raw: String): String = if (raw.startsWith("\"")) readQuoted(raw, 0).first else raw.trim()

    fun parseList(raw: String): List<String> {
        val t = raw.trim()
        if (t.isEmpty()) return emptyList()
        val inner = if (t.startsWith("[")) t.removePrefix("[").removeSuffix("]") else t
        val out = ArrayList<String>()
        var i = 0
        while (i < inner.length) {
            while (i < inner.length && inner[i] == ' ') i++
            if (i >= inner.length) break
            if (inner[i] == '"') {
                val (value, next) = readQuoted(inner, i)
                out += value
                i = next
                while (i < inner.length && inner[i] != ',') i++
            } else {
                val comma = inner.indexOf(',', i).let { if (it < 0) inner.length else it }
                inner.substring(i, comma).trim().takeIf { it.isNotEmpty() }?.let { out += it }
                i = comma
            }
            i++ // the comma
        }
        return out
    }

    /** Reads a quoted string starting at [from]; returns the value and the index after the closing quote. */
    private fun readQuoted(s: String, from: Int): Pair<String, Int> {
        val sb = StringBuilder()
        var i = from + 1
        while (i < s.length) {
            val c = s[i]
            when {
                c == '"' -> return sb.toString() to i + 1
                c == '\\' && i + 1 < s.length -> {
                    sb.append(
                        when (val e = s[i + 1]) {
                            'n' -> '\n'
                            'r' -> '\r'
                            't' -> '\t'
                            else -> e
                        },
                    )
                    i += 2
                    continue
                }
                else -> sb.append(c)
            }
            i++
        }
        return sb.toString() to s.length
    }
}
