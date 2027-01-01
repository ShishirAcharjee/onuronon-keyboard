package com.banglakeyboard.engine

import java.io.InputStream
import java.nio.ByteBuffer

private fun ByteBuffer.ints(n: Int) = IntArray(n).also { asIntBuffer().get(it); position(position() + 4 * n) }
private fun ByteBuffer.shorts(n: Int) = ShortArray(n).also { asShortBuffer().get(it); position(position() + 2 * n) }
private fun ByteBuffer.bytes(n: Int) = ByteArray(n).also { get(it) }
private fun InputStream.buffer() = use { ByteBuffer.wrap(it.readBytes()) }
internal fun Byte.u() = toInt() and 0xff
internal fun Short.u() = toInt() and 0xffff

/** Costs are -ln(probability); files store them as a byte, times this. */
internal const val Q = 12f

/** The Bangla dictionary as a letter tree. Word ids run from most to least frequent. */
class Lexicon(input: InputStream) {
    val nodeCount: Int
    val wordCount: Int
    val letter: ByteArray          // code point minus 0x980
    val childCount: ByteArray
    val best: ByteArray            // cost of the most frequent word at or below the node
    val firstChild: IntArray
    val parent: IntArray
    val wordAt: IntArray           // word id, or -1
    private val nodeOfWord: IntArray
    private val cost: ByteArray

    init {
        val b = input.buffer()
        nodeCount = b.int; wordCount = b.int
        letter = b.bytes(nodeCount); childCount = b.bytes(nodeCount); best = b.bytes(nodeCount)
        firstChild = b.ints(nodeCount); parent = b.ints(nodeCount); wordAt = b.ints(nodeCount)
        nodeOfWord = b.ints(wordCount); cost = b.bytes(wordCount)
    }

    fun unigram(id: Int) = cost[id].u() / Q

    fun word(id: Int): String {
        val sb = StringBuilder()
        var n = nodeOfWord[id]
        while (n != 0) { sb.append((letter[n].u() + 0x980).toChar()); n = parent[n] }
        return sb.reverse().toString()
    }

    fun child(node: Int, c: Int): Int {
        val f = firstChild[node]
        for (i in f until f + childCount[node].u()) if (letter[i].u() == c) return i
        return -1
    }

    /** The node spelled by [s], or -1. */
    fun find(s: String): Int {
        var n = 0
        for (c in s) { n = child(n, c.code - 0x980); if (n < 0) return -1 }
        return n
    }

    fun id(word: String): Int = if (word.isEmpty()) -1 else find(word).let { if (it < 0) -1 else wordAt[it] }

    /** The most frequent words at or below [node], found best-first. */
    fun completions(node: Int, limit: Int, emit: (Int) -> Unit) {
        // Entries are (cost, node) for a subtree or (cost, ~wordId) for a finished word.
        val heap = java.util.PriorityQueue<Long>()
        fun push(c: Int, v: Int) { if (c < 254) heap.add((c.toLong() shl 32) or (v.toLong() and 0xffffffffL)) }
        push(best[node].u(), node)
        var left = limit
        while (left > 0) {
            val v = (heap.poll() ?: return).toInt()
            if (v < 0) { emit(v.inv()); left--; continue }
            if (wordAt[v] >= 0) push(cost[wordAt[v]].u(), wordAt[v].inv())
            val f = firstChild[v]
            for (i in f until f + childCount[v].u()) push(best[i].u(), i)
        }
    }
}

/** How likely a word is to follow the one or two words before it. */
class NGrams(input: InputStream) {
    val sentenceStart: Int
    private val off: IntArray
    private val next: ShortArray
    private val cost: ByteArray
    private val k1: ShortArray
    private val k2: ShortArray
    private val off3: IntArray
    private val next3: ShortArray
    private val cost3: ByteArray

    init {
        val b = input.buffer()
        sentenceStart = b.int
        val n = b.int
        off = b.ints(sentenceStart + 2); next = b.shorts(n); cost = b.bytes(n)
        val k = b.int; val m = b.int
        k1 = b.shorts(k); k2 = b.shorts(k); off3 = b.ints(k + 1); next3 = b.shorts(m); cost3 = b.bytes(m)
    }

    private fun usable(id: Int) = id in 0..sentenceStart

    private fun row3(a: Int, b: Int): Int {
        if (!usable(a) || !usable(b)) return -1
        var lo = 0; var hi = k1.size - 1
        while (lo <= hi) {
            val m = (lo + hi) ushr 1
            val c = if (k1[m].u() != a) k1[m].u() - a else k2[m].u() - b
            if (c == 0) return m
            if (c < 0) lo = m + 1 else hi = m - 1
        }
        return -1
    }

    private fun lookup(ids: ShortArray, costs: ByteArray, from: Int, to: Int, w: Int): Float {
        var lo = from; var hi = to - 1
        while (lo <= hi) {
            val m = (lo + hi) ushr 1
            val c = ids[m].u() - w
            if (c == 0) return Math.exp(-costs[m].u() / Q.toDouble()).toFloat()
            if (c < 0) lo = m + 1 else hi = m - 1
        }
        return 0f
    }

    fun pair(a: Int, w: Int) = if (!usable(a) || w >= sentenceStart) 0f else lookup(next, cost, off[a], off[a + 1], w)
    fun triple(a: Int, b: Int, w: Int): Float {
        val r = row3(a, b)
        return if (r < 0 || w >= sentenceStart) 0f else lookup(next3, cost3, off3[r], off3[r + 1], w)
    }

    fun followers(b: Int, emit: (Int) -> Unit) { if (usable(b)) for (i in off[b] until off[b + 1]) emit(next[i].u()) }
    fun followers(a: Int, b: Int, emit: (Int) -> Unit) {
        val r = row3(a, b)
        if (r >= 0) for (i in off3[r] until off3[r + 1]) emit(next3[i].u())
    }
}
