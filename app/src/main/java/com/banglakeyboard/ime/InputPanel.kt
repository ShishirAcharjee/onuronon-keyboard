package com.banglakeyboard.ime

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import com.banglakeyboard.R

/** The whole keyboard window: a bar with suggestions or tools; keys, emoji, clipboard and so on below. */
@SuppressLint("ViewConstructor")
class InputPanel(context: Context, private val theme: Theme, keys: KeyboardView.Listener, private val actions: Actions) : FrameLayout(context) {
    enum class Edit { LEFT, RIGHT, UP, DOWN, START, END, SELECT, ALL, CUT, COPY, PASTE }
    interface Actions {
        fun onSuggestion(text: String)
        fun onForget(text: String)
        fun onPaste(text: String)
        fun onEmoji(text: String)
        fun onDelete()
        /** Returns whether moving the cursor now selects text. */
        fun onEdit(e: Edit): Boolean
        fun onMode(mode: Mode)
        fun onVoice()
        fun onTheme()
        fun onOtherKeyboards()
        fun onSettings()
        fun clips(): ClipStore
    }

    private val dp = resources.displayMetrics.density
    private fun px(v: Int) = (v * dp).toInt()
    private val popups = PopupLayer(context, theme)
    val keyboard = KeyboardView(context, theme, popups, keys)
    private val strip = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private val scroller = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; isFillViewport = true; addView(strip, MATCH_PARENT, MATCH_PARENT) }
    private val body = FrameLayout(context)
    private val toolIcons = ArrayList<Pair<String, ImageView>>()
    private val tools = LinearLayout(context).apply {
        fun tool(panelName: String, id: Int, name: String, tap: () -> Unit) {
            val v = icon(id, name) { if (panelName.isNotEmpty() && panel == panelName) showKeys() else tap() }
            toolIcons.add(panelName to v); addView(v, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
        }
        tool("emoji", R.drawable.k_emoji, "Emoji") { showEmoji() }
        tool("clips", R.drawable.k_clipboard, "Clipboard") { allRecent = false; showClips() }
        tool("edit", R.drawable.k_edit, "Move and select") { showEdit() }
        tool("menu", R.drawable.k_keyboard, "Layouts") { showMenu() }
        tool("", R.drawable.k_theme, "Dark or light") { actions.onTheme() }
        tool("", R.drawable.k_more, "Settings") { actions.onSettings() }
    }
    private val toggle: ImageView = icon(R.drawable.k_tools, "Show tools or suggestions") { if (panel.isNotEmpty()) showKeys(); swapTools() }
    private var panel = ""
    private var toolsShown = false

    init {
        setBackgroundColor(theme.bar)
        val bar = LinearLayout(context).apply {
            addView(toggle, px(BUTTON), MATCH_PARENT)
            addView(FrameLayout(context).apply { addView(scroller, MATCH_PARENT, MATCH_PARENT); addView(tools, MATCH_PARENT, MATCH_PARENT) }, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
            addView(icon(R.drawable.k_mic, "Voice typing") { actions.onVoice() }.apply { setColorFilter(theme.text) }, px(BUTTON), MATCH_PARENT)
        }
        body.addView(keyboard, MATCH_PARENT, WRAP_CONTENT)
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(bar, MATCH_PARENT, px(42)); addView(body, MATCH_PARENT, WRAP_CONTENT)
        }, MATCH_PARENT, WRAP_CONTENT)
        addView(popups, MATCH_PARENT, MATCH_PARENT)
        showTools(true)
        // Stay clear of the navigation bar on phones that draw it over the keyboard.
        setOnApplyWindowInsetsListener { v, insets ->
            @Suppress("DEPRECATION") v.setPadding(0, 0, 0, insets.systemWindowInsetBottom); insets
        }
    }

    override fun onMeasure(w: Int, h: Int) {
        // The popup layer should match the keyboard's height, not stretch it.
        val column = getChildAt(0)
        super.onMeasure(w, h)
        popups.measure(
            MeasureSpec.makeMeasureSpec(measuredWidth, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(column.measuredHeight, MeasureSpec.EXACTLY),
        )
        setMeasuredDimension(measuredWidth, column.measuredHeight + paddingBottom)
    }

    private fun ripple(fill: Int, radius: Float = 6f) = RippleDrawable(
        ColorStateList.valueOf(theme.pressed), GradientDrawable().apply { setColor(fill); cornerRadius = radius * dp },
        GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = radius * dp },
    )

    private fun icon(id: Int, name: String, tap: () -> Unit) = ImageView(context).apply {
        setImageResource(id); setColorFilter(theme.icon); contentDescription = name; scaleType = ImageView.ScaleType.CENTER
        background = ripple(Color.TRANSPARENT); setOnClickListener { tap() }
    }

    /** The button turns once around while tools and suggestions slide past each other. */
    private fun swapTools() {
        val on = !toolsShown
        showTools(on)
        val way = if (on) 1 else -1
        toggle.animate().rotation(360f * way).setDuration(SPIN).setInterpolator(EASE).withEndAction { toggle.rotation = 0f }
        val (new, old) = if (on) tools to scroller else scroller to tools
        new.alpha = 0f; new.translationX = -24 * dp * way
        new.animate().alpha(1f).translationX(0f).setDuration(SWAP).setInterpolator(EASE)
        old.visibility = VISIBLE
        old.animate().alpha(0f).translationX(24 * dp * way).setDuration(SWAP / 2).setInterpolator(EASE).withEndAction { rest(old); old.visibility = INVISIBLE }
    }

    private fun rest(v: View) { v.animate().cancel(); v.alpha = 1f; v.translationX = 0f }

    fun showTools(on: Boolean) {
        // Typing may call this halfway through the animation: what it asks for shows at once.
        if (on != toolsShown) { rest(tools); rest(scroller); toggle.animate().cancel(); toggle.rotation = 0f }
        toolsShown = on
        tools.visibility = if (on) VISIBLE else INVISIBLE; scroller.visibility = if (on) INVISIBLE else VISIBLE
    }

    private var offered: List<String> = emptyList()

    /** Three equal slots with the best in the middle; the rest are a swipe away. */
    fun setSuggestions(list: List<String>) {
        if (list == offered && strip.childCount > 0) return
        offered = list
        strip.removeAllViews(); scroller.scrollTo(0, 0)
        val order = (if (list.size < 2) listOf("") + list else listOf(list[1], list[0]) + list.drop(2)).let { it + List(maxOf(0, 3 - it.size)) { "" } }
        val room = resources.displayMetrics.widthPixels - 2 * px(BUTTON)
        val middle = (room * 0.36f).toInt(); val side = (room - middle) / 2
        order.forEachIndexed { i, s ->
            val cell = FrameLayout(context)
            if (s.isNotEmpty()) cell.addView(TextView(context).apply {
                text = s; textSize = 18f; maxLines = 1; gravity = Gravity.CENTER; setTextColor(theme.suggestion)
                shrinkToFit(this)
                setPadding(px(4), 0, px(4), 0); background = ripple(Color.TRANSPARENT)
                setOnClickListener { actions.onSuggestion(s) }
                setOnLongClickListener { actions.onForget(s); true }
            }, MATCH_PARENT, MATCH_PARENT)
            if (i > 0) cell.addView(View(context).apply { setBackgroundColor(theme.divider) }, LayoutParams(px(1), px(31), Gravity.CENTER_VERTICAL or Gravity.START))
            if (i == 1 && list.size > 3) cell.addView(label("•••", 9f, theme.text), LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
            strip.addView(cell, LinearLayout.LayoutParams(if (i == 1) middle else side, MATCH_PARENT))
        }
    }

    private fun shrinkToFit(v: TextView) {
        if (android.os.Build.VERSION.SDK_INT >= 26) v.setAutoSizeTextTypeUniformWithConfiguration(11, 18, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
    }

    private companion object { const val BUTTON = 36; const val FEW = 6; val BANGLA = Regex("[\u0964\u0965\u0980-\u09ff\u200c\u200d]+"); const val SWAP = 240L; const val SPIN = 380L; val EASE = android.view.animation.PathInterpolator(0.35f, 0f, 0.2f, 1f) }

    /** Best first. */
    fun suggestions(): List<String> = offered

    // ---- panels in place of the keys

    private fun show(name: String, view: View) {
        panel = name
        while (body.childCount > 1) body.removeViewAt(1)
        keyboard.visibility = INVISIBLE
        // Exactly as tall as the keys, so the window does not jump; longer lists scroll.
        body.addView(view, MATCH_PARENT, keyboard.measuredHeight)
        mark()
    }

    fun showKeys() {
        panel = ""
        while (body.childCount > 1) body.removeViewAt(1)
        keyboard.visibility = VISIBLE
        mark()
    }

    private fun mark() = toolIcons.forEach { (name, v) -> v.setColorFilter(if (name.isNotEmpty() && name == panel) theme.accent else theme.icon) }

    private fun label(s: String, size: Float = 16f, color: Int = theme.text) = TextView(context).apply { text = s; textSize = size; setTextColor(color) }

    private fun button(s: String, tap: () -> Unit) = label(s, 16f).apply {
        typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER; background = ripple(theme.specialKey, 3f); setOnClickListener { tap() }
    }

    private fun page(fill: LinearLayout.() -> Unit) = ScrollView(context).apply {
        setBackgroundColor(theme.panel)
        addView(LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(px(8), px(2), px(8), px(8)); fill() }, MATCH_PARENT, WRAP_CONTENT)
    }

    /** Repeats while held, like the delete key. */
    @SuppressLint("ClickableViewAccessibility")
    private fun View.repeating(act: () -> Unit): View {
        val again = object : Runnable { override fun run() { act(); postDelayed(this, 60) } }
        setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { v.isPressed = true; act(); postDelayed(again, 400) }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { v.isPressed = false; removeCallbacks(again) }
            }
            true
        }
        addOnAttachStateChangeListener(object : OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) { v.removeCallbacks(again) }
        })
        return this
    }

    // ---- emoji

    fun showEmoji() {
        val prefs = Prefs(context)
        val groups = Emoji.groups(context)
        val grid = GridView(context).apply {
            numColumns = GridView.AUTO_FIT; columnWidth = px(44); stretchMode = GridView.STRETCH_COLUMN_WIDTH
            isVerticalScrollBarEnabled = false; selector = ripple(Color.TRANSPARENT)
        }
        val tabs = ArrayList<TextView>()
        fun open(i: Int) {
            val items = if (i == 0) prefs.recentEmoji else groups[i - 1].items
            tabs.forEachIndexed { t, v -> v.background = ripple(if (t == i) theme.card else Color.TRANSPARENT); v.alpha = if (t == i) 1f else 0.6f }
            grid.adapter = EmojiGrid(items)
        }
        val row = LinearLayout(context)
        (listOf("🕒") + groups.map { it.tab }).forEachIndexed { i, t ->
            val v = label(t, 17f).apply { gravity = Gravity.CENTER; contentDescription = "Emoji group ${i + 1}"; setOnClickListener { open(i) } }
            tabs.add(v); row.addView(v, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
        }
        val bottom = LinearLayout(context).apply {
            setPadding(px(3), px(3), px(3), px(3))
            addView(button(if (prefs.mode.isBangla) "কখগ" else "ABC") { showKeys() }, px(50), MATCH_PARENT)
            addView(row, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
            addView(icon(R.drawable.k_backspace, "Delete") {}.repeating(actions::onDelete), px(50), MATCH_PARENT)
        }
        show("emoji", LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(theme.panel)
            addView(grid, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f)); addView(bottom, MATCH_PARENT, px(46))
        })
        open(if (prefs.recentEmoji.isEmpty()) 1 else 0)
    }

    private fun pick(e: String) {
        val prefs = Prefs(context)
        prefs.recentEmoji = (listOf(e) + prefs.recentEmoji.filter { it != e }).take(40)
        actions.onEmoji(e)
    }

    private inner class EmojiGrid(val items: List<String>) : BaseAdapter() {
        override fun getCount() = items.size
        override fun getItem(i: Int) = items[i]
        override fun getItemId(i: Int) = i.toLong()
        override fun getView(i: Int, old: View?, parent: ViewGroup): View = (old as? TextView ?: label("", 26f).apply {
            gravity = Gravity.CENTER; height = px(46); setTextColor(theme.text); background = ripple(Color.TRANSPARENT)
        }).apply {
            val e = items[i]
            text = e
            setOnClickListener { pick(e) }
            setOnLongClickListener { v -> tones(v, e) }
        }
    }

    private fun tones(at: View, e: String): Boolean {
        val all = Emoji.tones(e)
        if (all.isEmpty()) return false
        val row = LinearLayout(context).apply { background = ripple(theme.popup); setPadding(px(4), px(4), px(4), px(4)) }
        val w = PopupWindow(row, WRAP_CONTENT, WRAP_CONTENT, false).apply { isOutsideTouchable = true; elevation = 6 * dp }
        for (t in listOf(e) + all) row.addView(label(t, 26f).apply { gravity = Gravity.CENTER; setOnClickListener { w.dismiss(); pick(t) } }, px(44), px(46))
        w.showAsDropDown(at, 0, -2 * at.height)
        return true
    }

    // ---- moving the cursor, selecting, copying

    private fun showEdit() {
        lateinit var select: TextView
        fun act(e: Edit) { val on = actions.onEdit(e); select.setTextColor(if (on) theme.accent else theme.text) }
        fun cell(v: View) = LinearLayout.LayoutParams(0, MATCH_PARENT, 1f).apply { setMargins(px(3), px(3), px(3), px(3)) }.also { v.layoutParams = it }
        fun arrow(id: Int, name: String, e: Edit) = icon(id, name) {}.apply { background = ripple(theme.card, 3f) }.repeating { act(e) }
        fun text(s: String, e: Edit) = button(s) { act(e) }
        select = button("সিলেক্ট") { act(Edit.SELECT) }
        val rows = listOf(
            listOf(text("শুরুতে", Edit.START), arrow(R.drawable.k_up, "Up", Edit.UP), text("শেষে", Edit.END)),
            listOf(arrow(R.drawable.k_left, "Left", Edit.LEFT), select, arrow(R.drawable.k_right, "Right", Edit.RIGHT)),
            listOf(text("সব সিলেক্ট", Edit.ALL), arrow(R.drawable.k_down, "Down", Edit.DOWN), icon(R.drawable.k_backspace, "Delete") {}.apply { background = ripple(theme.specialKey, 3f) }.repeating(actions::onDelete)),
            listOf(text("কাট", Edit.CUT), text("কপি", Edit.COPY), text("পেস্ট", Edit.PASTE)),
        )
        show("edit", LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(theme.panel)
            for (r in rows) addView(LinearLayout(context).apply { r.forEach { cell(it); addView(it) } }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        })
    }

    // ---- clipboard

    fun refreshClips() { if (panel == "clips") showClips() }

    private var allRecent = false
    private var clipScroll: ScrollView? = null

    /** Recent clips, then pinned ones, each in two columns of cards. A tap pastes; holding a card offers to pin or delete it. */
    private fun showClips() {
        val store = actions.clips()
        store.expire()
        val gap = px(10)
        val w = ((if (keyboard.measuredWidth > 0) keyboard.measuredWidth else resources.displayMetrics.widthPixels) - 3 * gap) / 2
        var open: View? = null
        fun show(buttons: View?) {
            open?.visibility = GONE; open = buttons
            buttons?.apply { visibility = VISIBLE; alpha = 0f; animate().alpha(1f).setDuration(120) }
        }
        fun card(c: Clip): View {
            val card = FrameLayout(context).apply { background = ripple(theme.card, 4f); contentDescription = c.text.take(300) }
            card.addView(label("").apply {
                text = even(c.text.take(300)); maxLines = 5; ellipsize = TextUtils.TruncateAt.END; setPadding(px(10), px(11), px(10), px(10))
            }, MATCH_PARENT, WRAP_CONTENT)
            val buttons = LinearLayout(context).apply {
                background = ripple(theme.popup, 4f); visibility = GONE
                addView(icon(R.drawable.k_pin, if (c.pinned) "Unpin" else "Pin") { store.togglePin(c); showClips() }.apply { if (c.pinned) setColorFilter(theme.accent) }, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
                addView(icon(R.drawable.k_delete, "Delete") { store.remove(c); showClips() }, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
            }
            card.setOnClickListener { if (open != null) show(null) else actions.onPaste(c.text) }
            card.setOnLongClickListener { show(buttons); true }
            card.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            card.addView(buttons, MATCH_PARENT, card.measuredHeight)
            return card
        }
        fun cards(list: List<Clip>) = LinearLayout(context).apply {
            val columns = List(2) { LinearLayout(context).apply { orientation = LinearLayout.VERTICAL } }
            val tall = IntArray(2)
            for (c in list) {
                val v = card(c); val to = if (tall[0] <= tall[1]) 0 else 1
                tall[to] += v.measuredHeight + gap
                columns[to].addView(v, LinearLayout.LayoutParams(w, WRAP_CONTENT).apply { bottomMargin = gap })
            }
            addView(columns[0], w, WRAP_CONTENT); addView(columns[1], LinearLayout.LayoutParams(w, WRAP_CONTENT).apply { leftMargin = gap })
        }
        /** A sign and a line across; [more] opens or closes the rest of a long section. */
        fun heading(id: Int, name: String, more: Boolean) = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL; contentDescription = name
            addView(ImageView(context).apply { setImageResource(id); setColorFilter(theme.faint) }, px(15), px(15))
            addView(View(context).apply { setBackgroundColor(theme.card) }, LinearLayout.LayoutParams(0, px(1), 1f).apply { leftMargin = px(8) })
            if (more) addView(icon(if (allRecent) R.drawable.k_up else R.drawable.k_down, if (allRecent) "Fewer" else "More") { allRecent = !allRecent; showClips() }, px(44), MATCH_PARENT)
        }
        val (pinned, recent) = store.items.partition { it.pinned }
        val before = clipScroll?.takeIf { panel == "clips" }?.scrollY ?: 0
        clipScroll = null
        show("clips", if (store.items.isEmpty()) ImageView(context).apply {
            setBackgroundColor(theme.panel); setImageResource(R.drawable.k_clipboard); setColorFilter(theme.card); scaleType = ImageView.ScaleType.CENTER; contentDescription = "Nothing copied"
        } else ScrollView(context).apply {
            setBackgroundColor(theme.panel); isVerticalScrollBarEnabled = false
            clipScroll = this
            // Stay where you were after pinning or deleting.
            if (before > 0) addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
                override fun onLayoutChange(v: View, l: Int, t: Int, r: Int, b: Int, ol: Int, ot: Int, or: Int, ob: Int) { removeOnLayoutChangeListener(this); scrollTo(0, before) }
            })
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL; setPadding(gap, 0, gap, 0)
                fun section(id: Int, name: String, list: List<Clip>, more: Boolean) {
                    if (list.isEmpty()) return
                    addView(heading(id, name, more), MATCH_PARENT, px(34)); addView(cards(list), MATCH_PARENT, WRAP_CONTENT)
                }
                section(R.drawable.k_recent, "Recent", if (allRecent) recent else recent.take(FEW), recent.size > FEW)
                section(R.drawable.k_pin, "Pinned", pinned, false)
            }, MATCH_PARENT, WRAP_CONTENT)
        })
    }

    /** Bangla in the keys' own font, and every line equally tall whatever its script. */
    @Suppress("DEPRECATION")
    private fun even(s: String): CharSequence = android.text.SpannableString(s).apply {
        for (m in BANGLA.findAll(s)) setSpan(Font(banglaFont(context)), m.range.first, m.range.last + 1, 0)
        setSpan(Lines(resources.displayMetrics.scaledDensity), 0, length, 0)
    }

    private class Font(val face: Typeface) : android.text.style.MetricAffectingSpan() {
        override fun updateMeasureState(p: android.text.TextPaint) { p.typeface = face }
        override fun updateDrawState(p: android.text.TextPaint) { p.typeface = face }
    }

    private class Lines(val sp: Float) : android.text.style.LineHeightSpan {
        override fun chooseHeight(t: CharSequence, start: Int, end: Int, top: Int, v: Int, f: android.graphics.Paint.FontMetricsInt) {
            f.ascent = (-18.5f * sp).toInt(); f.descent = f.ascent + (25.5f * sp).toInt(); f.top = f.ascent; f.bottom = f.descent
        }
    }

    fun showMenu(): Unit = show("menu", page {
        val current = Prefs(context).mode
        addView(label("লেআউট (স্পেসবার ডানে-বামে টেনেও বদলানো যায়)", 13f, theme.faint).apply { setPadding(px(4), px(6), 0, px(6)) })
        fun item(s: String, on: Boolean, tap: () -> Unit) = addView(label(if (on) "✓  $s" else s, 16f, if (on) theme.accent else theme.text).apply {
            background = ripple(theme.card); gravity = Gravity.CENTER_VERTICAL; setPadding(px(14), 0, px(14), 0); setOnClickListener { tap() }
        }, LinearLayout.LayoutParams(MATCH_PARENT, px(44)).apply { bottomMargin = px(5) })
        for (m in Mode.entries) item(m.title, m == current) { actions.onMode(m) }
        item("অন্য কিবোর্ড", false, actions::onOtherKeyboards)
    })
}
