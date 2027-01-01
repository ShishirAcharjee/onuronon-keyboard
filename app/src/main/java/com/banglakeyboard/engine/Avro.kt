package com.banglakeyboard.engine

import java.io.InputStream

/** Avro Phonetic: a fixed, case-sensitive mapping from English letters to Bangla. */
class Avro(input: InputStream) {
    private class Condition(val suffix: Boolean, val negative: Boolean, val scope: Char, val value: String)
    private class Rule(val output: String, val conditions: List<Condition>)
    private class Pattern(val find: String, val output: String, val rules: List<Rule>)

    /** Grouped by first letter, in file order (longest first within a letter). */
    private val patterns: Map<Char, List<Pattern>> = input.bufferedReader().useLines { lines ->
        lines.filter { it.isNotEmpty() && it[0] != '#' }.map { line ->
            val f = line.split('\t')
            Pattern(f[0], f[1], f.drop(2).map { r ->
                val eq = r.indexOf('=')
                Rule(r.substring(0, eq), r.substring(eq + 1).split(',').map(::condition))
            })
        }.toList().groupBy { it.find[0] }
    }

    private fun condition(s: String): Condition {
        val neg = s[1] == '!'
        val at = if (neg) 2 else 1
        return Condition(s[0] == 'S', neg, s[at], s.substring(at + 1))
    }

    fun convert(text: String): String {
        // TH is ৎ, quicker to type than Avro's t``.
        val s = buildString { for (c in text.replace("TH", "t``")) append(if (c.lowercaseChar() in CASE_SENSITIVE) c else c.lowercaseChar()) }
        val out = StringBuilder()
        var i = 0
        while (i < s.length) {
            val p = patterns[s[i]]?.firstOrNull { s.startsWith(it.find, i) }
            if (p == null) { out.append(s[i++]); continue }
            val end = i + p.find.length
            out.append(p.rules.firstOrNull { r -> r.conditions.all { holds(it, s, i, end) } }?.output ?: p.output)
            i = end
        }
        return out.toString()
    }

    private fun holds(c: Condition, s: String, start: Int, end: Int): Boolean {
        val near = s.getOrNull(if (c.suffix) end else start - 1)
        val yes = when (c.scope) {
            'p' -> near == null || !(isVowel(near) || isConsonant(near))
            'v' -> near != null && isVowel(near)
            'c' -> near != null && isConsonant(near)
            else -> {
                val from = if (c.suffix) end else start - c.value.length
                // Strictly before the end of the text, as in the original Avro code.
                from >= 0 && from + c.value.length < s.length && s.startsWith(c.value, from)
            }
        }
        return yes != c.negative
    }

    private companion object {
        const val CASE_SENSITIVE = "oiudgjnrstyz"
        fun isVowel(c: Char) = c.lowercaseChar() in "aeiou"
        fun isConsonant(c: Char) = c.lowercaseChar() in "bcdfghjklmnpqrstvwxyz"
    }
}
