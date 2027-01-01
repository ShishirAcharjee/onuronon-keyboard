package com.banglakeyboard

import com.banglakeyboard.engine.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class EngineTest {
    private companion object {
        fun load(user: UserModel = UserModel()) = Engine({ File("src/main/assets/$it").inputStream() }, user)
        val shared by lazy { load() }
        fun sentence(e: Engine, roman: String): String {
            val done = ArrayList<String>()
            for (w in roman.split(' ')) done.add(e.phonetic(w, done).first())
            return done.joinToString(" ")
        }
    }

    @Test fun avroMatchesTheOriginalCode() {
        val rows = javaClass.getResource("/avro_expected.tsv")!!.readText().lines().filter { it.isNotEmpty() }
        val wrong = rows.map { it.split('\t') }.filter { 'J' !in it[0] && "TH" !in it[0] && !Regex("[^aeiouAEIOU]z").containsMatchIn(it[0]) && shared.avro.convert(it[0]) != it[1] }   // J, TH and z after a consonant differ on purpose
        assertTrue("${wrong.size} of ${rows.size}: ${wrong.take(5)}", wrong.isEmpty())
        assertTrue(rows.size > 1000)
    }

    /** Every key on the Avro chart. */
    @Test fun avroChart() {
        val chart = "k ক kh খ g গ gh ঘ Ng ঙ c চ ch ছ j জ jh ঝ NG ঞ T ট Th ঠ D ড Dh ঢ N ণ t ত th থ d দ dh ধ n ন " +
            "p প ph ফ f ফ b ব bh ভ v ভ m ম z য r র l ল sh শ S শ Sh ষ s স h হ R ড় Rh ঢ় ng ং : ঃ ^ ঁ J জ় " +
            "o অ a আ i ই I ঈ u উ U ঊ rri ঋ e এ OI ঐ O ও OU ঔ . । $ ৳ t`` ৎ 0 ০ 1 ১ 2 ২ 3 ৩ 4 ৪ 5 ৫ 6 ৬ 7 ৭ 8 ৮ 9 ৯ " +
            "ka কা ki কি kI কী ku কু kU কূ krri কৃ ke কে kOI কৈ kO কো kOU কৌ kw ক্ব ky ক্য kZ ক্য kr ক্র orrk অর্ক"
        val p = chart.split(' ')
        fun plain(s: String) = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD)
        for (i in p.indices step 2) assertEquals(p[i], plain(p[i + 1]), plain(shared.avro.convert(p[i])))
    }

    @Test fun sentences() {
        val cases = javaClass.getResource("/banglish.tsv")!!.readText().lines().filter { '\t' in it }.map { it.split('\t') }
        var ok = 0; var words = 0; var good = 0
        for ((r, b0) in cases) {
            val b = canon(b0)
            val got = sentence(shared, r)
            if (got == b) ok++ else println("MISS  $r\n      want $b\n      got  $got")
            got.split(' ').zip(b.split(' ')).forEach { (x, y) -> words++; if (x == y) good++ }
        }
        println("SENTENCES $ok/${cases.size}  WORDS $good/$words")
        assertEquals(canon("আমি বাংলায় লিখি"), sentence(shared, "ami banglay likhi"))
        assertTrue(good >= words * 0.9)
    }

    @Test fun learnsChoices() {
        val e = load()
        assertNotEquals(canon("কড়ি"), e.phonetic("kori", listOf()).first())
        e.user.learn(null, "kori", canon("কড়ি"))
        assertEquals(canon("কড়ি"), e.phonetic("kori", listOf()).first())
        repeat(3) { e.user.learn("রাহুল", null, "ভাই") }
        assertEquals("ভাই", e.next(listOf("রাহুল")).first())
    }

    @Test fun userModelSurvivesRestart() {
        val f = File.createTempFile("user", ".txt")
        UserModel(f).apply { learn(null, "abba", "আব্বা"); learn("আব্বা", null, "আসছে"); save() }
        val again = UserModel(f)
        assertEquals(mapOf("আব্বা" to 1), again.choices("abba")); assertEquals(mapOf("আসছে" to 1), again.after("আব্বা"))
        f.delete()
    }

    @Test fun predictions() {
        for (c in listOf("", "আমি", "তুমি কেমন", "আমি তোমাকে", "আমার", "ধন্যবাদ", "বাংলাদেশের"))
            println("NEXT  [$c] -> " + shared.next(c.split(' ').filter { it.isNotEmpty() }, 6))
        println("BANGLA বাং -> " + shared.bangla("বাং", listOf()))
        println("ENGLISH helo/the/Tomo -> " + shared.english("helo", listOf()) + shared.english("the", listOf()) + shared.english("Tomo", listOf()))
        println("PARTIAL bangl/bhalob/k -> " + shared.phonetic("bangl", listOf()) + shared.phonetic("bhalob", listOf()) + shared.phonetic("k", listOf()))
        // What the bar offers while typing exactly, by the letters in the recordings.
        for ((b, w) in listOf("তুমি কেমন" to "ach", "তুমি কেমন" to "achO", "" to "t", "" to "tumi", "গতকাল বৃষ্টির" to "modh", "বৃষ্টির মধ্যে" to "ofi", "অফিস" to "th", "থেকে" to "ba", "থেকে" to "baR", "হঠাৎ" to "ras", "রাস্তায়" to "rohi", "রহিমের" to "so", "সঙ্গে" to "de", "চাঁদটা আজ" to "khu", "খুব" to "sun", "মা আমার" to "jon", "জন্য" to "go", "মাছ রান্না" to "korech", "দুঃখের বিষয়" to "bidz", "না, তাই" to "fes", "ফেসবুকে" to "ch", "আমি" to "parin", "" to "valo", "" to "jabo"))
            println("PARTIAL [$b] $w -> " + (shared.phonetic(w, b.split(' ').filter { it.isNotEmpty() }, 9, smart = false) - shared.avro.convert(w)).take(6))
        assertEquals(6, shared.next(listOf("xyz"), 6).size)
        assertEquals("আছো", shared.next(listOf("তুমি", "কেমন")).first())
        assertEquals("আমি", shared.next(listOf()).first())
        assertTrue("hello" in shared.english("helo", listOf()))
        assertFalse(shared.isWord("অ\u09beমি"))
        assertFalse(shared.phonetic("bangl", listOf()).first().startsWith("বাংলাদেশ"))
    }

    @Test fun englishSlips() {
        val rows = javaClass.getResource("/english_slips.tsv")!!.readText().lines().filter { '\t' in it }.map { it.split('\t') }.filter { shared.english(it[1], listOf(), 1).isNotEmpty() }
        var one = 0; var three = 0; val t = System.nanoTime(); var worst = 0L; val missed = ArrayList<String>()
        for ((i, r) in rows.withIndex()) {
            val u = System.nanoTime(); val s = shared.english(r[0], listOf()).filter { it != r[0] }.map { it.lowercase() }; if (i > 300) worst = maxOf(worst, System.nanoTime() - u)
            if (s.firstOrNull() == r[1]) one++; if (r[1] in s.take(3)) three++ else missed.add("${r[0]}>${r[1]}:${s.take(3)}")
        }
        println("ENGLISH slips n=${rows.size} first=${100 * one / rows.size}% top3=${100 * three / rows.size}% ${(System.nanoTime() - t) / rows.size / 1000}us avg ${worst / 1000}us worst")
        println("ENGLISH missed ${missed.take(25)}")
        for (w in listOf("p", "pro", "proc", "procas", "procast", "procasti", "procastin", "procastinit", "procastinition", "teh", "dont", "im", "definately", "recieve", "tommorow", "becuase", "Helo", "HELO", "bangla", "goo", "wha", "intersting", "enviroment", "restaraunt", "shis", "photosynthesis", "fotosynthesis", "psycology", "mitochondra", "onomatopia", "entreprenur", "phenomanon", "serendip", "th", "be", "com", "stu"))
            println("ENGLISH $w -> ${shared.english(w, listOf()).drop(1).take(5)}")
        for (c in listOf("i", "I am", "how are", "thank", "what are you", "see you", "good", "I want to", "can you", "I have been", "let me", "happy", "as soon", "nice to"))
            println("ENGLISH [$c] -> ${shared.nextEnglish(c.split(' '), 5)}  +t ${shared.english("t", c.split(' ')).drop(1).take(3)}")
        println("ENGLISH on avro " + listOf("procrastination", "procastinition", "computer", "meeting", "assignment", "korechilam", "bhalobasa", "amader", "jacchi", "bujhlam", "dekhechi").map { it to shared.englishMeant(it) })
        assertEquals("procrastination", shared.english("procastinition", listOf())[1])
        assertTrue(three > rows.size * 0.85)
    }

    @Test fun anyInputIsSafe() {
        val r = java.util.Random(1); val cs = "abcdefghijklmnopqrstuvwxyzTDNRSOIUJGHZ`,:^$'-"
        repeat(3000) { val s = (0..r.nextInt(14)).map { cs[r.nextInt(cs.length)] }.joinToString(""); assertTrue(shared.phonetic(s, listOf("আমি")).isNotEmpty()) }
        shared.phonetic("a".repeat(300), listOf())
    }

    /** Spellings by people who were not part of the training data. Needs BK_DATA; skipped without it. */
    @Test fun realSpellings() {
        val dir = System.getenv("BK_DATA") ?: return
        for ((name, split) in listOf("dev" to "dev")) {
            val rows = File("$dir/dakshina_dataset_v1.0/bn/lexicons/bn.translit.sampled.$split.tsv").readLines()
                .map { it.split('\t') }.filter { it[1].matches(Regex("[a-z]+")) }
            var n = 0; var one = 0; var three = 0; var known = 0; var oneK = 0; var time = 0L; var worst = 0L
            rows.forEachIndexed { i, (b0, r) ->
                if (i % 4 != 0) return@forEachIndexed
                val b = canon(b0)
                for (k in 1 until r.length) shared.phonetic(r.substring(0, k), listOf("এবং"))
                val t = System.nanoTime(); val s = shared.phonetic(r, listOf("এবং")); val d = System.nanoTime() - t
                time += d; if (i > 400) worst = maxOf(worst, d)
                n++; if (s[0] == b) one++; if (b in s.take(3)) three++
                if (shared.isWord(b)) { known++; if (s[0] == b) oneK++ }
            }
            println("REAL $name n=$n first=${100 * one / n}% top3=${100 * three / n}% | in dictionary $known, first=${100 * oneK / known}% | ${time / n / 1000}us avg, ${worst / 1000}us worst")
        }
    }
}
