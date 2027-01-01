package com.banglakeyboard.engine

private const val CONSONANT_RANGE_END = 'হ'
private const val PRE_SIGNS = "িেৈ"
private const val REPH = "র্"
private const val VIRAMA = '্'
private val INDEPENDENT = mapOf('া' to 'আ', 'ি' to 'ই', 'ী' to 'ঈ', 'ু' to 'উ', 'ূ' to 'ঊ', 'ৃ' to 'ঋ', 'ে' to 'এ', 'ৈ' to 'ঐ', 'ো' to 'ও', 'ৌ' to 'ঔ')

fun isConsonant(c: Char) = c in 'ক'..CONSONANT_RANGE_END || c in "\u09dc\u09dd\u09df\u09ce"

/** Turns key presses on a fixed layout into correctly ordered Unicode text, optionally continuing a word already there. */
object FixedLayouts {
    /** Signs are typed after their letter. With no letter to attach to, a sign becomes the full vowel. */
    fun logical(keys: String, base: String = ""): String {
        val out = StringBuilder(base)
        for (k in keys) {
            val last = out.lastOrNull()
            val vowel = INDEPENDENT[k]
            when {
                k == REPH_KEY -> out.append(REPH)
                vowel == null -> out.append(k)
                last == VIRAMA -> { out.setLength(out.length - 1); out.append(vowel) }   // join key + sign = full vowel
                last == 'ে' && k == 'া' -> out.setCharAt(out.length - 1, 'ো')
                last != null && isConsonant(last) -> out.append(k)
                else -> out.append(vowel)
            }
        }
        return out.toString()
    }

    /**
     * Bijoy order: ি ে ৈ are typed before their letter, and reph after it, the way the page looks.
     * Each "letter" below is a whole conjunct, so a waiting sign lands after all of it.
     */
    fun visual(keys: String, base: String = ""): String {
        val out = StringBuilder(base)
        var waiting: Char? = null        // a sign typed ahead of its letter
        var cluster = if (base.isNotEmpty() && isConsonant(base.last())) base.length - 1 else -1   // start of the current conjunct
        var attached: Char? = null       // the early sign, once placed at the end of the cluster

        for ((i, k) in keys.withIndex()) {
            when {
                k == REPH_KEY -> if (cluster >= 0) out.insert(cluster, REPH) else out.append(REPH)
                k == VIRAMA -> {
                    val sign = attached
                    if (sign != null && out.lastOrNull() == sign) { out.setLength(out.length - 1); waiting = sign; attached = null }
                    out.append(k)
                }
                isConsonant(k) -> {
                    if (out.lastOrNull() != VIRAMA || cluster < 0) cluster = out.length
                    out.append(k)
                    attached = null
                    // Keep the sign back while the conjunct is still growing.
                    if (waiting != null && keys.getOrNull(i + 1) != VIRAMA) { out.append(waiting!!); attached = waiting; waiting = null }
                }
                k in INDEPENDENT -> {
                    val last = out.lastOrNull()
                    when {
                        last == VIRAMA -> { out.setLength(out.length - 1); out.append(INDEPENDENT[k]!!); cluster = -1; waiting = null }
                        k in PRE_SIGNS -> { waiting?.let { out.append(it) }; waiting = k; attached = null }
                        last == 'ে' && k == 'া' -> out.setCharAt(out.length - 1, 'ো')
                        last == 'ে' && k == 'ৌ' -> out.setCharAt(out.length - 1, 'ৌ')
                        last != null && isConsonant(last) -> out.append(k)
                        else -> { out.append(INDEPENDENT[k]!!); cluster = -1 }
                    }
                }
                else -> { out.append(k); if (k !in "ঁংঃ") cluster = -1 }
            }
        }
        waiting?.let { out.append(it) }
        return out.toString()
    }

    /** Stands for the one-press reph key of the Bijoy-style layout inside the typed keys. */
    const val REPH_KEY = '\uE001'
}
