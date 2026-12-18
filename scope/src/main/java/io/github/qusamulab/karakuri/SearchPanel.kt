package io.github.qusamulab.karakuri

import android.content.Context
import android.util.TypedValue
import android.view.View
import android.view.WindowManager.LayoutParams
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout

/** Keeps the current input separate from the previous committed search frame. */
internal class SearchPanel(
    private val a: Context,
    private val search: Search,
    private val initial: String,
    private val render: () -> Unit
) {
    private var mode = Mode.EXACT
    private var kind: Kind? = null
    private var query = initial
    private var upper = ""

    fun mount(pane: LinearLayout) {
        val row=pane.put(a.line(),MATCH,48,top=12)
        row.pad(14)
        row.put(a.chip((kind?.name ?: "All")+" ▾") {
            a.choices("Value type", listOf("All") + Kind.entries.map { it.name }, (kind?.ordinal ?: -1)+1) {
                kind=Kind.entries.getOrNull(it-1); render()
            }
        },65,44)
        row.put(a.chip(mode.label+" ▾") {
            val choices = Mode.entries.filter { !it.comparison || search.active }
            a.choices("Search mode", choices.map {
                when(it) {
                    Mode.NAME -> "Name   Label or variable ID"
                    Mode.BASE -> "Snapshot   Save current values"
                    Mode.HIGHER -> "Increased"
                    Mode.LOWER -> "Decreased"
                    Mode.SAME -> "Unchanged"
                    Mode.CHANGED -> "Changed"
                    Mode.DELTA -> "Delta   Current minus previous"
                    Mode.MORE -> "Above   >"
                    Mode.LESS -> "Below   <"
                    Mode.BETWEEN -> "Range   Includes both limits"
                    else -> "Exact   ="
                }
            }, choices.indexOf(mode)) {
                val next = choices[it]
                if (next == Mode.NAME && mode != Mode.NAME) query = ""
                if (mode == Mode.NAME && next != Mode.NAME) query = initial
                mode = next
                render()
            }
        }, 86,44,before=6)
        val shown = when(mode.inputs) {
            0 -> if (mode.comparison) "Previous" else "All"
            2 -> if (upper.isEmpty()) "Range" else "$query–$upper"
            else -> query.ifBlank { if (mode == Mode.NAME) "Name / ID" else "Value" }
        }
        val value = row.put(a.label(shown,16,if (mode.inputs==0 || query.isBlank()) SUB else INK,true,true),0,44,1f,6)
        value.pad(6)
        value.setAutoSizeTextTypeUniformWithConfiguration(10,17,1,TypedValue.COMPLEX_UNIT_SP)
        if (mode.inputs > 0) {
            value.contentDescription = "Search value $shown"
            value.pressable(0xff0a101c.toInt(),10,EDGE) { enterValue() }
        }
        row.put(a.chip(if (search.active) "Refine" else "Search",MINT,BG) {
            if ((mode.inputs > 0 && query.isBlank()) || (mode.inputs == 2 && upper.isBlank())) enterValue()
            else scan()
        },68,44,before=6)
    }

    private fun enterValue() = a.sheet(if (mode == Mode.NAME) "Search by name" else "Search value") { d ->
        note("${kind?.name ?: "All"}   ·   ${mode.label}")
        val hint = when {
            mode == Mode.NAME -> "Name or ID"
            mode.inputs == 2 -> "Minimum"
            else -> "Value"
        }
        val first = put(a.input(query, hint, numeric = mode != Mode.NAME), MATCH, 50, top=10)
        val last = if (mode.inputs==2) put(a.input(upper,"Maximum"),MATCH,50,top=8) else first
        val error=note("",HOT,13).apply { visibility=View.GONE }
        fun submit(doScan: Boolean) {
            try {
                val q = first.text.toString().trim()
                require(q.isNotEmpty()) { "Enter a search term." }
                val n = if (mode != Mode.NAME) decimal(q) else null
                if (mode.inputs==2) {
                    require(n != null && n <= decimal(last.text.toString())) { "Check the minimum and maximum." }
                    upper=last.text.toString()
                }
                query=q
                d.dismiss()
                if (doScan) scan() else render()
            } catch (e: IllegalArgumentException) { error.text=e.message; error.visibility=View.VISIBLE }
        }
        val actions=put(a.line(),MATCH,48,top=12)
        actions.put(a.chip(if (mode == Mode.NAME) "Set name" else "Set value") { submit(false) },0,46,1f)
        actions.put(a.chip(if(search.active) "Refine" else "Search",MINT,BG) { submit(true) },0,46,1f,8)
        first.requestFocus()
        if (last!=first) first.imeOptions=EditorInfo.IME_ACTION_NEXT
        last.setOnEditorActionListener { _,action,_ ->
            if(action==EditorInfo.IME_ACTION_DONE) { submit(true); true } else false
        }
        d.window?.setSoftInputMode(LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or
            LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    }

    private fun scan() {
        try {
            search.scan(mode,kind,query,upper)
            if (mode == Mode.BASE) mode = Mode.CHANGED
            render()
        } catch (e: IllegalArgumentException) { a.notice(e.message ?: "Search failed.") }
    }
    fun goBack(clear: Boolean) {
        if (clear) search.clear() else search.back()
        val frame=search.latest
        mode=frame?.mode ?: Mode.EXACT
        kind=frame?.type
        query=frame?.a ?: initial
        upper=frame?.b ?: ""
        render()
    }
}
