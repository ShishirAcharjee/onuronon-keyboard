package com.banglakeyboard.ime

import android.content.Context
import android.content.res.Configuration

class Theme(val dark: Boolean) {
    private fun pick(d: Long, l: Long) = (if (dark) d else l).toInt()
    val bar = pick(0xFF282828, 0xFFE4E9EC)
    /** Behind the keys and on them, from the top of the first row to [FADE] of the way down; the same from there on. */
    val background = intArrayOf(pick(0xFF272727, 0xFFE4E9EC), pick(0xFF000000, 0xFFD6DDE1))
    val key = intArrayOf(pick(0xFF636363, 0xFFFFFFFF), pick(0xFF474747, 0xFFFFFFFF))
    val specialKey = pick(0xFF222222, 0xFFC3CDD3)
    val edge = pick(0x38FFFFFF, 0x00FFFFFF)        // the lit top edge of a key
    val navigation = pick(0xFF0D0D0D, 0xFFD6DDE1)
    val pressed = pick(0xFF8A8A8A, 0xFFA9B7C0)
    val text = pick(0xFFFFFFFF, 0xFF182024)
    val corner = pick(0x98000000, 0xFF6B7982)
    val faint = pick(0xFFB9B9B9, 0xFF56636B)
    val suggestion = pick(0xFFB4B4B4, 0xFF26323A)
    val preview = pick(0xFF8C8C8C, 0xFFFFFFFF)
    val icon = pick(0xFFE2E2E2, 0xFF56636B)
    val divider = pick(0xFF1F1F1F, 0xFFCBD3D8)
    val layoutName = pick(0xFF7F7F7F, 0xFF56636B)
    val arrow = pick(0xFFB0B0B0, 0xFF56636B)
    val accent = pick(0xFF4DB6AC, 0xFF00796B)
    val onAccent = pick(0xFF00201C, 0xFFFFFFFF)
    val popup = pick(0xFF3A3A3A, 0xFFFFFFFF)
    val panel = pick(0xFF111111, 0xFFE4E9EC)
    val card = pick(0xFF414141, 0xFFFFFFFF)
    val line = pick(0xFF4A4A4A, 0xFFCBD3D8)

    companion object {
        const val FADE = 0.783f

        fun of(c: Context) = Theme(
            when (Prefs(c).theme) {
                "light" -> false
                "dark" -> true
                else -> c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
            },
        )
    }
}
