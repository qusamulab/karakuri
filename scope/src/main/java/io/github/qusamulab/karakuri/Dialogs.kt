package io.github.qusamulab.karakuri

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast

internal fun Context.notice(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

internal fun Context.input(initial: String, hintText: String, numeric: Boolean = true, code: Boolean = false) = EditText(this).apply {
    inputType = if (numeric) InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
        else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
            (if (code) InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0)
    filters = arrayOf(InputFilter.LengthFilter(if (code) 24000 else 48))
    setText(initial)
    hint = hintText
    setHintTextColor(SUB)
    setTextColor(INK)
    textSize = if (code) 14f else 17f
    if (code || numeric) typeface = Typeface.MONOSPACE
    isSingleLine = !code
    if (code) {
        gravity = Gravity.TOP or Gravity.START
        setHorizontallyScrolling(false)
        setLineSpacing(0f,1.2f)
    }
    imeOptions = if (code) EditorInfo.IME_FLAG_NO_EXTRACT_UI else EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
    background = box(0xff0b101c.toInt(), 10, EDGE)
    pad(12, 10)
    setSelectAllOnFocus(numeric)
}

internal fun Context.sheet(title: String, build: LinearLayout.(Dialog) -> Unit) {
    val dialog = Dialog(this, android.R.style.Theme_Material_Dialog_NoActionBar)
    dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
    val window = dialog.window!!
    window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
    window.setDimAmount(.64f)
    window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    val wrap = line(true).apply { background = box(BG, 20, EDGE); pad(18, 14) }
    val bar = wrap.put(line(), MATCH, 44)
    bar.put(label(title,18,INK,true), 0, MATCH,1f)
    bar.put(icon("close","Close") { dialog.dismiss() },44,44)
    val content = line(true)
    val scroll = ScrollView(this).apply {
        isVerticalScrollBarEnabled = true
        addView(content)
    }
    wrap.put(scroll, MATCH, WRAP, top=4)
    content.build(dialog)
    dialog.setContentView(wrap)
    dialog.setCanceledOnTouchOutside(true)
    dialog.show()
    window.setLayout(minOf(resources.displayMetrics.widthPixels - dp(24), dp(520)), WRAP)
}

internal fun LinearLayout.note(text: String, color: Int = SUB, size: Int = 14, top: Int = 8, mono: Boolean = false) =
    put(context.label(text, size, color).apply {
        isSingleLine = false
        setHorizontallyScrolling(false)
        ellipsize = null
        setLineSpacing(0f,1.18f)
        if (mono) typeface = Typeface.MONOSPACE
    }, MATCH, WRAP, top=top)

internal fun Context.choices(title: String, items: List<String>, selected: Int = -1, pick: (Int) -> Unit) = sheet(title) { d ->
    items.forEachIndexed { index, titleText ->
        val active = index == selected
        put(context.label(titleText, 15, if (active) MINT else INK).apply {
            pad(14)
            pressable(if (active) TEAL else CARD) {
                d.dismiss()
                pick(index)
            }
        }, MATCH, 46, top=5)
    }
}

internal fun Context.guide(sample: String) = sheet("Using karakuri") { d ->
    if (sample.isNotEmpty()) {
        note("Quick start", MINT, 15)
        note(sample, INK)
    }
    note("01    Narrow your search", MINT, 15, 18)
    note("Each search filters the current results. If you don't know the starting value, choose Snapshot and tap Search. Play a turn, then filter by Increased or Changed.", INK)
    note("02    Edit, freeze and watch", MINT, 15, 18)
    note("Tap a row to edit its value, the snowflake to freeze it, or the star to watch it. Use Select for batch edits. In Watch, tap a chart for recent readings or Presets to save and restore a group of values.", INK)
    note("03    Run JavaScript", MINT, 15, 18)
    note("Scripts work on a copy of the game state. Review the proposed changes and tap Apply to update the game.", INK)
    note("Your presets, watchlist and scripts stay on this device. Freezes, searches and edit history last for the current session.", SUB, 13, 18)
    put(context.chip("Close", MINT, BG) { d.dismiss() }, MATCH, 46, top=20)
}

internal fun State.caption() = raw.display() + if (frozen) " [frozen]" else ""
internal fun Change.detail(bank: ValueBank): String = new.entries.joinToString("\n") { (id, state) ->
    "${bank[id].label}   ${old.getValue(id).caption()}  →  ${state.caption()}"
}

internal fun Context.editDialog(session: Session, ids: List<String>, done: () -> Unit) {
    val one = ids.singleOrNull()?.let { session.bank[it] }
    val flags = session.snapshot().filterKeys { it in ids }
    sheet(one?.label ?: "Edit ${ids.size} values") { d ->
        if (one != null) {
            note("${one.id}  ·  ${one.kind}", MINT, 14, mono=true)
            if (one.kind.numeric) note("Range   ${one.min.display()} to ${one.max.display()}", SUB, 13)
        } else {
            note(ids.joinToString(", ") { session.bank[it].label }, INK)
            note("Leave the value blank to change only the freeze setting.")
        }
        val input = put(context.input(one?.state?.raw?.display() ?: "", "New value", one?.kind?.numeric != false), MATCH, 52, top=16)
        if (one?.kind == Kind.STRING) { input.filters = arrayOf(InputFilter.LengthFilter(one.max.toInt())); input.setText(one.state.raw.toString()) }
        var freeze: Boolean? = one?.state?.frozen
        val toggle = put(context.line(), MATCH, 48, top=8)
        val buttons = mutableListOf<android.widget.TextView>()
        val states = if (one == null) listOf(null,false,true) else listOf(false,true)
        fun update() {
            buttons.forEachIndexed { i, b ->
                val on = freeze == states[i]
                b.setTextColor(if (on) MINT else SUB)
                b.pressable(if (on) TEAL else CARD, 10, if (on) MINT else EDGE) {
                    freeze = states[i]; update()
                }
            }
        }
        for ((i,state) in states.withIndex()) {
            val text = when(state) { true -> "Freeze"; false -> "Unfreeze"; null -> "Keep" }
            buttons += toggle.put(context.label(text,13,center=true), 0, 42, 1f, if (i == 0) 0 else 6)
        }
        update()
        val error = note("",HOT,13).apply { visibility = View.GONE }
        fun applyEdit(reset: Boolean) {
            try {
                require(flags.all { (key,state) -> session.bank[key].state == state }) { "The value changed while editing. Reopen the editor." }
                val raw = input.text.toString()
                require(reset || one?.kind == Kind.STRING || raw.isNotEmpty() || (one == null && freeze != null)) { "Enter a value or change the freeze setting." }
                session.edit(ids, if (reset) null else if (one?.kind == Kind.STRING) raw else raw.ifEmpty { null }, freeze, reset)
                d.dismiss()
                done()
            } catch (e: IllegalArgumentException) {
                error.text = e.message
                error.visibility = View.VISIBLE
            }
        }
        val buttonsRow = put(context.line(), MATCH, 48, top=14)
        buttonsRow.put(context.chip("Reset") { applyEdit(true) },0,46,1f)
        buttonsRow.put(context.chip("Apply",MINT,BG) { applyEdit(false) },0,46,1f,10)
        input.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_DONE) { applyEdit(false); true } else false
        }
    }
}
