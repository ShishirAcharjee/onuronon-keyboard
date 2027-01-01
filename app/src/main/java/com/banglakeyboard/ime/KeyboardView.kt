package com.banglakeyboard.ime

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.CornerPathEffect
import android.graphics.LinearGradient
import android.graphics.Path
import android.graphics.Shader
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import com.banglakeyboard.R

enum class Shift { OFF, ONCE, LOCKED }

@SuppressLint("ViewConstructor")
class KeyboardView(context: Context, private val theme: Theme, private val popups: PopupLayer, private val listener: Listener) : View(context) {
    interface Listener {
        fun onKey(key: Key, shifted: Boolean)
        fun onChoice(output: String)
        fun onDeleteRepeat()
        fun onLongPress(kind: Kind): Boolean
        fun onPressFeedback(kind: Kind)
        /** The space bar was slid: move this many layouts along. */
        fun onSlideSpace(steps: Int)
        fun layoutBeside(steps: Int): String
    }

    private class Placed(val key: Key, val box: RectF)

    private val dp = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val rows = ArrayList<List<Placed>>()
    private val rowHeight get() = (if (height > 0) (height - FOOT * dp) / 4 else 60 * dp)

    var board: Board = Boards.letters(Mode.PHONETIC); set(v) { field = v; layoutKeys(); invalidate() }
    var shift = Shift.OFF; set(v) { field = v; invalidate() }
    var spaceLabel = ""; set(v) { field = v; invalidate() }
    var enterIcon = R.drawable.k_enter; set(v) { field = v; invalidate() }

    // ---- touch state: one active key; a second finger finishes the first key
    private val handler = Handler(Looper.getMainLooper())
    private var active: Placed? = null
    private var pointer = -1
    private var consumed = false
    private var startX = 0f
    private var slide = 0f                     // how far the space bar has been dragged

    private val longPress = Runnable {
        val p = active ?: return@Runnable
        when {
            p.key.kind == Kind.DELETE -> repeatDelete()
            p.key.more.isNotEmpty() -> popups.showChoices(p.key.more, box(p), popupOffset())
            listener.onLongPress(p.key.kind) -> { consumed = true; release() }
        }
    }
    private fun repeatDelete() {
        if (active?.key?.kind != Kind.DELETE) return
        consumed = true
        listener.onDeleteRepeat()
        handler.postDelayed(::repeatDelete, 55)
    }

    override fun onMeasure(w: Int, h: Int) {
        val landscape = resources.displayMetrics.run { widthPixels > heightPixels }
        setMeasuredDimension(MeasureSpec.getSize(w), ((if (landscape) 44 else 60) * 4 * dp + FOOT * dp).toInt())
    }

    private var back: Shader? = null
    private var face: Shader? = null
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        fun fade(c: IntArray) = LinearGradient(0f, 0f, 0f, h * Theme.FADE, c[0], c[1], Shader.TileMode.CLAMP)
        back = fade(theme.background); face = fade(theme.key)
        layoutKeys()
    }

    private fun layoutKeys() {
        rows.clear()
        if (width == 0) return
        board.rows.forEachIndexed { i, r ->
            val full = i >= 2
            val total = r.sumOf { it.weight.toDouble() }.toFloat()
            // Keys are a tenth of the width; a shorter row is centred, a crowded one (Probhat) narrows its own keys only.
            val u = if (full) width / total else width / maxOf(total, 10f)
            var x = (width - total * u) / 2
            rows.add(r.map { k -> Placed(k, RectF(x, i * rowHeight, x + k.weight * u, (i + 1) * rowHeight)).also { x += k.weight * u } })
        }
    }

    override fun onDraw(c: Canvas) {
        paint.color = Color.WHITE; paint.shader = back; c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint); paint.shader = null
        for (r in rows) for (p in r) drawKey(c, p)
    }

    private val icons = HashMap<Int, Drawable>()
    private fun icon(c: Canvas, id: Int, x: Float, y: Float, size: Float, color: Int, tall: Float = size) {
        val d = icons.getOrPut(id) { context.getDrawable(id)!!.mutate() }
        d.setTint(color)
        d.setBounds((x - size / 2).toInt(), (y - tall / 2).toInt(), (x + size / 2).toInt(), (y + tall / 2).toInt())
        d.draw(c)
    }

    private fun drawKey(c: Canvas, p: Placed) {
        val k = p.key
        val b = RectF(p.box).apply {
            inset(3 * dp, 3 * dp)
            // The wide keys beside the third row stand a little apart from it.
            if (k.kind == Kind.SHIFT || k.kind == Kind.MORE_SYMBOLS || k.kind == Kind.SYMBOLS && p.box.top < height * 0.7f) right -= 3.5f * dp
            if (k.kind == Kind.DELETE) left += 3.5f * dp
        }
        val special = k.kind != Kind.TEXT && k.kind != Kind.SPACE || p.box.top > height * 0.7f && k.kind == Kind.TEXT
        // A thin shadow under the key, its face, and light along its top edge.
        paint.color = if (theme.dark) 0x80000000.toInt() else 0x33000000
        c.drawRoundRect(RectF(b).apply { offset(0f, if (theme.dark) dp else 1.2f * dp) }, 2 * dp, 2 * dp, paint)
        if (p === active && slide == 0f) paint.color = theme.pressed
        else if (special) paint.color = theme.specialKey
        else { paint.color = Color.WHITE; paint.shader = face }
        c.drawRoundRect(b, 2 * dp, 2 * dp, paint); paint.shader = null
        paint.color = theme.edge; c.drawRect(b.left + dp, b.top, b.right - dp, b.top + 0.6f * dp, paint)

        val on = shift != Shift.OFF
        val x = b.centerX(); val y = b.centerY()
        when (k.kind) {
            Kind.SHIFT -> icon(c, when (shift) { Shift.OFF -> R.drawable.k_shift; Shift.ONCE -> R.drawable.k_shift_on; else -> R.drawable.k_shift_lock }, x, y + 0.7f * dp, 28 * dp, theme.text, 25 * dp)
            Kind.DELETE -> icon(c, R.drawable.k_backspace, x, y, 26 * dp, theme.text)
            Kind.ENTER -> icon(c, enterIcon, x, y, 23 * dp, theme.text)
            Kind.EMOJI -> icon(c, R.drawable.k_smile, x, y, 19 * dp, theme.text)
            Kind.SPACE -> drawSpace(c, b)
            else -> {
                val hint = if (on) k.shiftHint else k.hint
                val name = if (on) k.shiftLabel else k.label
                paint.color = theme.text
                // Every label of a row stands on one line, whatever its letters reach up or down.
                val small = k.kind != Kind.TEXT
                if (isBangla(name)) { paint.typeface = bangla; fit(name, (if (small) BN_SMALL else BN_LABEL) * dp, b.width()); val at = NUDGE[name]
                    if (name == "।") paint.textSize *= 0.9f
                    c.drawText(shape(name), x + (at?.first ?: 0f) * dp, b.top + ((if (small) BN_SMALL_LINE else BN_LINE) + (at?.second ?: 0f)) * dp, paint) }
                else { paint.typeface = Typeface.DEFAULT_BOLD; fit(name, (if (small) SMALL else LABEL) * dp, b.width()); c.drawText(name, x, b.top + (if (small) SMALL_LINE else LINE) * dp, paint) }
                if (hint.isNotEmpty()) {
                    paint.color = theme.corner
                    val bn = isBangla(hint)
                    paint.typeface = if (bn) bangla else if (isBangla(k.label)) Typeface.DEFAULT else MEDIUM
                    fit(hint, (if (bn) BN_HINT else HINT) * dp, b.width() * 0.6f)
                    paint.textAlign = Paint.Align.RIGHT
                    val narrow = if (bn) 0f else maxOf(0f, paint.measureText("0") - paint.measureText(hint)) * 0.35f
                    c.drawText(shape(hint), b.right - (if (bn) BN_HINT_RIGHT else HINT_RIGHT) * dp - narrow, b.top + (if (bn) BN_HINT_LINE else if (isBangla(k.label)) HINT_LINE - 1.2f else HINT_LINE) * dp, paint)
                    paint.textAlign = Paint.Align.CENTER
                }
            }
        }
        // Three dots: this key has more on long press.
        if (special && k.more.isNotEmpty() || k.kind == Kind.ENTER) {
            paint.color = theme.faint
            for (i in 0..2) c.drawCircle(b.right - (3.8f + 3.05f * i) * dp, b.bottom - 3f * dp, 1.1f * dp, paint)
        }
    }

    private fun isBangla(s: String) = s != "৳" && s.any { it in '\u0980'..'\u09ff' || it == '।' }   // ৳ goes with the other symbols
    private val bangla = banglaFont(context)

    private fun drawSpace(c: Canvas, b: RectF) {
        val far = kotlin.math.abs(slide) >= SLIDE * dp
        val to = if (slide < 0) 1 else -1
        paint.color = if (slide != 0f && far) theme.text else theme.layoutName
        val name = if (slide != 0f && far) listener.layoutBeside(to) else spaceLabel
        paint.typeface = if (isBangla(name)) bangla else Typeface.DEFAULT
        fit(name, (if (isBangla(name)) BN_SPACE else 16f) * dp, b.width() - 70 * dp)
        c.save(); c.clipRect(b)
        c.drawText(name, b.centerX() + if (far) 0f else slide * 0.8f, b.top + SPACE_LINE * dp, paint)
        c.restore()
        if (slide == 0f) paint.color = theme.arrow
        // ◀ and ▶: slide to change the layout
        for (side in listOf(-1, 1)) {
            val x = b.centerX() + side * (b.width() * 0.236f + 13 * dp); val y = b.centerY()
            paint.pathEffect = CornerPathEffect(1.6f * dp)
            c.drawPath(Path().apply { moveTo(x + side * 4.2f * dp, y); lineTo(x - side * 3.4f * dp, y - 4.7f * dp); lineTo(x - side * 3.4f * dp, y + 4.7f * dp); close() }, paint)
            paint.pathEffect = null
        }
    }

    private fun fit(s: String, size: Float, max: Float) {
        paint.textSize = size
        val w = paint.measureText(shape(s))
        if (w > max) paint.textSize = size * max / w
    }

    private fun find(x: Float, y: Float): Placed? {
        val r = rows.getOrNull((y / rowHeight).toInt().coerceIn(0, rows.size - 1)) ?: return null
        return r.minByOrNull { maxOf(it.box.left - x, x - it.box.right, 0f) }
    }

    private fun popupOffset() = IntArray(2).also { a ->
        val mine = IntArray(2); getLocationInWindow(mine); popups.getLocationInWindow(a)
        a[0] = mine[0] - a[0]; a[1] = mine[1] - a[1]
    }
    private fun box(p: Placed) = RectF(p.box)

    private fun press(x: Float, y: Float, id: Int) {
        val p = find(x, y) ?: return
        active = p; pointer = id; consumed = false; startX = x; slide = 0f
        listener.onPressFeedback(p.key.kind)
        if (p.key.kind == Kind.TEXT) popups.showPreview(if (shift != Shift.OFF) p.key.shiftLabel else p.key.label, box(p), popupOffset())
        if (p.key.kind == Kind.DELETE) listener.onKey(p.key, false)
        handler.postDelayed(longPress, if (p.key.kind == Kind.DELETE) 400 else HOLD)
        invalidate()
    }

    /** Ends the press, typing the key unless it already did something. */
    private fun finish() {
        val p = active ?: return
        val picked = popups.chosen()
        val choosing = popups.choosing
        val done = consumed || p.key.kind == Kind.DELETE
        val slid = if (p.key.kind == Kind.SPACE && kotlin.math.abs(slide) >= SLIDE * dp) (if (slide < 0) 1 else -1) else 0
        release()
        if (slid != 0) { listener.onSlideSpace(slid); return }
        if (choosing) { if (picked != null) listener.onChoice(picked) }
        else if (!done) listener.onKey(p.key, shift != Shift.OFF)
    }

    private fun release() {
        handler.removeCallbacksAndMessages(null)
        active = null; pointer = -1; slide = 0f
        popups.hideSoon()
        invalidate()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val i = e.actionIndex
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> { finish(); press(e.getX(i), e.getY(i), e.getPointerId(i)) }
            MotionEvent.ACTION_MOVE -> {
                val at = e.findPointerIndex(pointer)
                val p = active
                if (at < 0 || p == null) return true
                val x = e.getX(at); val y = e.getY(at)
                when {
                    popups.choosing -> popups.moveTo(x + popupOffset()[0])
                    p.key.kind == Kind.SPACE -> {
                        slide = x - startX
                        if (kotlin.math.abs(slide) > 12 * dp) { handler.removeCallbacks(longPress); consumed = true }
                        if (consumed) invalidate() else slide = 0f
                    }
                    p.key.kind == Kind.TEXT && !RectF(p.box).apply { inset(-10 * dp, -14 * dp) }.contains(x, y) -> {
                        val next = find(x, y)
                        if (next != null && next.key.kind == Kind.TEXT && next !== p) {
                            handler.removeCallbacks(longPress)
                            active = next
                            popups.showPreview(if (shift != Shift.OFF) next.key.shiftLabel else next.key.label, box(next), popupOffset())
                            handler.postDelayed(longPress, HOLD)
                            invalidate()
                        }
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> if (e.getPointerId(i) == pointer) finish()
            MotionEvent.ACTION_CANCEL -> release()
        }
        return true
    }

    override fun onDetachedFromWindow() { release(); super.onDetachedFromWindow() }

    private companion object { const val SLIDE = 42; const val FOOT = 1.5f; const val HOLD = 290L
        // Sizes of letters, and how far below the top of its key each line of text stands, in dp.
        const val LABEL = 24f; const val LINE = 36f; const val SMALL = 14.6f; const val SMALL_LINE = 32.7f
        const val BN_LABEL = 22.8f; const val BN_LINE = 34.6f; const val BN_SMALL = 15.2f; const val BN_SMALL_LINE = 33f
        const val HINT = 13.5f; const val BN_HINT = 13f; const val HINT_LINE = 15.5f; const val BN_HINT_LINE = 11.8f; const val HINT_RIGHT = 1.7f; const val BN_HINT_RIGHT = 2.4f
        const val BN_SPACE = 16.6f; const val SPACE_LINE = 32.2f
        // Where single signs stand off the middle of the key: right and down.
        val NUDGE = mapOf(
            "।" to (1.3f to 1f), "আ" to (0.8f to 0f), "◌া" to (-3.5f to 0f), "◌ি" to (2.3f to 0f), "◌ী" to (-2.9f to 0f), "◌ু" to (3f to 0f),
            "◌ূ" to (-3.5f to 0f), "◌ৃ" to (1.8f to 0f), "◌ে" to (3.2f to 0f), "◌ো" to (0.7f to 0f), "◌্" to (-2.3f to 2.2f),
        )
        val MEDIUM: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }

    /** For tests: the middle of the key with this label. */
    fun centerOf(label: String): Pair<Float, Float>? =
        rows.flatten().firstOrNull { it.key.label == label }?.box?.let { it.centerX() to it.centerY() }
}

/** A lone vowel sign normally gets a dotted circle; a no-break space in front carries it without one.
 * The joiner before that keeps the line on top of ে, which Bangla drops at the start of a word. */
internal fun shape(s: String) = s.replace("◌", "\u200c\u00a0")

/** Draws key previews and long-press choices above everything else; never takes touches itself. */
@SuppressLint("ViewConstructor")
class PopupLayer(context: Context, private val theme: Theme) : View(context) {
    private val dp = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private var items: List<Pair<String, String>> = emptyList()
    private var boxes: List<RectF> = emptyList()
    private var selected = 0
    var choosing = false; private set

    fun showPreview(label: String, key: RectF, offset: IntArray) {
        choosing = false; items = listOf(label to label); selected = -1
        removeCallbacks(gone)
        place(key, offset, key.width() * 1.12f)
    }

    fun showChoices(more: List<Pair<String, String>>, key: RectF, offset: IntArray) {
        removeCallbacks(gone)
        choosing = true; items = more
        place(key, offset, minOf(46 * dp, (width - 8 * dp) / more.size))
        // The first choice goes right above the finger, wherever the popup had to move to fit;
        // the rest follow to its right, then to its left.
        val finger = key.centerX() + offset[0]
        val slot = boxes.indices.minByOrNull { kotlin.math.abs(boxes[it].centerX() - finger) } ?: 0
        val order = (slot until more.size) + (slot - 1 downTo 0)
        items = more.indices.map { more[order.indexOf(it)] }
        selected = slot
        invalidate()
    }

    private fun place(key: RectF, offset: IntArray, w: Float) {
        val h = (if (choosing) 50 else 58) * dp
        val top = maxOf(0f, key.top + offset[1] - h + (if (choosing) 2 else 6) * dp)
        val total = w * items.size
        val left = (key.centerX() + offset[0] - w / 2).coerceIn(4 * dp, maxOf(4 * dp, width - total - 4 * dp))
        boxes = items.indices.map { RectF(left + it * w, top, left + (it + 1) * w, top + h) }
        invalidate()
    }

    fun moveTo(x: Float) {
        val i = boxes.indices.minByOrNull { kotlin.math.abs(boxes[it].centerX() - x) } ?: return
        if (i != selected) { selected = i; invalidate() }
    }

    fun chosen() = if (choosing) items.getOrNull(selected)?.second else null
    private val gone = Runnable { hide() }

    /** A plain preview stays just long enough to be seen after a fast tap. */
    fun hideSoon() { if (choosing) hide() else { removeCallbacks(gone); postDelayed(gone, 70) } }

    fun hide() { choosing = false; items = emptyList(); boxes = emptyList(); invalidate() }

    private fun drawPreview(c: Canvas, b: RectF, s: String) {
        val neck = 9 * dp
        val p = Path().apply {
            moveTo(b.left + 3 * dp, b.top); lineTo(b.right - 3 * dp, b.top); quadTo(b.right, b.top, b.right, b.top + 3 * dp)
            lineTo(b.right, b.bottom - neck); lineTo(b.centerX() + 5 * dp, b.bottom); lineTo(b.centerX() - 5 * dp, b.bottom)
            lineTo(b.left, b.bottom - neck); lineTo(b.left, b.top + 3 * dp); quadTo(b.left, b.top, b.left + 3 * dp, b.top); close()
        }
        paint.color = theme.preview
        paint.setShadowLayer(4 * dp, 0f, 2 * dp, 0x66000000); c.drawPath(p, paint); paint.clearShadowLayer()
        paint.color = theme.text; paint.typeface = Typeface.DEFAULT_BOLD; paint.textSize = 31 * dp
        val w = paint.measureText(s); if (w > b.width() - 6 * dp) paint.textSize *= (b.width() - 6 * dp) / w
        c.drawText(s, b.centerX(), b.centerY() - neck / 2 - (paint.ascent() + paint.descent()) / 2, paint)
        paint.typeface = Typeface.DEFAULT
    }

    override fun onDraw(c: Canvas) {
        if (boxes.isEmpty()) return
        if (!choosing) { drawPreview(c, boxes[0], shape(items[0].first)); return }
        val all = RectF(boxes.first()).apply { union(boxes.last()) }
        paint.color = theme.popup
        paint.setShadowLayer(5 * dp, 0f, 2 * dp, 0x55000000)
        c.drawRoundRect(all, 9 * dp, 9 * dp, paint)
        paint.clearShadowLayer()
        boxes.forEachIndexed { i, b ->
            val on = choosing && i == selected
            if (on) { paint.color = theme.accent; c.drawRoundRect(RectF(b).apply { inset(3 * dp, 3 * dp) }, 7 * dp, 7 * dp, paint) }
            paint.color = if (on) theme.onAccent else theme.text
            paint.textSize = (if (choosing) 22 else 26) * dp
            val s = shape(items[i].first)
            val w = paint.measureText(s)
            if (w > b.width() - 6 * dp) paint.textSize *= (b.width() - 6 * dp) / w
            c.drawText(s, b.centerX(), b.centerY() - (paint.ascent() + paint.descent()) / 2, paint)
        }
    }
}

/** The font of Bangla letters on the keys, the same on every phone. */
private var loaded: Typeface? = null
fun banglaFont(c: android.content.Context): Typeface = loaded ?: runCatching { Typeface.createFromAsset(c.applicationContext.assets, "SolaimanLipi.ttf") }.getOrDefault(Typeface.DEFAULT).also { loaded = it }
