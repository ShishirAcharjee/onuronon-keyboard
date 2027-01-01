package com.banglakeyboard

import com.banglakeyboard.engine.FixedLayouts
import com.banglakeyboard.engine.FixedLayouts.REPH_KEY
import com.banglakeyboard.engine.canon
import com.banglakeyboard.ime.*
import org.junit.Assert.*
import org.junit.Test

class LayoutTest {
    @Test fun logicalOrder() {
        fun t(keys: String, want: String, base: String = "") = assertEquals(canon(want), FixedLayouts.logical(canon(keys), base))
        t("আমি", "আমি"); t("ামি", "আমি"); t("ভাি", "ভাই"); t("ক্ষ", "ক্ষ"); t("কো", "কো"); t("কো", "কো")
        t("্া", "আ"); t("বাংলাদেশ", "বাংলাদেশ"); t("ি", "কি", "ক"); t("যাি", "যাই"); t("ক${REPH_KEY}ম", "কর্ম")
    }

    @Test fun bijoyOrder() {
        fun t(keys: String, want: String, base: String = "") = assertEquals(canon(want), FixedLayouts.visual(canon(keys), base))
        t("্ামি", "আমি".let { "আম" } + "ি")                 // a sign waiting for its letter shows at the end
        t("্ািম", "আমি"); t("িক", "কি"); t("েক", "কে"); t("েকা", "কো"); t("েকৌ", "কৌ")
        t("িক্ষ", "ক্ষি"); t("েশ্রণ", "শ্রেণ"); t("কম$REPH_KEY", "কর্ম"); t("েমঘ", "মেঘ"); t("িবশ্ব", "বিশ্ব")
        t("তািম", "তামি"); t("ভা্ি", "ভাই"); t("েপ্রম", "প্রেম"); t("িবদ্যালয়", "বিদ্যালয়"); t("ৈত$REPH_KEY", "র্তৈ")
        t("িত", "কতি", "ক"); t("া", "কা", "ক")
    }

    /** Each fixed layout must be able to write every letter, by key, shift or long press. */
    @Test fun everyLetterIsReachable() {
        val need = canon("অ আ ই ঈ উ ঊ ঋ এ ঐ ও ঔ ক খ গ ঘ ঙ চ ছ জ ঝ ঞ ট ঠ ড ঢ ণ ত থ দ ধ ন প ফ ব ভ ম য র ল শ ষ স হ ড় ঢ় য় ৎ ং ঃ ঁ া ি ী ু ূ ৃ ে ৈ ো ৌ ্").split(' ')
        for (m in Mode.entries.filter { it.isFixed }) {
            val have = Boards.letters(m).rows.flatten().flatMap { k -> listOf(k.out, k.shiftOut) + k.more.map { it.second } }.toSet()
            assertEquals(m.name, emptyList<String>(), need.filter { it !in have })
        }
    }
}
