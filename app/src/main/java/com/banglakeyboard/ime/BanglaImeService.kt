package com.banglakeyboard.ime

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Intent
import android.inputmethodservice.InputMethodService
import android.media.AudioManager
import android.os.Build
import android.icu.text.BreakIterator
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import com.banglakeyboard.R
import com.banglakeyboard.engine.Avro
import com.banglakeyboard.engine.Engine
import com.banglakeyboard.engine.FixedLayouts
import com.banglakeyboard.engine.UserModel
import com.banglakeyboard.engine.canon
import com.banglakeyboard.engine.carryOn
import com.banglakeyboard.engine.isConsonant
import com.banglakeyboard.ui.MainActivity
import java.io.File
import java.util.concurrent.Executors

open class BanglaImeService : InputMethodService(), KeyboardView.Listener, InputPanel.Actions {
    companion object {
        /** Loaded once, in the background, and shared for the life of the app. */
        @Volatile var engine: Engine? = null
        private val worker = Executors.newSingleThreadExecutor()
        fun userFile(dir: File) = File(dir, "learned.txt")
        private const val SENSITIVE = "android.content.extra.IS_SENSITIVE"
        private const val STOPS = "।?!\n"
        /** Marks that belong to the word before them: a space already there moves behind them. */
        private const val CLOSING = ".,?!।;)]}%"
    }

    private lateinit var prefs: Prefs
    private lateinit var clipStore: ClipStore
    private val main = Handler(Looper.getMainLooper())
    private var panel: InputPanel? = null

    private var mode = Mode.PHONETIC
    private var page = Kind.LETTERS

    /** Keys of the word being typed; [base] is text already there that the word continues. */
    private var typed = ""
    private var base = ""
    private var shown = ""                     // what the app currently displays for it
    private var before: List<String> = emptyList()

    private var plain = false                  // passwords, terminals: send keys as they are
    private var mayLearn = true
    private var spaced = false                 // the cursor follows a space just typed, which punctuation may move
    private var moved = false                  // that space was put there by punctuation: one typed space is already done
    private val avro by lazy { Avro(assets.open("avro.txt")) }
    private var lastSpace = 0L
    private var lastShift = 0L

    // ---- lifecycle

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        clipStore = ClipStore(File(filesDir, "clips.json"))
        if (engine == null) worker.execute {
            val e = engine ?: Engine({ assets.open(it) }, UserModel(userFile(filesDir)))
            engine = e
            main.post { refresh() }
        }
        clipStore.onChange = ::planExpiry; planExpiry()
        clipboard.addPrimaryClipChangedListener(onCopy)
    }

    override fun onDestroy() {
        clipboard.removePrimaryClipChangedListener(onCopy)
        main.removeCallbacks(expireClips)
        saveLearned()
        super.onDestroy()
    }

    private val clipboard get() = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
    private val onCopy = ClipboardManager.OnPrimaryClipChangedListener {
        if (!prefs.clipboard) return@OnPrimaryClipChangedListener
        val clip = runCatching { clipboard.primaryClip }.getOrNull() ?: return@OnPrimaryClipChangedListener
        // Password managers mark what they copy; never keep those.
        if (Build.VERSION.SDK_INT >= 24 && clip.description?.extras?.getBoolean(SENSITIVE) == true) return@OnPrimaryClipChangedListener
        val d = clip.description
        if (clip.itemCount == 0 || d != null && !d.hasMimeType("text/*") && !d.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN)) return@OnPrimaryClipChangedListener
        clip.getItemAt(0).text?.let { clipStore.add(it.toString()); panel?.refreshClips() }
    }
    override fun clips() = clipStore

    /** Copied text goes after an hour, also while the keyboard is out of sight. */
    private val expireClips = Runnable { if (clipStore.expire()) panel?.refreshClips() else planExpiry() }
    private fun planExpiry() {
        main.removeCallbacks(expireClips)
        clipStore.untilNext()?.let { main.postDelayed(expireClips, it + 50) }
    }

    override fun onCreateInputView(): View = InputPanel(this, Theme.of(this), this, this).also { panel = it; window?.window?.navigationBarColor = Theme.of(this).navigation }

    override fun onEvaluateFullscreenMode() = false

    private var themeShown = ""
    override fun onStartInput(info: EditorInfo, restarting: Boolean) {
        super.onStartInput(info, restarting)
        reset()
        val type = info.inputType
        val cls = type and InputType.TYPE_MASK_CLASS; val variation = type and InputType.TYPE_MASK_VARIATION
        val text = cls == InputType.TYPE_CLASS_TEXT
        val password = text && variation in listOf(InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD) ||
            cls == InputType.TYPE_CLASS_NUMBER
        val address = text && variation in listOf(InputType.TYPE_TEXT_VARIATION_URI, InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS)
        plain = type == InputType.TYPE_NULL || password || address || !text
        mayLearn = !plain && prefs.learn && (info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) == 0
        // Passwords, addresses and numbers are in English letters; the chosen layout returns afterwards.
        mode = if (plain) Mode.ENGLISH else prefs.mode
        page = if (cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE || cls == InputType.TYPE_CLASS_DATETIME) Kind.SYMBOLS else Kind.LETTERS
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        if (themeShown.isNotEmpty() && themeShown != prefs.theme) setInputView(onCreateInputView())
        themeShown = prefs.theme
        clipStore.expire()                     // the timer stands still while the phone sleeps
        panel?.showKeys()
        panel?.keyboard?.enterIcon = when (info.imeOptions and (EditorInfo.IME_MASK_ACTION or EditorInfo.IME_FLAG_NO_ENTER_ACTION)) {
            EditorInfo.IME_ACTION_SEARCH -> R.drawable.k_search
            EditorInfo.IME_ACTION_SEND -> R.drawable.k_send
            EditorInfo.IME_ACTION_GO, EditorInfo.IME_ACTION_NEXT -> R.drawable.k_next
            EditorInfo.IME_ACTION_DONE -> R.drawable.k_check
            else -> R.drawable.k_enter
        }
        selecting = false
        // An empty box starts with the tools, one with text starts with suggestions.
        panel?.showTools(plain || currentInputConnection?.getTextBeforeCursor(1, 0).isNullOrEmpty())
        showBoard(); autoCapital(); refresh()
    }

    override fun onFinishInputView(finishing: Boolean) { super.onFinishInputView(finishing); reset(); saveLearned() }

    private fun saveLearned() {
        val user = engine?.user ?: return
        val text = user.snapshot() ?: return
        worker.execute { runCatching { user.write(text) } }
    }

    private fun reset() { typed = ""; base = ""; shown = ""; spaced = false; moved = false }

    override fun onUpdateSelection(oldStart: Int, oldEnd: Int, start: Int, end: Int, composeStart: Int, composeEnd: Int) {
        super.onUpdateSelection(oldStart, oldEnd, start, end, composeStart, composeEnd)
        // The user moved the cursor away from the word being typed: leave the word as it is.
        if (shown.isNotEmpty() && composeEnd >= 0 && (start != composeEnd || end != composeEnd)) {
            currentInputConnection?.finishComposingText(); reset(); refresh()
        } else if (shown.isNotEmpty() && composeEnd < 0 && currentInputConnection?.getTextBeforeCursor(shown.length, 0)?.toString() != shown) {
            // The app emptied or replaced its text, as chats do after Send: drop the unfinished word.
            reset(); autoCapital(); refresh()
        } else if (shown.isEmpty() && (start != oldStart || end != oldEnd)) { autoCapital(); refresh() }
    }

    // ---- what is on screen

    private fun showBoard() {
        val k = panel?.keyboard ?: return
        k.board = when (page) {
            Kind.SYMBOLS -> Boards.symbols(mode)
            Kind.MORE_SYMBOLS -> Boards.moreSymbols(mode)
            else -> Boards.letters(mode)
        }
        k.spaceLabel = mode.short
        k.shift = Shift.OFF
    }

    private fun autoCapital() {
        val k = panel?.keyboard ?: return
        if (mode != Mode.ENGLISH || page != Kind.LETTERS || k.shift == Shift.LOCKED) return
        val info = currentInputEditorInfo ?: return
        val caps = shown.isEmpty() && info.inputType != 0 && (currentInputConnection?.getCursorCapsMode(info.inputType) ?: 0) != 0
        k.shift = if (caps) Shift.ONCE else Shift.OFF
    }

    private val exactAvro get() = mode == Mode.PHONETIC && !prefs.smart

    /** What the typed keys spell, before any guessing. */
    private fun spelled(): String = when (mode) {
        Mode.PHONETIC -> avro.carryOn(base, typed)
        Mode.ENGLISH -> base + typed
        Mode.BIJOY -> FixedLayouts.visual(typed, base)
        else -> FixedLayouts.logical(typed, base)
    }

    /** Looking through all of English takes a moment, so the letter shows first and fast typing skips ahead. */
    private val offerEnglish = Runnable {
        val e = engine
        if (e != null && mode == Mode.ENGLISH && shown.isNotEmpty()) panel?.setSuggestions(e.english(shown, before) - shown)
    }

    /** Shows the word being typed at once, then works out suggestions. */
    private fun refresh() {
        main.removeCallbacks(offerEnglish)
        if (plain) { panel?.setSuggestions(emptyList()); return }
        val ic = currentInputConnection
        val e = engine
        if (typed.isEmpty() && base.isEmpty()) {
            // Nothing to go on after a full stop or comma, or in an empty box: leave the bar clear.
            val last = ic?.getTextBeforeCursor(40, 0)?.lastOrNull { it != ' ' }
            val follows = last != null && (last.isLetterOrDigit() || last.code in 0x981..0x9ef)
            val next = if (!follows || e == null) emptyList() else if (mode.isBangla) e.next(wordsBefore()) else e.nextEnglish(wordsBefore())
            panel?.setSuggestions(next)
            return
        }
        val text = spelled()
        if (mode == Mode.PHONETIC && base.isEmpty()) {
            if (!exactAvro && e != null) {
                val list = e.phonetic(typed, before)
                shown = list.first(); ic?.setComposingText(shown, 1)
                panel?.setSuggestions((list.drop(1) + typed).distinct())
                return
            }
            shown = text; ic?.setComposingText(shown, 1)
            val list = (e?.phonetic(typed, before, limit = 9, smart = false) ?: emptyList()) - shown
            // An English word typed without leaving this layout: offered on the right, its letters last of all.
            val english = e?.englishMeant(typed)
            panel?.setSuggestions((if (english == null) list + typed else list.take(2) + english + list.drop(2) + typed).distinct())
            return
        }
        shown = text; ic?.setComposingText(shown, 1)
        // The text itself is on screen already, so offer the other words.
        if (mode == Mode.ENGLISH) { main.post(offerEnglish); return }
        panel?.setSuggestions((e?.bangla(text, before) ?: emptyList()) - text)
    }

    /** The words of the current sentence, up to the cursor. */
    private fun wordsBefore(): List<String> {
        val t = canon(currentInputConnection?.getTextBeforeCursor(80, 0)?.toString() ?: return emptyList())
        val sentence = t.substring(t.indexOfLast { it in STOPS } + 1).let { s -> s.substring(s.lastIndexOf(". ") + 1) }
        return sentence.split(' ', ',', ';', ':', '(', ')', '"', '“', '”', '.').filter { it.isNotEmpty() }.takeLast(3)
    }

    // ---- typing

    override fun onKey(key: Key, shifted: Boolean) {
        val k = panel?.keyboard
        when (key.kind) {
            Kind.TEXT -> {
                type(if (shifted) key.shiftOut else key.out, page == Kind.LETTERS)
                if (k?.shift == Shift.ONCE) k.shift = Shift.OFF
                if (mode == Mode.ENGLISH) autoCapital()
            }
            Kind.SHIFT -> {
                val now = System.currentTimeMillis()
                k?.shift = when {
                    k?.shift == Shift.LOCKED -> Shift.OFF
                    k?.shift == Shift.ONCE && now - lastShift < 350 -> Shift.LOCKED
                    k?.shift == Shift.ONCE -> Shift.OFF
                    else -> Shift.ONCE
                }
                lastShift = now
            }
            Kind.DELETE -> delete()
            Kind.SPACE -> space()
            Kind.ENTER -> enter()
            Kind.SYMBOLS, Kind.MORE_SYMBOLS, Kind.LETTERS -> { page = key.kind; showBoard(); autoCapital() }
            Kind.EMOJI -> panel?.showEmoji()
        }
    }

    override fun onChoice(output: String) {
        type(output, page == Kind.LETTERS)
        panel?.keyboard?.let { if (it.shift == Shift.ONCE) it.shift = Shift.OFF }
    }

    private fun belongsToWord(s: String): Boolean = when (mode) {
        Mode.PHONETIC -> s.all { it in 'a'..'z' || it in 'A'..'Z' || it == '`' } || s == "^" || s == ":" && typed.isNotEmpty() || s == ",,"
        Mode.ENGLISH -> s.all { it.isLetter() && it.code < 0x250 } || s == "'" && typed.isNotEmpty()
        else -> s.all { it == FixedLayouts.REPH_KEY || it.code in 0x981..0x9e3 && it != '।' }
    }

    private fun type(s: String, fromLetters: Boolean) {
        val ic = currentInputConnection ?: return
        if (s[0] == Boards.PLAIN) { if (plain) ic.commitText(s.drop(1), 1) else punctuation(s.drop(1)); return }
        if (plain) { ic.commitText(s, 1); return }
        // ":" from the symbol page is a colon; only its Avro long-press means ঃ.
        val word = belongsToWord(s) && (fromLetters || s == "'" || s == "`" || s == "^" && typed.isNotEmpty())
        if (!word) { punctuation(s); return }
        if (typed.isEmpty() && base.isEmpty()) {
            ic.getSelectedText(0)?.let { if (it.isNotEmpty()) ic.commitText("", 1) }
            before = wordsBefore()
            resumeWord()
        }
        typed += s
        spaced = false; moved = false
        panel?.showTools(false)
        refresh()
    }

    /** Typing right after existing letters continues that word, so signs attach to the right letter. */
    private fun resumeWord() {
        val ic = currentInputConnection ?: return
        val text = ic.getTextBeforeCursor(40, 0)?.toString() ?: return
        val w = text.takeLastWhile { if (mode == Mode.ENGLISH) it in 'a'..'z' || it in 'A'..'Z' || it == '\'' else it.code in 0x981..0x9e3 }
        if (w.isEmpty()) return
        ic.beginBatchEdit(); ic.deleteSurroundingText(w.length, 0); ic.setComposingText(w, 1); ic.endBatchEdit()
        base = canon(w); shown = w
        before = before.dropLast(1)
    }

    /** Enters the word being typed (or [pick] in its place). Returns whether there was one. */
    private fun commitWord(pick: String? = null, learn: Boolean = true): Boolean {
        if (shown.isEmpty()) return false
        val word = pick ?: shown
        currentInputConnection?.commitText(word, 1)
        // Remember what letters stood for only when it was a choice, not simply what they spell.
        val letters = if (mode == Mode.PHONETIC && base.isEmpty() && (pick != null && pick != shown || !exactAvro)) typed else null
        if (mayLearn && learn) engine?.user?.learn(before.lastOrNull(), letters, word)
        reset()
        return true
    }

    private fun punctuation(s: String) {
        val ic = currentInputConnection ?: return
        ic.beginBatchEdit()
        val afterSpace = spaced && ic.getTextBeforeCursor(1, 0) == " "
        if (commitWord()) panel?.showTools(false)
        // "আছি " then "।" becomes "আছি। ", ready for the next word.
        if (afterSpace && s.length == 1 && (s in CLOSING || s == "\"" && quoteIsOpen())) {
            ic.deleteSurroundingText(1, 0); ic.commitText("$s ", 1); spaced = true; moved = true
        } else { ic.commitText(s, 1); spaced = false; moved = false }
        ic.endBatchEdit()
        refresh()
    }

    private fun quoteIsOpen() = (currentInputConnection?.getTextBeforeCursor(400, 0)?.toString() ?: "").substringAfterLast('\n').count { it == '"' } % 2 == 1

    private fun space() {
        val ic = currentInputConnection ?: return
        val now = System.currentTimeMillis()
        if (moved && ic.getTextBeforeCursor(1, 0) == " ") {          // the space is there already
            moved = false; spaced = false; lastSpace = 0
            backToLetters(); return
        }
        ic.beginBatchEdit()
        val had = commitWord()
        // A quick double space ends the sentence.
        val two = if (had || plain || now - lastSpace > 500) null else ic.getTextBeforeCursor(2, 0)
        if (two?.length == 2 && two[1] == ' ' && two[0].let { it.isLetterOrDigit() || it.code in 0x981..0x9ef }) {
            ic.deleteSurroundingText(1, 0); ic.commitText(if (mode.isBangla) "। " else ". ", 1); lastSpace = 0
        } else { ic.commitText(" ", 1); lastSpace = now }
        ic.endBatchEdit()
        spaced = !plain; moved = false
        backToLetters()
        autoCapital(); refresh()
    }

    private fun backToLetters() { if (page != Kind.LETTERS && !plain) { page = Kind.LETTERS; showBoard() } }

    private fun enter() {
        val ic = currentInputConnection ?: return
        commitWord()
        val info = currentInputEditorInfo
        val action = (info?.imeOptions ?: 0) and EditorInfo.IME_MASK_ACTION
        val newline = (info?.imeOptions ?: 0) and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0
        when {
            info?.inputType == InputType.TYPE_NULL -> sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
            !newline && action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED -> ic.performEditorAction(action)
            else -> sendKeyChar('\n')
        }
        autoCapital(); refresh()
    }

    private fun delete() {
        val ic = currentInputConnection ?: return
        spaced = false; moved = false
        if (typed.isNotEmpty() || base.isNotEmpty()) {
            if (typed.isNotEmpty()) typed = typed.dropLast(1) else base = base.dropLast(1)
            if (typed.isEmpty() && base.isEmpty()) { shown = ""; ic.commitText("", 1) }
            refresh(); autoCapital()
            return
        }
        if (currentInputEditorInfo?.inputType == InputType.TYPE_NULL) { sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL); return }
        if (!ic.getSelectedText(0).isNullOrEmpty()) ic.commitText("", 1)
        else {
            val t = ic.getTextBeforeCursor(40, 0)?.toString()
            if (t.isNullOrEmpty()) sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
            else ic.deleteSurroundingText(lastLength(t), 0)
        }
        refresh(); autoCapital()
    }

    override fun onDeleteRepeat() { feedback(Kind.DELETE); delete() }

    /** One letter or sign for writing, but a whole emoji, which can be many characters. */
    private fun lastLength(t: String): Int {
        val c = t.last()
        if (!c.isSurrogate() && c != '\uFE0F' && c != '\u20E3' && c != '\u200D') return 1
        val it = BreakIterator.getCharacterInstance().apply { setText(t) }
        it.last()
        return (t.length - maxOf(it.previous(), 0)).coerceAtLeast(1)
    }

    override fun layoutBeside(steps: Int) = mode.beside(steps).short
    override fun onSlideSpace(steps: Int) { feedback(Kind.SPACE); onMode(mode.beside(steps)) }

    override fun onLongPress(kind: Kind): Boolean = when (kind) {
        Kind.SPACE -> { feedback(kind); panel?.showMenu(); true }
        // A new line, for chats where Enter sends.
        Kind.ENTER -> { feedback(kind); if (!plain) punctuation("\n"); true }
        else -> false
    }

    override fun onPressFeedback(kind: Kind) = feedback(kind)

    private fun feedback(kind: Kind) {
        if (prefs.vibrate) panel?.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        if (prefs.sound) (getSystemService(AUDIO_SERVICE) as AudioManager).playSoundEffect(
            when (kind) {
                Kind.DELETE -> AudioManager.FX_KEYPRESS_DELETE
                Kind.SPACE -> AudioManager.FX_KEYPRESS_SPACEBAR
                Kind.ENTER -> AudioManager.FX_KEYPRESS_RETURN
                else -> AudioManager.FX_KEYPRESS_STANDARD
            }, 0.5f,
        )
    }

    // ---- bar and panels

    override fun onSuggestion(text: String) {
        val ic = currentInputConnection ?: return
        ic.beginBatchEdit()
        if (!commitWord(text)) {
            val last = wordsBefore().lastOrNull()
            ic.commitText(text, 1)
            if (mayLearn) engine?.user?.learn(last, null, text)
        }
        ic.commitText(" ", 1)
        ic.endBatchEdit()
        spaced = true; moved = false
        autoCapital(); refresh()
    }

    override fun onForget(text: String) {
        val user = engine?.user ?: return
        if (user.count(text) == 0) return
        user.forget(text)
        Toast.makeText(this, "“$text” ভুলে গেছি", Toast.LENGTH_SHORT).show()
        refresh()
    }

    override fun onEmoji(text: String) {
        feedback(Kind.EMOJI)
        commitWord()
        currentInputConnection?.commitText(text, 1)
        spaced = false; moved = false
    }

    override fun onDelete() { feedback(Kind.DELETE); delete() }

    private var selecting = false
    override fun onEdit(e: InputPanel.Edit): Boolean {
        val ic = currentInputConnection ?: return false
        if (shown.isNotEmpty()) commitWord()
        feedback(Kind.TEXT)
        fun key(code: Int) {
            val t = android.os.SystemClock.uptimeMillis()
            val meta = if (selecting) KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON else 0
            fun send(action: Int, k: Int) = ic.sendKeyEvent(KeyEvent(t, t, action, k, 0, meta, -1, 0, KeyEvent.FLAG_SOFT_KEYBOARD))
            if (selecting) send(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SHIFT_LEFT)
            send(KeyEvent.ACTION_DOWN, code); send(KeyEvent.ACTION_UP, code)
            if (selecting) send(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_SHIFT_LEFT)
        }
        when (e) {
            InputPanel.Edit.LEFT -> key(KeyEvent.KEYCODE_DPAD_LEFT)
            InputPanel.Edit.RIGHT -> key(KeyEvent.KEYCODE_DPAD_RIGHT)
            InputPanel.Edit.UP -> key(KeyEvent.KEYCODE_DPAD_UP)
            InputPanel.Edit.DOWN -> key(KeyEvent.KEYCODE_DPAD_DOWN)
            InputPanel.Edit.START -> key(KeyEvent.KEYCODE_MOVE_HOME)
            InputPanel.Edit.END -> key(KeyEvent.KEYCODE_MOVE_END)
            InputPanel.Edit.SELECT -> selecting = !selecting
            InputPanel.Edit.ALL -> ic.performContextMenuAction(android.R.id.selectAll)
            InputPanel.Edit.CUT -> { ic.performContextMenuAction(android.R.id.cut); selecting = false }
            InputPanel.Edit.COPY -> { ic.performContextMenuAction(android.R.id.copy); selecting = false }
            InputPanel.Edit.PASTE -> { ic.performContextMenuAction(android.R.id.paste); selecting = false }
        }
        return selecting
    }

    /** Hands over to the phone's own voice typing (usually Google's); this app never uses the microphone. */
    override fun onVoice() {
        commitWord()
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        for (ime in imm.enabledInputMethodList) {
            if (ime.packageName == packageName) continue
            val voice = imm.getEnabledInputMethodSubtypeList(ime, true).filter { it.mode == "voice" }
            if (voice.isEmpty()) continue
            @Suppress("DEPRECATION") val pick = voice.firstOrNull { it.locale.startsWith("bn") && mode.isBangla } ?: voice[0]
            if (Build.VERSION.SDK_INT >= 28) switchInputMethod(ime.id, pick)
            else window?.window?.attributes?.token?.let { @Suppress("DEPRECATION") imm.setInputMethodAndSubtype(it, ime.id, pick) }
            return
        }
        Toast.makeText(this, "এই ফোনে ভয়েস টাইপিং চালু নেই", Toast.LENGTH_SHORT).show()
    }

    override fun onTheme() {
        commitWord()
        prefs.theme = if (Theme.of(this).dark) "light" else "dark"
        themeShown = prefs.theme
        setInputView(onCreateInputView())
        currentInputEditorInfo?.let { onStartInputView(it, true) }
    }

    override fun onPaste(text: String) {
        commitWord()
        currentInputConnection?.commitText(text, 1)
        panel?.showKeys(); refresh()
    }

    override fun onMode(mode: Mode) {
        // Possibly half a word, to be continued on the new layout: nothing to learn from yet.
        commitWord(learn = false)
        this.mode = mode; page = Kind.LETTERS
        if (!plain) prefs.mode = mode
        if (mode.isBangla) { prefs.bangla = mode; if (plain && currentInputEditorInfo?.inputType.let { it != null && it and InputType.TYPE_MASK_CLASS == InputType.TYPE_CLASS_TEXT && it and InputType.TYPE_MASK_VARIATION !in passwordKinds }) plain = false }
        panel?.showKeys(); showBoard(); autoCapital(); refresh()
    }
    private val passwordKinds = setOf(InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)

    override fun onOtherKeyboards() { commitWord(); (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker() }

    override fun onSettings() {
        commitWord(); requestHideSelf(0)
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
