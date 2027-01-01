package com.banglakeyboard.engine

import java.io.InputStream
import java.nio.ByteBuffer
import kotlin.math.ln

/**
 * English words in alphabetical order, with their frequency and the words that usually follow.
 * Finds what was meant from unfinished and misspelled letters. Not thread-safe.
 */
class EnglishWords(words: InputStream, next: InputStream) {
    private val text: ByteArray
    private val start: IntArray
    private val cost: ByteArray
    private val lmId: IntArray                 // position in the follower model, or -1
    private val ofLm: IntArray
    private val grams = NGrams(next)
    private val count: Int

    init {
        val b = ByteBuffer.wrap(words.use { it.readBytes() })
        count = b.int; text = ByteArray(b.int); b.get(text)
        start = IntArray(count + 1); var w = 0
        for (i in text.indices) if (text[i] == '\n'.code.toByte()) start[++w] = i + 1
        cost = ByteArray(count).also { b.get(it) }
        lmId = IntArray(count); ofLm = IntArray(grams.sentenceStart); var n = 0
        for (i in 0 until count) if (b.get().toInt() != 0) { lmId[i] = n; ofLm[n++] = i } else lmId[i] = -1
    }

    private fun length(w: Int) = start[w + 1] - start[w] - 1
    private fun raw(w: Int) = String(text, start[w], length(w), Charsets.US_ASCII)
    /** The letter of word [w] at [i] in lower case; 0 past its end. */
    private fun at(w: Int, i: Int): Int { val p = start[w] + i; return if (p >= start[w + 1] - 1) 0 else text[p].toInt() or (if (text[p] in 65..90) 32 else 0) }

    /** Every word, and the ones people really use. Looking through the second first is quicker and keeps odd words away. */
    private val all = IntArray(count) { it }
    private val common = all.filter { cost[it].u() / 12f < COMMON }.toIntArray()
    private var view = all

    /** The first place in [lo, hi) of the current view whose word has a letter above [c] at [i]. */
    private fun after(lo: Int, hi: Int, i: Int, c: Int): Int {
        var a = lo; var b = hi
        while (a < b) { val m = (a + b) ushr 1; if (at(view[m], i) <= c) a = m + 1 else b = m }
        return a
    }

    private fun id(word: String): Int {
        view = all
        var lo = 0; var hi = count
        for (i in word.indices) {
            val c = word[i].lowercaseChar().code
            lo = after(lo, hi, i, c - 1); hi = after(lo, hi, i, c)
            if (lo >= hi) return -1
        }
        return if (at(lo, word.length) == 0) lo else -1
    }

    fun isWord(word: String) = id(word) >= 0

    private fun lm(word: String?): Int = if (word == null) grams.sentenceStart else id(word).let { if (it < 0) -1 else lmId[it] }

    private fun contextCost(w: Int, a: Int, b: Int): Float {
        val uni = Math.exp(-cost[w].u() / 12.0)
        val l = lmId[w]
        val p = if (l < 0) 0.3 * uni else 0.3 * uni + 0.3 * grams.pair(b, l) + 0.4 * grams.triple(a, b, l)
        return -ln(p).toFloat()
    }

    // ---- finding words near what was typed

    private var typed = IntArray(0)
    private val slip = FloatArray(count)       // how far each found word is from the typed letters
    private val found = IntArray(count); private var foundCount = 0
    private val rows = Array(MAX + 8) { FloatArray(MAX + 1) }
    private val path = IntArray(MAX + 8)
    private var bound = 0f

    private fun swap(want: Int, got: Int): Float = when {
        want == got -> 0f
        want == APOSTROPHE -> 1f
        isVowel(want) && isVowel(got) -> 0.55f
        PAIRS[(want - 97) * 26 + got - 97] -> 0.55f
        NEAR[(want - 97) * 26 + got - 97] -> 0.75f
        else -> 1.05f
    }

    /** Words in [lo, hi) share their first [d] letters; rows[d] holds the cost of matching them to each length of the typed text. */
    private fun walk(lo: Int, hi: Int, d: Int, offered: Float) {
        val n = typed.size; val row = rows[d]
        var have = offered
        // All typed letters used: every word from here on is a way to finish.
        if (row[n] <= bound && row[n] < have - 1e-4f) {
            have = row[n]
            for (i in lo until hi) { val w = view[i]; if (slip[w] == NONE) found[foundCount++] = w; if (have < slip[w]) slip[w] = have }
            if (have == 0f) return
        }
        if (d >= MAX + 6) return
        var a = lo
        if (at(view[a], d) == 0) a = after(a, hi, d, 0)
        val to = rows[d + 1]
        while (a < hi) {
            val c = at(view[a], d); val b = after(a, hi, d, c)
            path[d] = c
            val before = if (d > 0) path[d - 1] else 0
            // A left-out letter costs less when it only doubles its neighbour; apostrophes are nearly free.
            val left = if (c == APOSTROPHE) 0.15f else if (c == before) 0.4f else if (isVowel(c)) 0.8f else 0.95f
            val first = if (d == 0) FIRST else 0f
            to[0] = row[0] + left + first
            var least = to[0]
            for (j in 1..n) {
                val t = typed[j - 1]
                var v = row[j - 1] + swap(c, t).let { if (it > 0f && j == 1) it + first else it }
                v = minOf(v, row[j] + left + if (j == 1) first else 0f)
                // An extra letter, cheaper when doubled.
                v = minOf(v, to[j - 1] + if (j > 1 && typed[j - 2] == t) 0.4f else 1f)
                if (j > 1 && d > 0 && t == before && typed[j - 2] == c && t != c) v = minOf(v, rows[d - 1][j - 2] + 0.6f)
                to[j] = v
                if (v < least) least = v
            }
            var swapped = NONE                 // perhaps the first of two swapped letters
            for (j in 0..n - 2) if (typed[j + 1] == c && row[j] + 0.6f < swapped) swapped = row[j] + 0.6f
            if (minOf(least, swapped) <= bound && minOf(least, swapped) < have) walk(a, b, d + 1, have)
            a = b
        }
    }

    private fun clear() { for (i in 0 until foundCount) slip[found[i]] = NONE; foundCount = 0 }

    private fun search(words: IntArray, limit: Float) {
        view = words; bound = limit
        for (j in 0..typed.size) rows[0][j] = if (j == 0) 0f else rows[0][j - 1] + if (j == 1) 1f + FIRST else 1f
        walk(0, words.size, 0, NONE)
    }

    init { slip.fill(NONE) }

    /** Likely meanings of [word], best first, given the words [before] it. The word itself is included when it is one. */
    fun suggest(word: String, before: List<String>, limit: Int, boost: Map<String, Int> = emptyMap()): List<String> {
        val low = word.lowercase()
        if (low.isEmpty() || low.length > MAX || low.any { it !in 'a'..'z' && it != '\'' }) return emptyList()
        typed = IntArray(low.length) { low[it].code }
        val n = low.length
        val most = when { n <= 2 -> 0.2f; n == 3 -> 0.8f; n == 4 -> 1.1f; n <= 6 -> 1.5f; n <= 8 -> 2f; else -> 2.6f }
        clear()
        search(common, minOf(most, 1.1f))
        if (most > 1.1f && foundCount < 3) search(common, most)
        search(all, 0f)                        // rare words spelled just so
        if (foundCount < 3) search(all, minOf(most, 2f))
        val a = if (before.size >= 2) lm(before[before.size - 2]) else if (before.size == 1) lm(null) else -1
        val b = lm(before.lastOrNull())
        val top = java.util.PriorityQueue<Pair<Float, Int>>(compareByDescending { it.first })
        for (i in 0 until foundCount) {
            val w = found[i]; val more = length(w) - n
            var s = slip[w] * SLIP + cost[w].u() / 12f * 0.55f
            if (top.size >= limit && s - 4f > top.peek()!!.first) continue     // context cannot save it
            s += (contextCost(w, a, b) - cost[w].u() / 12f) * 0.55f
            s += if (more <= 0) 0f else 0.9f + 0.16f * more
            if (cost[w].u() / 12f >= COMMON) s += 2.5f
            if (top.size < limit || s < top.peek()!!.first) { top.add(s to w); if (top.size > limit) top.poll() }
        }
        val out = top.sortedBy { it.first }.map { raw(it.second) }
        val mine = boost.entries.filter { it.value > 0 && it.key.length > n && it.key.startsWith(low, ignoreCase = true) }.sortedByDescending { it.value }.take(2).map { it.key }
        return (mine + out).distinctBy { it.lowercase() }.take(limit).map { dress(it, word) }
    }

    /** The word meant by [word] if that is beyond doubt: it is one, starts one, or is a long word slightly misspelled. */
    fun surely(word: String): String? {
        val w = suggest(word, listOf(), 1).firstOrNull() ?: return null
        val s = slip[id(w)]
        return w.takeIf { s < 0.01f || s <= 1.7f && word.length >= 8 && kotlin.math.abs(w.length - word.length) <= 2 }
    }

    /** Capitals as typed: Hello, HELLO. */
    private fun dress(w: String, like: String) = when {
        like.length > 1 && like.all { !it.isLowerCase() } -> w.uppercase()
        like[0].isUpperCase() -> w.replaceFirstChar(Char::uppercaseChar)
        else -> w
    }

    /** Words likely to come next, with their probability. */
    fun next(before: List<String>, emit: (String, Double) -> Unit) {
        val a = if (before.size >= 2) lm(before[before.size - 2]) else if (before.size == 1) lm(null) else -1
        val b = lm(before.lastOrNull())
        val seen = HashSet<Int>()
        fun add(l: Int) { if (l < ofLm.size && seen.add(l)) emit(raw(ofLm[l]), 0.35 * grams.pair(b, l) + 0.5 * grams.triple(a, b, l)) }
        grams.followers(a, b, ::add); grams.followers(b, ::add)
    }

    private companion object {
        const val MAX = 24
        const val NONE = 99f
        const val COMMON = 17.5f               // as -ln of its share of all words
        const val FIRST = 0.5f                 // the first letter is rarely wrong
        const val SLIP = 5f
        const val APOSTROPHE = 39
        fun isVowel(c: Int) = c == 97 || c == 101 || c == 105 || c == 111 || c == 117 || c == 121
        private fun table(fill: (BooleanArray) -> Unit) = BooleanArray(26 * 26 + 200).also(fill)
        private fun BooleanArray.link(a: Char, b: Char) { this[(a - 'a') * 26 + (b - 'a')] = true; this[(b - 'a') * 26 + (a - 'a')] = true }
        /** Letters that sound alike. */
        val PAIRS = table { t -> for (p in "cs ck kq sz gj fv pf td mn cx xs kx gh".split(' ')) t.link(p[0], p[1]) }
        /** Keys next to each other. */
        val NEAR = table { t ->
            for (r in listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")) for (i in 1 until r.length) t.link(r[i - 1], r[i])
            for ((u, d) in listOf("qwertyuiop" to "asdfghjkl", "asdfghjkl" to "zxcvbnm")) for (i in d.indices) { t.link(u[i], d[i]); if (i + 1 < u.length) t.link(u[i + 1], d[i]) }
        }
    }
}
