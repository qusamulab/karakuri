package io.github.qusamulab.karakuri

import android.content.Context
import android.content.SharedPreferences
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout

internal fun View.hideKeyboard() {
    (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
        .hideSoftInputFromWindow(windowToken, 0)
    clearFocus()
}

internal class ScriptPanel(
    c: Context,
    private val session: Session,
    private val prefs: SharedPreferences,
    private val example: String,
    private val files: ScriptFiles?
) : LinearLayout(c) {
    private val scripts = Scripts(c,session)
    private val editor = c.input(prefs.getString("draft", null) ?: example, "// JavaScript", false, true)
    private val runButton = c.chip(context.getString(R.string.karakuri_run), MINT, BG) { runCode() }
    private val status = c.label(context.getString(R.string.karakuri_preview),12,SUB)
    private val saveDraft = Runnable { persist() }

    init {
        orientation = VERTICAL
        pad(14,8)
        val top = put(c.line(), MATCH, 42)
        top.put(c.label("JavaScript",15,INK,true),0,MATCH,1f)
        top.put(c.chip("API", TEAL, MINT) { api() },54,36)
        top.put(c.chip("Open") { load() },58,36,before=6)
        top.put(c.chip("Save") { save() },58,36,before=6)
        put(editor, MATCH, 0,1f,top=6)
        editor.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                removeCallbacks(saveDraft)
                postDelayed(saveDraft, 450)
            }
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        })
        val footer = put(c.line(),MATCH,54,top=4)
        footer.put(status,0,MATCH,1f)
        footer.put(runButton,108,44,before=4)
    }

    fun compact(enabled: Boolean) {
        val mode = if (enabled) GONE else VISIBLE
        if (getChildAt(0).visibility == mode) return
        getChildAt(0).visibility = mode
        getChildAt(2).visibility = mode
    }

    private fun persist() {
        prefs.edit().putString("draft",editor.text.toString()).apply()
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(saveDraft)
        persist()
        stopRun()
        super.onDetachedFromWindow()
    }

    private fun load() {
        editor.hideKeyboard()
        val names = prefs.all.keys.filter { it.startsWith("src.") }.map { it.drop(4) }.sorted()
        val fileOption = if (files == null) emptyList() else listOf("Import a .js file")
        context.choices("Open script", fileOption + listOf("Restore example", "New script") + names) { selection ->
            val index = selection - fileOption.size
            if (index < 0) {
                files?.read { source ->
                    if (isAttachedToWindow) context.sheet("Import script") { d ->
                        note("Opening this script replaces your draft. Review the code before running it.")
                        note(source.take(320), INK, 13, mono=true)
                        put(context.chip("Open in editor", MINT, BG) {
                            editor.setText(source)
                            editor.setSelection(0)
                            persist()
                            d.dismiss()
                        },MATCH,46,top=16)
                    }
                }
                return@choices
            }
            fun replace() {
                editor.setText(when(index) {
                    0 -> example
                    1 -> ""
                    else -> prefs.getString("src."+names[index-2], "") ?: ""
                })
                editor.setSelection(0)
            }
            context.sheet(if (index < 2) "Replace draft?" else names[index-2]) { d ->
                note("Opening this script replaces your draft. Save your current code first if you want to keep it.")
                put(context.chip("Open", MINT, BG) { replace(); d.dismiss() }, MATCH, 46, top=16)
                if (index >= 2) put(context.chip("Delete saved script",CARD,HOT) {
                    context.sheet("Delete script?") { confirm ->
                        note(names[index-2], INK)
                        put(context.chip("Delete",CARD,HOT) {
                            prefs.edit().remove("src."+names[index-2]).apply()
                            confirm.dismiss()
                            d.dismiss()
                        },MATCH,46,top=12)
                    }
                },MATCH,46,top=8)
            }
        }
    }

    private fun save() {
        editor.hideKeyboard()
        context.sheet("Save script as") { d ->
            val name = put(context.input("", "Script name", false),MATCH,50,top=6)
            put(context.chip("Save",MINT,BG) {
                val text = name.text.toString().trim()
                val key = "src.$text"
                fun write() {
                    prefs.edit().putString(key,editor.text.toString()).apply()
                    context.notice("Saved “$text”")
                    d.dismiss()
                }
                when {
                    text.isBlank() -> context.notice("Enter a name.")
                    !prefs.contains(key) -> write()
                    else -> context.sheet("Replace saved script?") { confirm ->
                        note(text,INK)
                        put(context.chip("Replace",MINT,BG) { confirm.dismiss(); write() },MATCH,46,top=14)
                    }
                }
            }, MATCH,46,top=12)
            if (files != null) put(context.chip("Export as a .js file") {
                files.write(name.text.toString().trim().ifEmpty { "karakuri" }, editor.text.toString())
                d.dismiss()
            }, MATCH,46,top=8)
        }
    }

    private fun api() {
        editor.hideKeyboard()
        context.sheet("JavaScript API") { d ->
            note("Scripts run on a copy of the game state. Use synchronous code. Each run has a 3-second limit.",INK)
            note("""game.ids()          // List IDs
game.get(id)        // Read
game.set(id, n)     // Set
game.add(id, n)     // Add
game.freeze(id)     // Freeze
game.freeze(id, false)
game.find(n)        // Match IDs
game.info(id)       // Details
game.watched()      // Watch IDs
game.history(id)    // Readings
console.log(value)  // Print""", MINT, 13, 14, true)
            note("Tap a variable to insert its ID at the cursor. Use BigInt for LONG values outside the safe integer range.")
            session.bank.fields.forEach { f ->
                put(context.label("${f.id}   ·   ${f.label}   ${f.state.number.display()}",14).apply {
                    pad(10)
                    pressable(CARD) {
                        val a = editor.selectionStart.coerceAtLeast(0)
                        val b = editor.selectionEnd.coerceAtLeast(0)
                        editor.text.replace(minOf(a,b), maxOf(a,b), org.json.JSONObject.quote(f.id))
                        d.dismiss()
                    }
                },MATCH,42,top=6)
            }
        }
    }

    private fun stopRun() {
        scripts.stop()
        runButton.text = context.getString(R.string.karakuri_run)
        status.text = context.getString(R.string.karakuri_preview)
    }

    private fun runCode() {
        editor.hideKeyboard()
        if (scripts.running) { stopRun(); return }
        persist()
        runButton.text = context.getString(R.string.karakuri_stop)
        status.text = context.getString(R.string.karakuri_running)
        scripts.run(editor.text.toString()) { result ->
            stopRun()
            if (!isAttachedToWindow) return@run
            result.onSuccess { preview(it) }.onFailure { e ->
                context.sheet("Script error") { d ->
                    note(e.message?.take(1800) ?: "Could not run script.", HOT, 14, mono=true)
                    note("No changes applied.")
                    put(context.chip("Back to editor") { d.dismiss() },MATCH,46,top=16)
                }
            }
        }
    }

    private fun preview(result: ScriptResult) = context.sheet("Run results") { d ->
        if (result.log.isNotBlank()) {
            note("CONSOLE", SUB, 12)
            note(result.log.trimEnd(), INK, 14, 6, true).apply {
                setTextIsSelectable(true); pad(12,12); background=context.box(CARD)
            }
        }
        val count = result.change.new.size
        if (count == 0) {
            note("No changes.", INK)
            put(context.chip("Close") { d.dismiss() }, MATCH, 46, top=16)
        } else {
            note("Proposed edits  ·  $count", MINT, 14, 16)
            note(result.change.detail(session.bank), INK, 15)
            val row = put(context.line(),MATCH,48,top=18)
            row.put(context.chip("Cancel") { d.dismiss() },0,46,1f)
            row.put(context.chip("Apply",MINT,BG) {
                try {
                    session.applyPreview(result.input,result.change)
                    context.notice("Changes applied.")
                } catch (e: IllegalArgumentException) {
                    context.notice(e.message ?: "Run the script again.")
                }
                d.dismiss()
            },0,46,1f,before=8)
        }
    }
}
