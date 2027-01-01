package com.banglakeyboard.ime

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.abs

/** [at]: when it was copied. */
class Clip(val text: String, val pinned: Boolean, val at: Long)

/** Copied text: pinned items stay, the rest go an hour after they were copied. Private to the app. */
class ClipStore(private val file: File, private val now: () -> Long = System::currentTimeMillis) {
    var items: List<Clip> = emptyList(); private set
    /** Called after every change. */
    var onChange: () -> Unit = {}

    init {
        runCatching {
            val a = JSONArray(file.readText())
            // Items saved before times were kept get their hour from now.
            update((0 until a.length()).map { a.getJSONObject(it).run { Clip(getString("text"), getBoolean("pinned"), optLong("at", now())) } }.filter(::fresh))
        }
    }

    fun add(text: String) {
        if (text.isBlank() || text.length > MAX_CHARS) return
        val old = items.firstOrNull { it.text == text }
        if (old?.pinned == true) return
        update(listOf(Clip(text, false, now())) + items.filter { it !== old })
    }

    /** An unpinned item gets a new hour, so it does not vanish at once. */
    fun togglePin(c: Clip) = update(listOf(Clip(c.text, !c.pinned, now())) + items.filter { it !== c })
    fun remove(c: Clip) = update(items.filter { it !== c })

    /** Removes what is over an hour old; returns whether anything was. */
    fun expire(): Boolean {
        val left = items.filter(::fresh)
        if (left.size == items.size) return false
        update(left)
        return true
    }

    /** Milliseconds until the next item is due to go, or null. */
    fun untilNext(): Long? = items.filter { !it.pinned }.minOfOrNull { maxOf(0, it.at + KEEP - now()) }

    // A clock set back by more than an hour must not keep things for longer.
    private fun fresh(c: Clip) = c.pinned || abs(now() - c.at) < KEEP

    private fun update(list: List<Clip>) {
        val (pinned, rest) = list.partition { it.pinned }
        items = pinned + rest.take(MAX_RECENT)
        val a = JSONArray()
        for (c in items) a.put(JSONObject().put("text", c.text).put("pinned", c.pinned).put("at", c.at))
        runCatching { file.writeText(a.toString()) }
        onChange()
    }

    companion object { const val KEEP = 60 * 60 * 1000L; private const val MAX_RECENT = 30; private const val MAX_CHARS = 20000 }
}
