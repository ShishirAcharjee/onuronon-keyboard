package com.banglakeyboard.ime

import com.banglakeyboard.engine.FixedLayouts.REPH_KEY
import com.banglakeyboard.engine.canon

enum class Kind { TEXT, SHIFT, DELETE, ENTER, SPACE, SYMBOLS, MORE_SYMBOLS, LETTERS, EMOJI }

/** [out] is what the key sends; [more] are its long-press choices as label to output. */
data class Key(
    val kind: Kind, val label: String, val out: String = label,
    val shiftLabel: String = label, val shiftOut: String = out,
    val hint: String = "", val shiftHint: String = hint,
    val weight: Float = 1f, val more: List<Pair<String, String>> = emptyList(),
)

class Board(val rows: List<List<Key>>)

enum class Mode(val title: String, val short: String) {
    PHONETIC("ফোনেটিক (অভ্র)", "অভ্র"), PROBHAT("প্রভাত", "প্রভাত"), NATIONAL("জাতীয়", "জাতীয়"),
    BIJOY("বিজয় ধাঁচ", "বিজয়"), ENGLISH("English", "English");

    /** The layout one slide of the space bar away. */
    fun beside(steps: Int) = entries[Math.floorMod(ordinal + steps, entries.size)]

    val isBangla get() = this != ENGLISH
    val isFixed get() = this == PROBHAT || this == NATIONAL || this == BIJOY

    companion object { fun of(name: String?) = entries.firstOrNull { it.name == name } ?: PHONETIC }
}

object Boards {
    private val cache = HashMap<String, Board>()

    fun letters(mode: Mode): Board = cache.getOrPut(mode.name) {
        when (mode) {
            Mode.PHONETIC -> phonetic()
            Mode.ENGLISH -> english()
            Mode.PROBHAT -> fixed(mode,
                "দধ ূঊ ীঈ রড় টঠ এঐ ুউ িই ওঔ পফ েৈ োৌ", "াঅ সষ ডঢ তথ গঘ হঃ জঝ কখ লং", "য়য শঢ় চছ আঋ বভ নণ মঙ ৃৃ ্ঁ")
            Mode.NATIONAL -> fixed(mode,
                "ঙং যয় ডঢ পফ টঠ চছ জঝ হঞ গঘ ড়ঢ়", "ৃ$REPH_KEY ুূ িী বভ ্। াঅ কখ তথ দধ", "ঁঃ োৌ েৈ রল নণ সষ মশ")
            Mode.BIJOY -> fixed(mode,
                "ঙং যয় ডঢ পফ টঠ চছ জঝ হঞ গঘ ড়ঢ়", "ৃ$REPH_KEY ুূ িী াঅ ্। বভ কখ তথ দধ", "রফলাযফলা ওৌ েৈ রল নণ সষ মশ")
        }
    }

    fun symbols(mode: Mode): Board = cache.getOrPut("sym${mode.name}") { symbolBoard(mode) }
    fun moreSymbols(mode: Mode): Board = cache.getOrPut("more${mode.name}") {
        Board(listOf(
            row("~ ` | • √ π ÷ × ¶ ∆"), row("£ € ¢ ₹ ^ ° = { } \\"),
            listOf(Key(Kind.SYMBOLS, if (mode.isFixed) "?১২৩" else "?123", weight = 1.5f)) + row("_ © ® ™ ✓ [ ]") + DELETE,
            symbolBottom(mode),
        ))
    }

    /** Long-press output that is a plain mark, even where the same sign means something in Avro. */
    const val PLAIN = '\uE002'
    private val CORNER = mapOf(
        'a' to "@", 's' to "#", 'd' to "&", 'f' to "*", 'g' to "-", 'h' to "!", 'j' to "?", 'k' to "(", 'l' to ")",
        'z' to "\"", 'b' to "'", 'n' to ":", 'm' to "/",
    )

    // ---- shared pieces

    private val SHIFT = Key(Kind.SHIFT, "⇧", weight = 1.5f)
    private val DELETE = Key(Kind.DELETE, "⌫", weight = 1.5f)
    private const val BN_DIGITS = "০১২৩৪৫৬৭৮৯"

    private fun row(s: String) = s.split(' ').map { Key(Kind.TEXT, it) }

    private fun bottom(bangla: Boolean, first: Key): List<Key> {
        val stop = if (bangla) "।" else "."
        val marks = listOf("?", "!", if (bangla) "." else "।", ":", ";", "'", "\"", "-").map { it to it }
        return listOf(
            first, Key(Kind.EMOJI, "☺"),
            Key(Kind.TEXT, ",", more = listOf("?", "!", "-", "(", ")", "\"").map { it to it }),
            Key(Kind.SPACE, " ", weight = 4f), Key(Kind.TEXT, stop, more = marks),
            Key(Kind.ENTER, "⏎", weight = 1.5f),
        )
    }

    private fun lettersBottom(bangla: Boolean, label: String = if (bangla) "?১২৩" else "?123") = bottom(bangla, Key(Kind.SYMBOLS, label, weight = 1.5f))

    private fun symbolBottom(mode: Mode) = listOf(
        Key(Kind.LETTERS, if (mode.isFixed) "কখগ" else "ABC", weight = 1.5f), Key(Kind.TEXT, ","),
        Key(Kind.SPACE, " ", weight = 5f), Key(Kind.TEXT, "."), Key(Kind.ENTER, "⏎", weight = 1.5f),
    )

    private fun symbolBoard(mode: Mode): Board {
        val bangla = mode.isBangla
        // "৳$" is ৳ with $ in its corner and on long press.
        fun marks(s: String) = s.split(' ').map { Key(Kind.TEXT, it.take(1), hint = it.drop(1).replace("ঃ", "◌ঃ"), more = it.drop(1).map { c -> (if (c == 'ঃ') "◌ঃ" else "$c") to "$c" }) }
        val digits = (1..9).plus(0).map { d ->
            val bn = BN_DIGITS[d].toString(); val en = d.toString()
            if (bangla) Key(Kind.TEXT, bn, hint = en, more = listOf(en to en)) else Key(Kind.TEXT, en, hint = bn, more = listOf(bn to bn))
        }
        return Board(listOf(
            digits, marks("@ # ${if (bangla) "৳$" else "$৳"} % & *★ -_ + (< )>"),
            listOf(Key(Kind.MORE_SYMBOLS, "= \\ <", weight = 1.5f)) + marks("! \" ' :ঃ ; / ?") + DELETE,
            symbolBottom(mode),
        ))
    }

    // ---- Avro Phonetic: English letters; long press offers the chart's other Bangla letters

    /** Long-press choices: what appears, and the Avro letters that produce it. */
    private val AVRO = mapOf(
        'q' to "ক=q", 'w' to "ও=w ্ব=w", 'e' to "এ=e ঐ=OI", 'r' to "র=r ড়=R ঢ়=Rh ঋ=rri র্=rr",
        't' to "ত=t ট=T থ=th ঠ=Th ৎ=t``", 'y' to "য়=y ্য=Z", 'u' to "উ=u ঊ=U", 'i' to "ই=i ঈ=I",
        'o' to "অ=o ও=O ঐ=OI ঔ=OU", 'p' to "প=p ফ=ph", 'a' to "আ=a", 's' to "স=s শ=S ষ=Sh",
        'd' to "দ=d ড=D ধ=dh ঢ=Dh", 'f' to "ফ=f", 'g' to "গ=g ঘ=gh ং=ng ঙ=Ng", 'h' to "হ=h ঃ=:",
        'j' to "জ=j ঝ=jh জ়=J ঞ=NG", 'k' to "ক=k খ=kh ক্ষ=kkh ্=,,", 'l' to "ল=l", 'z' to "য=z ্য=Z", 'x' to "ক্স=x",
        'c' to "চ=c ছ=ch", 'v' to "ভ=v", 'b' to "ব=b ভ=bh", 'n' to "ন=n ণ=N ং=ng ঁ=^ ঙ=Ng ঞ=NG", 'm' to "ম=m ঁ=^",
    )

    private fun phonetic(): Board {
        fun key(c: Char, digit: Int? = null): Key {
            val letters = AVRO[c]!!.split(' ').map { val (b, t) = it.split('='); canon(b) to t }.drop(1)
            val mark = CORNER[c]
            val first = when {
                digit != null -> BN_DIGITS[digit].toString().let { listOf(it to it) }
                mark != null -> listOf(mark to if (mark == ":") "$PLAIN:" else mark)
                else -> emptyList()
            }
            return Key(Kind.TEXT, c.toString(), shiftLabel = c.uppercase(), shiftOut = c.uppercase(),
                hint = digit?.toString() ?: mark ?: "", more = first + letters)
        }
        return Board(listOf(
            "qwertyuiop".mapIndexed { i, c -> key(c, (i + 1) % 10) }, "asdfghjkl".map { key(it) },
            listOf(SHIFT) + "zxcvbnm".map { key(it) } + DELETE, lettersBottom(true, "?123"),
        ))
    }

    private fun english(): Board {
        val accents = mapOf('a' to "à á â ä", 'e' to "è é ê ë", 'i' to "ì í î ï", 'o' to "ò ó ô ö", 'u' to "ù ú û ü", 'n' to "ñ", 'c' to "ç", 's' to "ß")
        fun key(c: Char, digit: Int? = null): Key {
            val corner = digit?.toString() ?: CORNER[c] ?: ""
            return Key(Kind.TEXT, c.toString(), shiftLabel = c.uppercase(), shiftOut = c.uppercase(), hint = corner,
                more = (listOf(corner).filter { it.isNotEmpty() } + (accents[c]?.split(' ') ?: emptyList())).map { it to it })
        }
        return Board(listOf(
            "qwertyuiop".mapIndexed { i, c -> key(c, (i + 1) % 10) }, "asdfghjkl".map { key(it) },
            listOf(SHIFT) + "zxcvbnm".map { key(it) } + DELETE, lettersBottom(false),
        ))
    }

    // ---- fixed layouts: each key is "normal + shifted"

    private val FULL = mapOf('া' to "আ", 'ি' to "ই", 'ী' to "ঈ", 'ু' to "উ", 'ূ' to "ঊ", 'ৃ' to "ঋ", 'ে' to "এ", 'ৈ' to "ঐ", 'ো' to "ও", 'ৌ' to "ঔ")

    /** A third letter on some keys, shown in the corner while shifted and offered on long press. */
    private val THIRD = mapOf(
        Mode.PROBHAT to mapOf("র" to REPH_KEY.toString(), "এ" to "ঞ", "ু" to "ৎ", canon("য়") to "্য"),
        Mode.NATIONAL to mapOf("ত" to "ৎ", "র" to "্র", "য" to "্য"),
        Mode.BIJOY to mapOf("ত" to "ৎ", "ঙ" to "ঁ"),
    )

    private fun fixed(mode: Mode, vararg rows: String): Board {
        fun label(s: String) = when {
            s == REPH_KEY.toString() -> "র্"
            s.length == 1 && (s[0] in FULL || s in "্ঁংঃ") -> "◌$s"
            s == "্র" || s == "্য" -> "◌$s"
            else -> s
        }
        fun keys(r: String) = canon(r).split(' ').map { k ->
            val (a, b) = if (k.startsWith("রফলা")) "্র" to "্য" else k.substring(0, 1) to k.substring(1)
            val third = THIRD[mode]?.get(a) ?: ""
            val more = LinkedHashSet<String>()
            if (third == "্য" && mode == Mode.PROBHAT) more.add(third)   // what the corner shows comes first
            if (b != a) more.add(b)
            if (third.isNotEmpty()) more.add(third)
            for (x in listOf(a, b)) FULL[x[0]]?.let { if (x.length == 1) more.add(it) }
            if (a == "ক") more.add("ক্ষ")
            if (mode == Mode.BIJOY && a == "ঙ") more.add("ঃ")
            if (mode == Mode.BIJOY && a == "ে") more.add("ো")
            Key(Kind.TEXT, label(a), a, label(b), b, hint = if (third == "্য" && mode == Mode.PROBHAT) label(third) else if (b != a) label(b) else "", shiftHint = label(third),
                more = more.map { label(it) to it })
        }
        val (r1, r2, r3) = rows.map(::keys)
        // Beside nine narrow letters, Shift and Delete take the room that is left.
        val w = if (r3.size == 9) 1.75f else 1.5f
        return Board(listOf(r1, r2, listOf(SHIFT.copy(weight = w)) + r3 + DELETE.copy(weight = w), lettersBottom(true)))
    }
}
