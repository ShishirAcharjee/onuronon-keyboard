package com.banglakeyboard.engine

import java.io.DataInputStream
import java.io.InputStream

/**
 * How each Bangla letter tends to be typed in English letters, learned from real spellings.
 * The cost depends on the letter, what precedes it and what follows it.
 */
class Spelling(input: InputStream) {
    private val keys: IntArray
    private val costs: FloatArray
    private val mask: Int

    init {
        val d = DataInputStream(input.buffered())
            val n = d.readInt()
            var size = 1; while (size < n * 2) size *= 2
            mask = size - 1; keys = IntArray(size) { -1 }; costs = FloatArray(size)
            for (row in 0 until n) {
                val c = d.readUnsignedByte(); val a = d.readUnsignedByte(); val b = d.readUnsignedByte()
                val len = d.readUnsignedByte()
                var packed = 0
                for (i in 0 until 4) { val x = d.readUnsignedByte(); if (i < len) packed = packed * 27 + (x - 96) }
                val k = key(c, a, b, packed)
                var h = hash(k); while (keys[h] != -1) h = (h + 1) and mask
                keys[h] = k; costs[h] = d.readUnsignedShort() / 1000f
            }
            d.close()
    }

    private fun key(c: Int, prev: Int, next: Int, packed: Int) = ((c * 12 + prev * 4 + next) * 531441) + packed
    private fun hash(k: Int): Int { val x = k * -1640531527; return (x xor (x ushr 15)) and mask }

    /** Cost of typing letter [c] as the letters packed into [packed], or [NONE]. */
    fun cost(c: Int, prev: Int, next: Int, packed: Int): Float {
        val k = key(c, prev, next, packed)
        var h = hash(k)
        while (true) {
            val x = keys[h]
            if (x == k) return costs[h]
            if (x == -1) return NONE
            h = (h + 1) and mask
        }
    }

    companion object { const val NONE = 99f }
}

internal const val HASANTA = 0x4d
internal fun isVowelSign(c: Int) = c in 0x3e..0x44 || c == 0x47 || c == 0x48 || c == 0x4b || c == 0x4c
internal fun nextClass(c: Int) = if (isVowelSign(c)) 1 else if (c == HASANTA) 2 else 3
