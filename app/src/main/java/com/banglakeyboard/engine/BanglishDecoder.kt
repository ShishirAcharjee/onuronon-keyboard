package com.banglakeyboard.engine

/**
 * Finds the dictionary words a casually typed Banglish word could stand for.
 *
 * It walks the letter tree and the typed letters together. A hypothesis is a tree node whose own
 * letter is not yet accounted for, and how much of the typed text is used up before it. Only the
 * most promising hypotheses are kept for each typed position, so each key press costs a few ms.
 * Positions already worked out are reused when another letter is typed.
 */
class BanglishDecoder(private val lexicon: Lexicon, private val spelling: Spelling) {
    class Match(val id: Int, val cost: Float, val complete: Boolean)

    private class Beam { var n = 0; val node = IntArray(WIDTH); val cost = FloatArray(WIDTH) }

    private var typed = ""
    private val beams = ArrayList<Beam>()
    private val bestCost = FloatArray(lexicon.nodeCount)
    private val seen = IntArray(lexicon.nodeCount)
    private var round = 0
    private val heap = Heap()

    fun decode(text: String): List<Match> {
        val t = if (text.length > MAX_LENGTH) text.substring(0, MAX_LENGTH) else text
        val same = t.commonPrefixWith(typed).length
        while (beams.size > same + 1) beams.removeAt(beams.size - 1)
        typed = t
        for (m in beams.size..t.length) beams.add(extend(t, m))
        return results(t)
    }

    private fun extend(t: String, m: Int): Beam {
        round++; heap.clear()
        if (m == 0) offerChildren(0) { 0f }
        for (from in maxOf(0, m - 4) until m) spread(beams[from], t, from, m)
        val beam = Beam()
        var floor = Float.MAX_VALUE
        while (beam.n < WIDTH && heap.size > 0) {
            val node = heap.topValue(); val score = heap.topKey(); heap.pop()
            if (seen[node] == -round) continue                 // already settled, more cheaply
            if (floor == Float.MAX_VALUE) floor = score
            if (score > floor + SPREAD) break
            seen[node] = -round
            val cost = bestCost[node]
            beam.node[beam.n] = node; beam.cost[beam.n++] = cost
            expand(node, cost, 0)                              // letters that are written but not typed
        }
        return beam
    }

    private fun spread(b: Beam, t: String, from: Int, to: Int) {
        val packed = pack(t, from, to)
        if (packed < 0) return
        for (i in 0 until b.n) expand(b.node[i], b.cost[i] + capitalCost(t, from, to, b.node[i]), packed)
    }

    private val byClass = FloatArray(4)
    private fun expand(node: Int, cost: Float, packed: Int) {
        val c = lexicon.letter[node].u(); val p = prevClass(node)
        for (k in 1..3) byClass[k] = spelling.cost(c, p, k, packed)
        if (byClass[1] + byClass[2] + byClass[3] >= 3 * Spelling.NONE) return
        offerChildren(node) { child ->
            val e = byClass[nextClass(lexicon.letter[child].u())]
            if (e == Spelling.NONE) Float.MAX_VALUE else cost + e
        }
    }

    private inline fun offerChildren(node: Int, costOf: (Int) -> Float) {
        val f = lexicon.firstChild[node]
        for (child in f until f + lexicon.childCount[node].u()) {
            val c = costOf(child)
            if (c == Float.MAX_VALUE || seen[child] == -round) continue
            if (seen[child] == round && bestCost[child] <= c) continue
            seen[child] = round; bestCost[child] = c
            heap.push(c + LM_WEIGHT * lexicon.best[child].u() / Q, child)
        }
    }

    private fun results(t: String): List<Match> {
        val n = t.length
        if (n == 0) return emptyList()
        val whole = HashMap<Int, Float>()
        for (from in maxOf(0, n - 4)..n) {
            val packed = pack(t, from, n)
            if (packed < 0) continue
            val b = beams[from]
            for (i in 0 until b.n) {
                val node = b.node[i]; val id = lexicon.wordAt[node]
                if (id < 0) continue
                val e = spelling.cost(lexicon.letter[node].u(), prevClass(node), 0, packed)
                if (e == Spelling.NONE) continue
                val c = b.cost[i] + e + capitalCost(t, from, n, node)
                val old = whole[id]
                if (old == null || c < old) whole[id] = c
            }
        }
        val out = whole.map { Match(it.key, it.value, true) }.toMutableList()
        // Words that continue beyond what has been typed so far.
        if (n >= 2) {
            val b = beams[n]
            val more = HashMap<Int, Float>()
            for (i in 0 until minOf(b.n, 25)) lexicon.completions(b.node[i], 3) { id ->
                if (id !in whole) { val old = more[id]; if (old == null || b.cost[i] < old) more[id] = b.cost[i] }
            }
            more.mapTo(out) { Match(it.key, it.value, false) }
        }
        return out
    }

    private fun prevClass(node: Int): Int {
        val p = lexicon.parent[node]
        return if (p == 0) 0 else if (lexicon.letter[p].u() == HASANTA) 1 else 2
    }

    private fun pack(t: String, from: Int, to: Int): Int {
        var v = 0
        for (i in from until to) {
            val c = t[i].lowercaseChar()
            if (c !in 'a'..'z') return -1
            v = v * 27 + (c - '`')
        }
        return v
    }

    /** Avro typists use capitals on purpose: T is ট, not ত. */
    private fun capitalCost(t: String, from: Int, to: Int, node: Int): Float {
        if (from == to || !t[from].isUpperCase()) return 0f
        val wanted = CAPITALS[t[from]] ?: return 0f
        return if ((lexicon.letter[node].u() + 0x980).toChar() in wanted) 0f else 5f
    }

    companion object {
        const val LM_WEIGHT = 0.8f
        private const val WIDTH = 350
        private const val SPREAD = 14f
        private const val MAX_LENGTH = 40
        private val CAPITALS = mapOf(
            'T' to "টঠৎ", 'D' to "ডঢ", 'N' to "ণঙঞং", 'S' to "শষ", 'R' to "ড়ঢ়ৃঋ".replace("\u09bc", "") + "\u09dc\u09dd",
            'I' to "ঈী", 'U' to "ঊূ", 'O' to "ওোঅঐঔৈৌ",
        )
    }
}

/** A small binary min-heap of (float, int). */
private class Heap {
    private var keys = FloatArray(4096); private var values = IntArray(4096)
    var size = 0; private set
    fun clear() { size = 0 }
    fun topKey() = keys[0]
    fun topValue() = values[0]
    fun push(k: Float, v: Int) {
        if (size == keys.size) { keys = keys.copyOf(size * 2); values = values.copyOf(size * 2) }
        var i = size++
        while (i > 0) { val p = (i - 1) ushr 1; if (keys[p] <= k) break; keys[i] = keys[p]; values[i] = values[p]; i = p }
        keys[i] = k; values[i] = v
    }
    fun pop() {
        val k = keys[--size]; val v = values[size]
        var i = 0
        while (true) {
            var c = 2 * i + 1
            if (c >= size) break
            if (c + 1 < size && keys[c + 1] < keys[c]) c++
            if (keys[c] >= k) break
            keys[i] = keys[c]; values[i] = values[c]; i = c
        }
        keys[i] = k; values[i] = v
    }
}
