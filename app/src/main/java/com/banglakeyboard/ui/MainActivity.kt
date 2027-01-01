package com.banglakeyboard.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.banglakeyboard.engine.UserModel
import com.banglakeyboard.ime.BanglaImeService
import com.banglakeyboard.ime.Mode
import com.banglakeyboard.ime.Prefs

/** Set-up steps, a place to try typing, and the settings. */
class MainActivity : Activity() {
    private lateinit var enable: Button
    private lateinit var choose: Button
    private val manager get() = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
    private fun px(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val prefs = Prefs(this)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(20), px(16), px(20), px(32)) }
        fun text(s: String, size: Float = 15f, top: Int = 0, bold: Boolean = false) = TextView(this).apply {
            text = s; textSize = size; setPadding(0, px(top), 0, px(6)); if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD); col.addView(this)
        }
        fun button(tap: () -> Unit) = Button(this).apply { isAllCaps = false; textSize = 16f; gravity = Gravity.CENTER; setOnClickListener { tap() }; col.addView(this, MATCH_PARENT, px(54)) }

        text("অনুরণন", 28f, bold = true)
        text("by Shishir")
        enable = button { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }
        choose = button { manager.showInputMethodPicker() }
        text("Try it here", 17f, 18, true)
        col.addView(EditText(this).apply { hint = "ami banglay likhi"; minLines = 2; gravity = Gravity.TOP; inputType = 0x24001 }, MATCH_PARENT, WRAP_CONTENT)

        text("Bangla layout", 17f, 18, true)
        fun <T> choices(all: List<Pair<T, String>>, now: T, set: (T) -> Unit) = col.addView(RadioGroup(this).apply {
            for ((v, name) in all) addView(RadioButton(context).apply { text = name; textSize = 16f; id = android.view.View.generateViewId(); isChecked = v == now; setOnClickListener { set(v) } }, MATCH_PARENT, px(46))
        })
        choices(Mode.entries.filter { it.isBangla }.map { it to it.title }, prefs.bangla) { prefs.bangla = it; prefs.mode = it }
        text("Theme", 17f, 18, true)
        choices(listOf("dark" to "Black", "light" to "Light", "system" to "Same as phone"), prefs.theme) { prefs.theme = it }

        text("Typing", 17f, 18, true)
        fun switch(name: String, on: Boolean, set: (Boolean) -> Unit) =
            col.addView(Switch(this).apply { text = name; textSize = 16f; isChecked = on; setOnCheckedChangeListener { _, v -> set(v) } }, MATCH_PARENT, px(50))
        switch("Replace casual spellings as I type (valo → ভালো)", prefs.smart) { prefs.smart = it }
        switch("Vibrate on key press", prefs.vibrate) { prefs.vibrate = it }
        switch("Sound on key press", prefs.sound) { prefs.sound = it }
        switch("Learn the words I use", prefs.learn) { prefs.learn = it }
        switch("Save copied text for an hour (pinned stays)", prefs.clipboard) { prefs.clipboard = it }
        button {
            AlertDialog.Builder(this).setMessage("Forget every word and habit the keyboard has learned from you?")
                .setPositiveButton("Forget") { _, _ ->
                    BanglaImeService.engine?.user?.clear() ?: UserModel(BanglaImeService.userFile(filesDir)).clear()
                    BanglaImeService.userFile(filesDir).delete()
                    Toast.makeText(this, "Learned words cleared", Toast.LENGTH_SHORT).show()
                }.setNegativeButton("Cancel", null).show()
        }.text = "Clear learned words"

        text("Privacy", 17f, 18, true)
        text("This keyboard has no internet permission. What you type, copy and teach it stays on this phone.")
        text("About", 17f, 18, true)
        text("অনুরণন ${packageManager.getPackageInfo(packageName, 0).versionName}\nMade by Shishir (শিশির)")
        text("Credits", 17f, 18, true)
        text(assets.open("credits.txt").bufferedReader().readText(), 13f)
        setContentView(ScrollView(this).apply { fitsSystemWindows = true; addView(col) })
    }

    override fun onWindowFocusChanged(focus: Boolean) { super.onWindowFocusChanged(focus); if (focus) steps() }
    override fun onResume() { super.onResume(); steps() }

    private fun steps() {
        val on = manager.enabledInputMethodList.any { it.packageName == packageName }
        val used = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.startsWith("$packageName/") == true
        enable.text = if (on) "✓  1. Keyboard turned on" else "1. Turn on অনুরণন"
        choose.text = if (used) "✓  2. Keyboard selected" else "2. Select অনুরণন"
        choose.isEnabled = on
    }
}
