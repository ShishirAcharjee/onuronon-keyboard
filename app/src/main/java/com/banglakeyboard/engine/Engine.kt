package com.banglakeyboard.engine

import java.io.InputStream
import kotlin.math.ln

/** One spelling for ড় ঢ় য়: a single character each, as the dictionary has them. */
fun canon(s: String) = if ('\u09bc' !in s) s else
    s.replace("\u09a1\u09bc", "\u09dc").replace("\u09a2\u09bc", "\u09dd").replace("\u09af\u09bc", "\u09df")

/**
 * Avro text for [typed] when it carries on a word already written. A vowel or ্য then attaches to
 * the last letter, as it would have in one go; other letters stand on their own.
 */
fun Avro.carryOn(base: String, typed: String): String {
    if (base.isEmpty() || typed.isEmpty()) return base + convert(typed)
    val first = typed[0].lowercaseChar()
    return base + when {
        isConsonant(base.last()) && (first in "aeiouzyw" || typed.startsWith("rri")) -> convert("k$typed").removePrefix("ক")
        !isConsonant(base.last()) && first in "yw" -> convert("a$typed").removePrefix("আ")
        else -> convert(typed)
    }
}

/** Everything the keyboard suggests, for every layout. Not thread-safe: use it from one thread. */
class Engine(open: (String) -> InputStream, val user: UserModel) {
    val avro = Avro(open("avro.txt"))
    private val lexicon = Lexicon(open("words.bin"))
    private val ngrams = NGrams(open("ngrams.bin"))
    private val decoder = BanglishDecoder(lexicon, Spelling(open("spelling.bin")))
    private val english = EnglishWords(open("english.bin"), open("english_next.bin"))

    private val loanwords = open("loanwords.txt").bufferedReader().readLines()
        .filter { it.isNotEmpty() && it[0] != '#' }.associate { val (en, bn) = it.split(' '); en to canon(bn) }

    private fun idOf(word: String?) = if (word == null) ngrams.sentenceStart else lexicon.id(word)

    /** -ln P(word | the words before it), blending general text with this person's habits. */
    private fun contextCost(id: Int, word: String, ctx: Context): Float {
        val uni = Math.exp(-lexicon.unigram(id).toDouble())
        val p = 0.25 * uni + 0.35 * ngrams.pair(ctx.b, id) + 0.4 * ngrams.triple(ctx.a, ctx.b, id) + userPart(word, ctx)
        return -ln(p).toFloat()
    }

    private fun userPart(word: String, ctx: Context): Double {
        val after = ctx.userAfter[word] ?: 0
        return 1.0 * after / (ctx.userTotal + 3.0) + 0.0004 * minOf(user.count(word), 20)
    }

    private inner class Context(beforeLast: String?, last: String?, hasTwo: Boolean) {
        val a = if (hasTwo) idOf(beforeLast) else -1
        val b = idOf(last)
        val userAfter = user.after(last)
        val userTotal = userAfter.values.sum()
    }

    private fun context(before: List<String>) =
        Context(before.getOrNull(before.size - 2), before.lastOrNull(), before.isNotEmpty())

    /**
     * Suggestions for English letters typed on the phonetic layout; the first is what space enters.
     * [before] holds the words of this sentence so far.
     */
    fun phonetic(typed: String, before: List<String>, limit: Int = 8, smart: Boolean = true): List<String> {
        val exact = avro.convert(typed)
        // Capitals inside a word and Avro's special keys are deliberate: give exactly what the chart says.
        val deliberate = typed.drop(1).any { it.isUpperCase() } || typed.any { it in "`,:^$" } ||
            typed.length == 1 && typed[0].isUpperCase()
        val ctx = context(before)
        val scores = HashMap<String, Float>()
        fun offer(w: String, cost: Float) { val old = scores[w]; if (old == null || cost < old) scores[w] = cost }

        val unfinished = HashSet<String>()
        for (m in decoder.decode(typed)) {
            val w = lexicon.word(m.id)
            if (!m.complete) unfinished.add(w)
            var cost = m.cost + CONTEXT * contextCost(m.id, w, ctx)
            if (typed.length <= 2) cost += (3 - typed.length) * LOOSE_SHORT   // one or two letters say too little to guess from
            if (!m.complete) cost += UNFINISHED
            offer(w, cost)
        }
        fun chart(w: String, bonus: Float): Boolean {
            val id = lexicon.id(w)
            if (id < 0) return false
            val cost = typed.length * 0.9f + CONTEXT * contextCost(id, w, ctx)
            scores[w] = minOf(scores[w] ?: cost, cost) - bonus
            return true
        }
        if (!chart(exact, AVRO_BONUS)) offer(exact, typed.length * UNKNOWN_PER_LETTER + UNKNOWN)
        // A final "o" is unwritten on the chart (valo = ভাল), but most people now write it: ভালো.
        if (typed.length > 2 && typed.last() == 'o' && exact.last() in 'ক'..'\u09df' && !isVowelSign(exact.last().code - 0x980))
            chart(exact + 'ো', AVRO_BONUS + WRITTEN_O)
        // Words that go on from exactly what is written so far.
        val at0 = lexicon.find(exact)
        if (at0 > 0) lexicon.completions(at0, 40) { id ->
            val w = lexicon.word(id)
            val whole = w in scores && w !in unfinished
            if (w != exact && !(smart && whole)) { offer(w, typed.length * 0.9f + CONTEXT * contextCost(id, w, ctx) - AVRO_BONUS + STARTS_SO + 0.25f * (w.length - exact.length)); if (!whole) unfinished.add(w) }
        }
        loanwords[typed.lowercase()]?.let { scores[it] = minOf(scores[it] ?: 99f, (scores.values.minOrNull() ?: 0f) - 0.1f) }
        for (w in user.choicesStartingWith(typed, 3)) offer(w, 9f)

        val ranked = scores.entries.sortedBy { it.value }.mapTo(ArrayList()) { it.key }
        // Exact typing: these are only offers, so simply best first.
        if (!smart) {
            val picked = user.choices(typed).entries.filter { it.value > 0 }.sortedByDescending { it.value }.map { it.key }
            return (picked + ranked).distinct().take(limit)
        }
        // Space must never enter a longer word than was typed; those are only offered.
        val whole = ranked.indexOfFirst { it !in unfinished }
        if (whole > 0) ranked.add(0, ranked.removeAt(whole))
        // What this person picked before for these same letters comes first.
        user.choices(typed).entries.filter { it.value > 0 }.sortedBy { it.value }.forEach {
            ranked.remove(it.key); ranked.add(0, it.key)
        }
        val at = ranked.indexOf(exact)
        if (deliberate && at != 0) { ranked.remove(exact); ranked.add(0, exact) }
        else if (at > 2) { ranked.removeAt(at); ranked.add(2, exact) }   // always within reach
        return ranked.take(limit)
    }

    /** Suggestions for Bangla typed letter by letter (Probhat, National, Bijoy). The first is the text itself. */
    fun bangla(typed: String, before: List<String>, limit: Int = 8): List<String> {
        val out = LinkedHashSet<String>()
        out.add(typed)
        val ctx = context(before)
        val node = lexicon.find(typed)
        if (node > 0) {
            val found = ArrayList<Pair<String, Float>>()
            lexicon.completions(node, 30) { id -> val w = lexicon.word(id); found.add(w to contextCost(id, w, ctx)) }
            found.sortBy { it.second }
            user.startingWith(typed, 2).forEach(out::add)
            found.take(limit).forEach { out.add(it.first) }
        } else user.startingWith(typed, 2).forEach(out::add)
        return out.take(limit)
    }

    /** Suggestions on the English layout. The first is the text itself. */
    fun english(typed: String, before: List<String>, limit: Int = 14): List<String> =
        (listOf(typed) + english.suggest(typed, before, limit, user.after(before.lastOrNull())) + user.startingWith(typed.lowercase(), 1)).distinct().take(limit + 1)

    /** English meant by letters typed on the phonetic layout, when they are clearly that. */
    fun englishMeant(typed: String): String? {
        if (typed.length < 5 || avro.convert(typed).let(::isWord) || typed.lowercase() in loanwords) return null
        return english.surely(typed)
    }

    fun nextEnglish(before: List<String>, limit: Int = 14): List<String> {
        val mine = user.after(before.lastOrNull()); val total = mine.values.sum()
        val scores = HashMap<String, Double>()
        english.next(before) { w, p -> scores[w] = p }
        for ((w, c) in mine) if (w.all { it.code < 0x250 }) scores[w] = (scores[w] ?: 0.0) + 1.0 * c / (total + 3.0)
        val last = before.takeLast(2).map { it.lowercase() }
        return scores.entries.filter { it.key.lowercase() !in last }.sortedByDescending { it.value }.take(limit).map { it.key }
    }

    /** The likely next words, before anything is typed. */
    fun next(before: List<String>, limit: Int = 8): List<String> {
        val ctx = context(before)
        val scores = HashMap<String, Double>()
        fun add(id: Int) {
            if (id >= lexicon.wordCount) return
            val w = lexicon.word(id)
            if (w !in scores && lexicon.unigram(id) < 20f && w != before.lastOrNull())
                scores[w] = 0.35 * ngrams.pair(ctx.b, id) + 0.4 * ngrams.triple(ctx.a, ctx.b, id) +
                    0.05 * Math.exp(-lexicon.unigram(id).toDouble()) + userPart(w, ctx)
        }
        ngrams.followers(ctx.a, ctx.b, ::add)
        ngrams.followers(ctx.b, ::add)
        for (w in ctx.userAfter.keys) if (w !in scores) scores[w] = userPart(w, ctx)
        if (scores.size < limit) for (id in 0 until 2 * limit) add(id)
        return scores.entries.sortedByDescending { it.value }.take(limit).map { it.key }
    }

    fun isWord(word: String) = lexicon.id(word) >= 0

    private companion object {
        const val CONTEXT = BanglishDecoder.LM_WEIGHT
        const val UNFINISHED = 3.5f
        const val AVRO_BONUS = 2.5f
        const val LOOSE_SHORT = 2.5f
        const val STARTS_SO = 1.5f
        const val WRITTEN_O = 1.5f
        const val UNKNOWN = 11f
        const val UNKNOWN_PER_LETTER = 1.3f
    }
}
