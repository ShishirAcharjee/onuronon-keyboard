package com.banglakeyboard.engine

import java.io.File

/** What this person types. Kept only in the app's private storage. */
class UserModel(private val file: File? = null) {
    private val choices = HashMap<String, HashMap<String, Int>>()   // typed letters -> chosen word
    private val pairs = HashMap<String, HashMap<String, Int>>()     // word -> word after it
    private val words = HashMap<String, Int>()
    private var dirty = false

    init { runCatching { load() } }

    fun learn(previous: String?, typed: String?, word: String) {
        if (word.isBlank() || word.length > 40) return
        words.merge(word, 1, Int::plus)
        if (!typed.isNullOrEmpty()) bump(choices, typed, word)
        bump(pairs, previous ?: START, word)
        dirty = true
    }

    private fun bump(m: HashMap<String, HashMap<String, Int>>, k: String, w: String) {
        m.getOrPut(k) { HashMap(2) }.merge(w, 1, Int::plus)
    }

    fun choices(typed: String): Map<String, Int> = choices[typed] ?: emptyMap()
    fun after(previous: String?): Map<String, Int> = pairs[previous ?: START] ?: emptyMap()
    fun count(word: String) = words[word] ?: 0
    fun startingWith(prefix: String, limit: Int) =
        words.entries.filter { it.value >= 2 && it.key.length > prefix.length && it.key.startsWith(prefix) }
            .sortedByDescending { it.value }.take(limit).map { it.key }

    /** Words picked before for typed letters that start with [typed]. */
    fun choicesStartingWith(typed: String, limit: Int): List<String> {
        val found = HashMap<String, Int>()
        for ((k, v) in choices) if (k.length > typed.length && k.startsWith(typed)) for ((w, c) in v) found.merge(w, c, Int::plus)
        return found.entries.filter { it.value >= 2 }.sortedByDescending { it.value }.take(limit).map { it.key }
    }

    fun forget(word: String) {
        words.remove(word); choices.values.forEach { it.remove(word) }; pairs.values.forEach { it.remove(word) }
        pairs.remove(word); dirty = true
    }

    fun clear() { choices.clear(); pairs.clear(); words.clear(); dirty = true; save() }

    /** An immutable copy of the file's text, or null when there is nothing new to write. */
    fun snapshot(): String? {
        if (!dirty) return null
        dirty = false
        trim()
        return buildString {
            for ((w, c) in words) append("w\t").append(w).append('\t').append(c).append('\n')
            for ((k, m) in choices) for ((w, c) in m) append("c\t").append(k).append('\t').append(w).append('\t').append(c).append('\n')
            for ((k, m) in pairs) for ((w, c) in m) append("p\t").append(k).append('\t').append(w).append('\t').append(c).append('\n')
        }
    }

    fun write(text: String) {
        val f = file ?: return
        val tmp = File(f.path + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
    }

    fun save() { snapshot()?.let(::write) }

    /** Once large, halve the counts so rarely used entries fade out. */
    private fun trim() {
        if (words.size > 8000) halve(words)
        for (m in listOf(choices, pairs)) if (m.values.sumOf { it.size } > 20000) {
            m.values.forEach(::halve); m.values.removeAll { it.isEmpty() }
        }
    }
    private fun halve(m: HashMap<String, Int>) { m.entries.forEach { it.setValue(it.value / 2) }; m.values.removeAll { it == 0 } }

    private fun load() {
        val f = file ?: return
        if (!f.exists()) return
        f.forEachLine { l ->
            val p = l.split('\t')
            when {
                p[0] == "w" && p.size == 3 -> words[p[1]] = p[2].toIntOrNull() ?: 0
                p[0] == "c" && p.size == 4 -> choices.getOrPut(p[1]) { HashMap(2) }[p[2]] = p[3].toIntOrNull() ?: 0
                p[0] == "p" && p.size == 4 -> pairs.getOrPut(p[1]) { HashMap(2) }[p[2]] = p[3].toIntOrNull() ?: 0
            }
        }
    }

    private companion object { const val START = "<s>" }
}
