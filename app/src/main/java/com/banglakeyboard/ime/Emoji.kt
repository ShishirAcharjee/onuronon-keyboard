package com.banglakeyboard.ime

import android.content.Context
import android.graphics.Paint

class EmojiGroup(val tab: String, val items: List<String>)

/** Every emoji this phone can draw, by group. */
object Emoji {
    private val TABS = mapOf(
        "Smileys & Emotion" to "😀", "People & Body" to "👋", "Animals & Nature" to "🐻", "Food & Drink" to "🍔",
        "Travel & Places" to "🚗", "Activities" to "⚽", "Objects" to "💡", "Symbols" to "❤️", "Flags" to "🏁",
    )
    private val TONES = listOf("🏻", "🏼", "🏽", "🏾", "🏿")
    private val toned = HashSet<String>()
    private val paint = Paint()
    @Volatile private var loaded: List<EmojiGroup>? = null

    fun groups(c: Context): List<EmojiGroup> = loaded ?: synchronized(this) {
        loaded ?: run {
            val out = ArrayList<EmojiGroup>(); var tab = ""
            c.assets.open("emoji.txt").bufferedReader().forEachLine { l ->
                if (l.startsWith("> ")) tab = TABS[l.drop(2)] ?: l.drop(2)
                else if (!l.startsWith("#") && l.isNotEmpty()) out.add(EmojiGroup(tab, l.split(' ').mapNotNull { x ->
                    val e = x.removeSuffix("+")
                    if (x !== e && x.endsWith("+")) toned.add(e)
                    e.takeIf { drawable(it) }
                }))
            }
            loaded = out; out
        }
    }

    private fun drawable(e: String) = runCatching { paint.hasGlyph(e) }.getOrDefault(true)

    /** The emoji in each skin tone, for a long press; empty when it has none. */
    fun tones(e: String): List<String> {
        if (e !in toned) return emptyList()
        val n = Character.charCount(e.codePointAt(0))
        val rest = e.substring(n).removePrefix("\uFE0F")
        return TONES.map { e.substring(0, n) + it + rest }.filter(::drawable)
    }
}
