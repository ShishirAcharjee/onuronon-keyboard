package com.banglakeyboard

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.text.InputType
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.widget.EditText
import com.banglakeyboard.engine.Engine
import com.banglakeyboard.engine.UserModel
import com.banglakeyboard.engine.canon
import com.banglakeyboard.ime.*
import com.banglakeyboard.ui.MainActivity
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration

/** Drives the real keyboard by touching its keys, typing into a real text field. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xhdpi")
class KeyboardTest {
    class TestService : BanglaImeService() {
        var ic: InputConnection? = null
        var info: EditorInfo? = null
        override fun getCurrentInputConnection() = ic
        override fun getCurrentInputEditorInfo() = info
    }

    private val app: Context get() = RuntimeEnvironment.getApplication()
    private lateinit var service: TestService
    private lateinit var field: EditText
    private lateinit var panel: InputPanel
    private var sel = 0 to 0

    @Before fun start() {
        BanglaImeService.engine = Engine({ app.assets.open(it) }, UserModel())
        service = Robolectric.buildService(TestService::class.java).create().get()
        panel = service.onCreateInputView() as InputPanel
        open(InputType.TYPE_CLASS_TEXT)
    }

    private fun layout(v: View) {
        val w = app.resources.displayMetrics.widthPixels
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(3000, View.MeasureSpec.AT_MOST))
        v.layout(0, 0, v.measuredWidth, v.measuredHeight)
    }

    private fun open(type: Int, options: Int = 0) {
        field = EditText(app).apply { inputType = type; imeOptions = options }
        val info = EditorInfo()
        service.ic = field.onCreateInputConnection(info); service.info = info
        sel = 0 to 0
        service.onStartInput(info, false); service.onStartInputView(info, false)
        layout(panel)
    }

    /** What Android reports to a keyboard after each change. */
    private fun sync() {
        val e = field.text; val now = field.selectionStart to field.selectionEnd
        if (now != sel) service.onUpdateSelection(sel.first, sel.second, now.first, now.second, BaseInputConnection.getComposingSpanStart(e), BaseInputConnection.getComposingSpanEnd(e))
        sel = now
        layout(panel)
    }

    private fun touch(action: Int, x: Float, y: Float) { val t = android.os.SystemClock.uptimeMillis(); MotionEvent.obtain(t, t, action, x, y, 0).let { panel.keyboard.onTouchEvent(it); it.recycle() } }
    private fun at(label: String) = panel.keyboard.centerOf(label) ?: error("no key $label")
    private fun tap(label: String) { val (x, y) = at(label); touch(MotionEvent.ACTION_DOWN, x, y); touch(MotionEvent.ACTION_UP, x, y); sync() }
    private fun hold(label: String, slide: Float = 0f) {
        val (x, y) = at(label); touch(MotionEvent.ACTION_DOWN, x, y)
        shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(350))
        if (slide != 0f) touch(MotionEvent.ACTION_MOVE, x + slide * app.resources.displayMetrics.density, y)
        snap?.let { shot(panel, it); snap = null }
        touch(MotionEvent.ACTION_UP, x + slide, y); sync()
    }
    private fun slideSpace(dx: Int) {
        val (x, y) = at(" "); val d = app.resources.displayMetrics.density
        touch(MotionEvent.ACTION_DOWN, x, y); for (i in 1..5) touch(MotionEvent.ACTION_MOVE, x + dx * d * i / 5, y)
        snap?.let { shot(panel, it); snap = null }
        touch(MotionEvent.ACTION_UP, x + dx * d, y); sync()
    }
    private fun find(name: String) = ArrayList<View>().also { panel.findViewsWithText(it, name, View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION) }[0]
    private var snap: String? = null
    private fun type(s: String) { for (c in s) when { c == ' ' -> tap(" "); c.isUpperCase() -> { tap("⇧"); tap(c.lowercase()) }; else -> tap(c.toString()) } }
    private val text get() = canon(field.text.toString())
    private fun check(want: String) = assertEquals(canon(want), text)

    private fun shot(v: View, name: String) {
        val dir = System.getenv("BK_SHOTS") ?: return
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); v.draw(Canvas(b))
        File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun phoneticSentence() {
        type("ami banglay likh"); shot(panel, "phonetic")
        type("i"); tap("।"); check("আমি বাংলায় লিখি।")
        tap("⌫"); check("আমি বাংলায় লিখি"); type(" "); type("ami"); tap("⌫"); tap("⌫"); tap("⌫"); check("আমি বাংলায় লিখি ")
    }

    /** What is on screen is only ever what the letters spell; guesses stay in the bar. */
    @Test fun textIsExactlyWhatIsTyped() {
        type("a"); check("আ"); type("c"); check("আচ"); type("h"); check("আছ"); type("i"); check("আছি")
        assertFalse(canon("আছি") in panel.suggestions())
        shot(panel, "exact"); tap(" "); check("আছি "); tap("।"); check("আছি। "); assertEquals(0, panel.suggestions().size); shot(panel, "blank")
        tap(" "); check("আছি। ")
        open(InputType.TYPE_CLASS_TEXT); type("bidz"); check("বিদ্য"); type("uTH"); check("বিদ্যুৎ")
        open(InputType.TYPE_CLASS_TEXT); type("offi"); assertTrue(panel.suggestions().toString(), canon("অফিস") in panel.suggestions().take(3))
        open(InputType.TYPE_CLASS_TEXT); type("caT"); field.setSelection(2); sync(); field.setSelection(3); sync(); type("a"); check("চাটা")
    }

    /** The paragraph from the recordings, with the letters an Avro typist uses. */
    @Test fun wholeParagraph() {
        type("ami valO achi"); tap("।"); type(" tumi kemon achO"); hold("j"); type(" gotokal brriShTir modhze ofis theke baRi firte rat "); hold("o"); type("Ta beje gel"); tap("।")
        type(" hoThaTH rastay rohimer soNgge dekha"); tap(","); type(" se bolol"); tap(","); type(" ca"); service.onMode(Mode.PROBHAT); layout(panel); tap("⇧"); tap("◌্")
        service.onMode(Mode.PHONETIC); layout(panel); type("dTa aj khuboi sundor "); hold("h"); type(" ma amar jonzo gorom bhat ar ilish mach ranna korechil "); tap("।")
        type("bidzuTH chil na")
        check("আমি ভালো আছি। তুমি কেমন আছো? গতকাল বৃষ্টির মধ্যে অফিস থেকে বাড়ি ফিরতে রাত ৯টা বেজে গেল। হঠাৎ রাস্তায় রহিমের সঙ্গে দেখা, সে বলল, চাঁদটা আজ খুবই সুন্দর! মা আমার জন্য গরম ভাত আর ইলিশ মাছ রান্না করেছিল। বিদ্যুৎ ছিল না")
    }

    @Test fun casualSpellingsCanBeReplaced() {
        Prefs(app).smart = true; type("valo "); check("ভালো "); Prefs(app).smart = false; type("valo "); check("ভালো ভাল ")
    }

    @Test fun avroCapitalsAndLongPress() {
        type("Thik "); check("ঠিক "); type("kONo "); assertTrue(text, text.startsWith("ঠিক কোণ"))
        open(InputType.TYPE_CLASS_TEXT); type("ut"); tap("⌫"); hold("t", 46f); snap = "longpress"; hold("t", 46f * 3); assertTrue(text, text.isNotBlank())
        open(InputType.TYPE_CLASS_TEXT); type("ca"); hold("m", 46f); type("d "); check("চাঁদ ")
        open(InputType.TYPE_CLASS_TEXT); type("ami"); hold("n"); hold("q"); check("আমি:১"); hold("a"); check("আমি:১@")
    }

    @Test fun suggestionsAndSpacing() {
        type("tumi"); service.onSuggestion("তুমি"); sync(); check("তুমি "); tap("।"); check("তুমি। ")
        type(" ok"); service.onSuggestion("ok"); sync(); check("তুমি। ok ")
        assertTrue(panel.suggestions().size >= 3)
        open(InputType.TYPE_CLASS_TEXT); type("ami  "); check("আমি। ")
    }

    @Test fun fixedLayouts() {
        service.onMode(Mode.PROBHAT); layout(panel); for (k in listOf("আ", "ম", "◌ি")) tap(k); shot(panel, "probhat"); check("আমি"); tap(" "); check("আমি ")
        open(InputType.TYPE_CLASS_TEXT); service.onMode(Mode.NATIONAL); layout(panel); shot(panel, "national")
        for (k in listOf("ব", "◌া", "ক", "◌্", "য")) tap(k); check("বাক্য")
        // Deleting a sign and typing another keeps it on its letter.
        open(InputType.TYPE_CLASS_TEXT); for (k in listOf("ক", "◌ি", " ", "⌫", "⌫", "◌ু")) tap(k); check("কু")
        open(InputType.TYPE_CLASS_TEXT); service.onMode(Mode.BIJOY); layout(panel)
        for (k in listOf("◌ে", "দ", "⇧", "ম")) tap(k); shot(panel, "bijoy"); check("দেশ")
        open(InputType.TYPE_CLASS_TEXT); for (k in listOf("◌্", "◌া", "◌ি", "ম")) tap(k); check("আমি")
    }

    @Test fun englishAndSymbols() {
        slideSpace(60); assertEquals(Mode.ENGLISH, Prefs(app).mode); type("the cat"); check("the cat"); shot(panel, "english"); tap("?123"); tap("@"); check("the cat@"); shot(panel, "symbols")
        tap("= \\ <"); tap("√"); shot(panel, "more"); tap("ABC"); slideSpace(-60); type(" ami "); check("the cat@√ আমি ")
        tap("?123"); tap("৫"); tap("৳"); check("the cat@√ আমি ৫৳")
        hold("৳"); hold("*"); hold("-"); hold("("); hold(")"); hold("৭"); check("the cat@√ আমি ৫৳$★_<>7")
        open(InputType.TYPE_CLASS_TEXT); type("kemon achO kOthay mone"); tap("?123"); shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(200)); layout(panel); shot(panel, "numbers")
        open(InputType.TYPE_CLASS_TEXT); type("du"); tap("?123"); hold(":"); tap("ABC"); type("kh "); check("দুঃখ ")
    }

    @Test fun passwordsAreTypedPlainlyAndNeverLearned() {
        open(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        type("ami"); tap(" "); check("ami "); assertEquals(0, panel.suggestions().size)
        assertEquals(0, BanglaImeService.engine!!.user.count("ami"))
        open(InputType.TYPE_CLASS_TEXT); type("ami "); check("আমি ")
        open(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING); val n = BanglaImeService.engine!!.user.count("আমি"); type("ami "); assertEquals(n, BanglaImeService.engine!!.user.count("আমি"))
    }

    @Test fun movingTheCursorKeepsTheWord() {
        type("ami"); field.setSelection(1); sync(); type("k "); assertTrue(text, text.startsWith("আ") && text.endsWith("মি") && text.length > 3)
    }

    @Test fun wordDoesNotReturnAfterTheAppClearsItsText() {
        type("ami"); field.setText(""); sync(); check(""); type("tumi "); check("তুমি ")
    }

    @Test fun slidingTheSpaceBarChangesTheLayout() {
        type("ami"); snap = "slide"; slideSpace(-70); check("আমি"); assertEquals(Mode.PROBHAT, Prefs(app).mode)
        shot(panel, "probhat-empty"); tap("⇧"); shot(panel, "probhat-shift"); tap("⇧")
        val seen = (1..4).map { slideSpace(-70); Prefs(app).mode }
        assertEquals(listOf(Mode.NATIONAL, Mode.BIJOY, Mode.ENGLISH, Mode.PHONETIC), seen)
        slideSpace(70); assertEquals(Mode.ENGLISH, Prefs(app).mode); slideSpace(20); assertEquals(Mode.ENGLISH, Prefs(app).mode)
        check("আমি"); tap(" "); check("আমি ")
    }

    @Test fun rephOnNational() {
        service.onMode(Mode.NATIONAL); layout(panel); for (k in listOf("ক", "⇧", "◌ৃ", "ম")) tap(k); check("কর্ম")
    }

    @Test fun emoji() {
        shot(panel, "start"); type("ami "); tap("☺"); layout(panel); layout(panel); shot(panel, "emoji")
        assertTrue(Emoji.groups(app).sumOf { it.items.size } > 1000)
        for (e in listOf("😀", "👨‍👩‍👧", "🇧🇩", "👍🏽", "❤️")) {
            val before = text; service.onEmoji(e); sync(); assertEquals(before + e, text); service.onDelete(); sync(); assertEquals(e, before, text)
        }
        assertEquals(5, Emoji.tones("👍").size); assertEquals("👍🏽", Emoji.tones("👍")[2]); assertEquals(0, Emoji.tones("🍔").size)
        type("tumi"); service.onEmoji("😂"); sync(); check("আমি তুমি😂")
    }

    @Test fun cursorPanel() {
        type("ami "); find("Show tools or suggestions").performClick(); find("Move and select").performClick(); layout(panel); shot(panel, "edit")
        service.onEdit(InputPanel.Edit.ALL); sync(); assertEquals(0 to text.length, field.selectionStart to field.selectionEnd)
        assertTrue(service.onEdit(InputPanel.Edit.SELECT)); assertFalse(service.onEdit(InputPanel.Edit.SELECT))
        service.onDelete(); sync(); check("")
    }

    @Test fun clipboard() {
        inWindow()
        val cm = app.getSystemService(ClipboardManager::class.java)
        for (s in listOf("আমার ঠিকানা: ১২/৩ ঢাকা", "https://example.com/a", "দেখা হবে বিকেলে")) cm.setPrimaryClip(ClipData.newPlainText("", s))
        val secret = ClipData.newPlainText("", "hunter2"); secret.description.extras = android.os.PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }; cm.setPrimaryClip(secret)
        val store = service.clips(); assertEquals(3, store.items.size)
        store.togglePin(store.items[2]); assertTrue(store.items[0].pinned)
        find("Clipboard").performClick()
        layout(panel); shot(panel, "clipboard-small")
        // Hold a card: pin and delete appear; a tap on the card closes them again instead of pasting.
        val card = find("দেখা হবে বিকেলে"); card.performLongClick(); idle(200); layout(panel); shot(panel, "clipboard-held"); card.performClick(); check("")
        for (s in listOf("If you are a dreamer come in, if you are a dreamer a wisher a liar", "Long have I waited, never once confessed, and I have waited a long time for this day to come around again", "I lean to you, numb as a fossil. Tell me I'm here.", "ভয় পেয়ো না, ভয় পেয়ো না, তোমায় আমি মারব না সত্যি বলছি কুস্তি ক'রে তোমার সঙ্গে পারব না। মনটা আমার বড্ড নরম, হাড়ে আমার রাগটি নেই")) store.add(s)
        store.remove(store.items[0]); panel.refreshClips(); layout(panel); shot(panel, "clipboard")
        find("I lean").performLongClick(); val n = store.items.size
        find("Delete").performClick(); assertEquals(n - 1, store.items.size); assertFalse(store.items.any { it.text.startsWith("I lean") })
        for (c in store.items) store.remove(c)
        panel.refreshClips(); layout(panel); shot(panel, "clipboard-empty"); store.add("আমার ঠিকানা: ১২/৩ ঢাকা"); store.togglePin(store.items[0])
        assertEquals(1, ClipStore(File(app.filesDir, "clips.json")).items.size)
        service.onPaste(store.items[0].text); sync(); check("আমার ঠিকানা: ১২/৩ ঢাকা")
        repeat(40) { store.add("n$it") }; assertEquals(31, store.items.size)
        val tall = panel.height; panel.showMenu(); layout(panel); assertEquals(tall, panel.height); shot(panel, "menu")
    }

    @Test fun clipboardSections() {
        inWindow(); val store = service.clips()
        fun shown(name: String) = ArrayList<View>().also { panel.findViewsWithText(it, name, View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION) }.firstOrNull()
        fun top(name: String): Int { val a = IntArray(2); find(name).getLocationInWindow(a); return a[1] }
        fun scroll() = generateSequence(find("Recent")) { it.parent as? View }.first { it is android.widget.ScrollView }
        for (s in listOf("house address", "phone number")) { store.add(s); store.togglePin(store.items.first { it.text == s }) }
        for (i in 1..3) store.add("clip $i")
        find("Clipboard").performClick(); layout(panel); shot(panel, "sections")
        assertTrue(top("Recent") < top("clip 3")); assertTrue(top("clip 1") < top("Pinned")); assertTrue(top("Pinned") < top("phone number")); assertEquals(null, shown("More"))
        for (i in 4..9) store.add("clip $i"); panel.refreshClips(); layout(panel); shot(panel, "sections-many")
        assertTrue(shown("clip 4") != null); assertEquals(null, shown("clip 3")); assertTrue(shown("Pinned") != null)   // the newest six, pinned within reach
        find("More").performClick(); layout(panel); assertTrue(shown("clip 1") != null); shot(panel, "sections-all")
        scroll().scrollTo(0, 120); find("clip 2").performLongClick(); idle(200); ArrayList<View>().also { panel.findViewsWithText(it, "Pin", View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION) }.first { it.contentDescription == "Pin" }.performClick(); layout(panel)
        assertEquals(120, scroll().scrollY); assertTrue(top("Pinned") < top("clip 2")); assertTrue(store.items.first { it.text == "clip 2" }.pinned)
        find("Fewer").performClick(); layout(panel); assertEquals(null, shown("clip 1"))
        for (c in store.items.filter { !it.pinned }) store.remove(c); panel.refreshClips(); layout(panel); assertEquals(null, shown("Recent")); assertTrue(shown("Pinned") != null)
        find("house address").performClick(); sync(); check("house address")
    }

    /** Animations only run in a window. */
    private fun inWindow() { org.robolectric.Robolectric.buildActivity(android.app.Activity::class.java).setup().get().setContentView(panel); idle(50); layout(panel) }
    private fun idle(ms: Long) = shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    @Test fun clipsLastAnHour() {
        var now = 1_000_000_000L; val f = File(app.filesDir, "hour.json"); val min = 60_000L
        val s = ClipStore(f) { now }
        s.add("keep"); s.togglePin(s.items[0]); s.add("old"); now += 30 * min; s.add("new")
        now += 29 * min; assertFalse(s.expire()); assertEquals(min, s.untilNext())
        now += min; assertTrue(s.expire()); assertEquals(listOf("keep", "new"), s.items.map { it.text })
        assertFalse(f.readText().contains("old"))                                   // gone from storage too
        s.add("new"); now += 59 * min; assertFalse(s.expire())                      // copied again: a new hour
        now += min; assertEquals(listOf("keep"), ClipStore(f) { now }.items.map { it.text })  // expired while the keyboard was not running
        now += 1000 * min; s.expire(); s.togglePin(s.items[0]); assertEquals(1, s.items.size); now += 60 * min; s.expire(); assertEquals(0, s.items.size)
        f.writeText("""[{"text":"a","pinned":false},{"text":"b","pinned":true}]""")   // saved by 0.8
        assertEquals(2, ClipStore(f) { now }.items.size); now += 60 * min; assertEquals(listOf("b"), ClipStore(f) { now }.items.map { it.text })
        // The keyboard's own timer
        service.clips().add("timer"); assertTrue(service.clips().untilNext()!! > 59 * min)
    }

    @Test fun toolsButtonAnimates() {
        // Frame by frame; otherwise animations finish at once here.
        org.robolectric.shadows.ShadowChoreographer.setPaused(true); org.robolectric.shadows.ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        inWindow()
        val b = find("Show tools or suggestions"); val bar = find("Emoji").parent as View
        fun tools() = bar.visibility == View.VISIBLE
        fun frames(n: Int) = repeat(n) { idle(16) }
        fun rested() { frames(40); assertEquals(0f, b.rotation); assertEquals(0f, bar.translationX); assertEquals(1f, bar.alpha) }
        type("ami "); assertFalse(tools())
        b.performClick(); assertTrue(tools())
        val turn = (1..20).map { frames(1); if (it == 8) { layout(panel); shot(panel, "swap") }; b.rotation }
        assertEquals("turns one way", turn.sorted(), turn); assertTrue("in many steps: $turn", turn.count { it > 1f && it < 359f } > 10)
        rested(); assertTrue(tools())
        b.performClick(); rested(); assertFalse(tools())
        b.performClick(); frames(5); tap("a"); assertFalse(tools()); rested(); assertFalse(tools())       // typing cuts it short
        repeat(5) { b.performClick(); frames(3) }; rested(); assertTrue(tools())
    }

    @Test fun lightTheme() { service.onTheme(); assertEquals("light", Prefs(app).theme); panel = service.onCreateInputView() as InputPanel; open(InputType.TYPE_CLASS_TEXT); type("ami tomake "); shot(panel, "light"); assertTrue(panel.suggestions().isNotEmpty()) }

    @Test fun englishSuggestions() {
        val main = shadowOf(android.os.Looper.getMainLooper())
        service.onMode(Mode.ENGLISH); layout(panel); type("procastinition"); main.idle(); layout(panel); shot(panel, "english-big")
        assertEquals("procrastination", panel.suggestions().first()); service.onSuggestion("procrastination"); sync(); check("procrastination ")
        type("is"); tap(" "); main.idle(); assertTrue(panel.suggestions().size > 5)
        type("the"); tap(" "); val next = panel.suggestions(); main.idle(); assertEquals(next, panel.suggestions())
    }

    /** Pictures of the resting keys, to compare with screenshots. */
    @Test fun restingBoards() {
        for (m in Mode.entries) { open(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE); service.onMode(m); layout(panel); shot(panel, "rest-" + m.name.lowercase()) }
    }

    @Test fun launcherIconDraws() {
        val v = View(app).apply { background = app.getDrawable(R.mipmap.ic_launcher); layout(0, 0, 288, 288) }
        shot(v, "icon"); assertNotNull(v.background)
    }

    @Test fun settingsScreenOpens() {
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val v = a.findViewById<View>(android.R.id.content); v.measure(View.MeasureSpec.makeMeasureSpec(784, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1702, View.MeasureSpec.EXACTLY)); v.layout(0, 0, 784, 1702); shot(v, "settings")
    }
}
