package io.github.qusamulab.karakuri

import android.app.Activity
import android.content.pm.ApplicationInfo
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/** Wrap an Activity's own content. The inspector is never mounted in a non-debuggable app. */
object Karakuri {
    @JvmStatic @JvmOverloads
    fun wrap(
        activity: Activity,
        content: View,
        bank: ValueBank,
        initialQuery: String = "",
        example: String = "for (const id of game.ids()) {\n  console.log(id, game.get(id));\n}",
        tip: String = "",
        storage: String = "karakuri",
        files: ScriptFiles? = null
    ): View {
        if (activity.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0) return content
        bank.checkThread()
        return Inspector(activity, content, Session(bank), initialQuery, example, tip, storage, files)
    }
}

private class Inspector(
    private val a: Activity,
    private val game: View,
    private val session: Session,
    private val initial: String,
    example: String,
    private val tip: String,
    storage: String,
    files: ScriptFiles?
) : FrameLayout(a) {
    private val bank = session.bank
    private val search = session.search
    private val prefs = a.getSharedPreferences(storage, 0)
    private val dock = a.line(true)
    private val tabs = a.line()
    private val header = a.line()
    private val pane = a.line(true)
    private val bubble = a.icon("logo","Open karakuri",BG,29)
    private val scripts = ScriptPanel(a,session,prefs,example,files)
    private val adapter = Rows()
    private val list = ListView(a).apply {
        divider = ColorDrawable(EDGE)
        dividerHeight = 1
        setPadding(a.dp(10),0,a.dp(10),a.dp(6))
        clipToPadding = false
        isVerticalScrollBarEnabled = true
    }
    private var tab = 0
    private var selected = linkedSetOf<String>()
    private var multi = false
    private var mode = Mode.EXACT
    private var kind: Kind? = null
    private var query = initial
    private var upper = ""
    private val info = a.label("",12,SUB)
    private val count = a.label("",12,SUB,true)
    private val empty = a.label("",14,SUB,center=true).apply {
        isSingleLine = false; pad(20); setHorizontallyScrolling(false)
    }
    private val controls = a.line()
    private var unsubscribe: (() -> Unit)? = null
    private val date = SimpleDateFormat("HH:mm:ss", Locale.ROOT)
    private var expanded = true
    private var dragX = 0f
    private var dragY = 0f
    private var firstX = 0f
    private var firstY = 0f
    private var moved = false
    private var visibleFields = emptyList<Field>()

    init {
        val saved = prefs.getStringSet("watch", emptySet()).orEmpty()
        bank.fields.filter { it.id in saved }.forEach { session.watch += it.id }
        setBackgroundColor(BG)
        addView(game)
        addView(dock)
        dock.setBackgroundColor(BG)
        dock.put(header, MATCH, 52)
        header.pad(10)
        header.put(a.icon("logo","karakuri",MINT,25),38,44)
        header.put(a.label("karakuri",20,INK,true),WRAP,MATCH,before=3)
        header.put(info,0,MATCH,1f,10)
        header.put(a.icon("help","Help") { a.guide(tip) },42,44)
        header.put(a.icon("fold","Minimize", INK,22) { expand(false) },42,44)
        dock.put(tabs,MATCH,43)
        dock.put(View(a).apply { setBackgroundColor(EDGE) },MATCH,1)
        dock.put(pane,MATCH,0,1f)
        addView(bubble,LayoutParams(a.dp(54),a.dp(54),Gravity.END or Gravity.BOTTOM).apply {
            rightMargin=a.dp(16); bottomMargin=a.dp(78)
        })
        bubble.elevation = a.dp(8).toFloat()
        bubble.pressable(MINT,27) { expand(true) }
        bubble.visibility = GONE
        bubble.setOnTouchListener { v,e ->
            when(e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dragX=e.rawX-v.x; dragY=e.rawY-v.y; firstX=e.rawX; firstY=e.rawY; moved=false
                    v.isPressed = true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (abs(e.rawX-firstX)+abs(e.rawY-firstY) > a.dp(6)) moved=true
                    if (moved) {
                        v.x=(e.rawX-dragX).coerceIn(0f,(width-v.width).coerceAtLeast(0).toFloat())
                        v.y=(e.rawY-dragY).coerceIn(0f,(height-v.height).coerceAtLeast(0).toFloat())
                    }
                }
                MotionEvent.ACTION_UP -> { v.isPressed=false; if (!moved) v.performClick() }
                MotionEvent.ACTION_CANCEL -> v.isPressed=false
            }
            true
        }
        list.adapter = adapter
        list.emptyView = empty
        render()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        unsubscribe = bank.observe { update() }
        update()
    }
    override fun onDetachedFromWindow() {
        unsubscribe?.invoke()
        unsubscribe=null
        super.onDetachedFromWindow()
    }
    private fun expand(show: Boolean) {
        findFocus()?.hideKeyboard()
        expanded=show
        dock.visibility=if(show) VISIBLE else GONE
        bubble.visibility=if(show) GONE else VISIBLE
        requestLayout()
    }

    override fun onMeasure(w: Int, h: Int) {
        val wide = MeasureSpec.getSize(w)
        val tall = MeasureSpec.getSize(h)
        // Make room for the editor while an on-screen keyboard occupies the window.
        val keyboard = if (android.os.Build.VERSION.SDK_INT >= 30) {
            rootWindowInsets?.isVisible(android.view.WindowInsets.Type.ime()) == true
        } else resources.displayMetrics.heightPixels - tall > a.dp(140)
        val focusEditor = expanded && tab == 3 && keyboard && scripts.hasFocus()
        val compact = focusEditor && tall < a.dp(280)
        val chrome = if (compact) GONE else VISIBLE
        if (header.visibility != chrome) { header.visibility = chrome; tabs.visibility = chrome }
        scripts.compact(compact)
        val side = !focusEditor && wide > tall && wide >= a.dp(635)
        val gameSize = if (!expanded) { if(side) wide else tall }
            else if (focusEditor) 0
            else if (side) (wide * .48f).toInt().coerceAtMost(wide-a.dp(340))
            else if (tall < a.dp(470)) 0
            else minOf((tall*.365f).toInt(),a.dp(350))
        fun resize(view: View, x: Int, y: Int, width: Int, height: Int) {
            (view.layoutParams as LayoutParams).apply {
                this.width=width; this.height=height; leftMargin=x; topMargin=y
            }
        }
        resize(game,0,0,if (side) gameSize else wide,if (side) tall else gameSize)
        resize(dock,if (side) gameSize else 0,if (side) 0 else gameSize,
            if (side) wide-gameSize else wide,if(side) tall else tall-gameSize)
        super.onMeasure(w,h)
    }
    override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int) {
        super.onSizeChanged(w,h,oldw,oldh)
        bubble.translationX=0f; bubble.translationY=0f
    }

    private fun render() {
        tabs.removeAllViews()
        val names = listOf("Search","Watch","History","Scripts")
        for (i in names.indices) {
            val active = tab == i
            val cell = tabs.put(a.line(true),0,MATCH,if (i == 3) 1.12f else 1f)
            cell.pressable(if(active) 0x0f67f0bf else 0,0) {
                if (tab != i) {
                    findFocus()?.hideKeyboard()
                    tab=i; multi=false; selected.clear(); render()
                }
            }
            val content = cell.put(a.line(),MATCH,0,1f)
            content.gravity=Gravity.CENTER
            val ink = if (active) MINT else SUB
            if (i < 3) content.put(a.icon(listOf("search","star","history")[i],names[i],ink,17),18,22)
            else content.put(a.label("JS",12,if (active) BG else INK,true,true).apply {
                background=a.box(if (active) MINT else EDGE,4)
            },22,19)
            content.put(a.label(names[i],12,ink,true,true),WRAP,MATCH,before=4)
            cell.put(View(a).apply { if (active) setBackgroundColor(MINT) },MATCH,2)
        }
        pane.removeAllViews()
        if (tab == 3) {
            pane.put(scripts,MATCH,MATCH)
        } else {
            if (tab == 0 && !multi) searchBar()
            pane.put(controls,MATCH,46)
            pane.put(list, MATCH,0,1f)
            pane.put(empty,MATCH,0,1f)
            list.emptyView = empty
            refreshRows()
            list.setSelection(0)
        }
        update()
    }

    private fun update() {
        val n = bank.fields.count { it.state.frozen }
        info.text = if (n==0) "●  Live" else "❄  $n frozen"
        info.setTextColor(if(n==0) MINT else COOL)
        if (tab != 3) {
            if (tab==2) controlBar()
            adapter.notifyDataSetChanged()
        }
    }

    private fun refreshRows() {
        visibleFields = when(tab) {
            0 -> search.candidates
            1 -> session.watch.map { bank[it] }
            else -> emptyList()
        }
        empty.text = when(tab) {
            0 -> "No matches.\nTap Back to restore the previous results."
            1 -> "Tap the star next to a search result\nto watch its value here."
            else -> "Your edits will appear here."
        }
        controlBar()
        adapter.notifyDataSetChanged()
    }

    private fun searchBar() {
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
                mode=choices[it]; render()
            }
        }, 86,44,before=6)
        val shown = when(mode.inputs) {
            0 -> if (mode.comparison) "Previous" else "All"
            2 -> if (upper.isEmpty()) "Range" else "$query–$upper"
            else -> query.ifBlank { "Value" }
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

    private fun enterValue() = a.sheet("Search value") { d ->
        note("${kind?.name ?: "All"}   ·   ${mode.label}")
        val first = put(a.input(query, if (mode.inputs==2) "Minimum" else "Value"),MATCH,50,top=10)
        val last = if (mode.inputs==2) put(a.input(upper,"Maximum"),MATCH,50,top=8) else first
        val error=note("",HOT,13).apply { visibility=GONE }
        fun submit(doScan: Boolean) {
            try {
                val q=first.text.toString()
                val n=decimal(q)
                if (mode.inputs==2) {
                    require(n<=decimal(last.text.toString())) { "Check the minimum and maximum." }
                    upper=last.text.toString()
                }
                query=q
                d.dismiss()
                if (doScan) scan() else render()
            } catch (e: IllegalArgumentException) { error.text=e.message; error.visibility=VISIBLE }
        }
        val actions=put(a.line(),MATCH,48,top=12)
        actions.put(a.chip("Set value") { submit(false) },0,46,1f)
        actions.put(a.chip(if(search.active) "Refine" else "Search",MINT,BG) { submit(true) },0,46,1f,8)
        first.requestFocus()
        if (last!=first) first.imeOptions=android.view.inputmethod.EditorInfo.IME_ACTION_NEXT
        last.setOnEditorActionListener { _,action,_ ->
            if(action==android.view.inputmethod.EditorInfo.IME_ACTION_DONE) { submit(true); true } else false
        }
        d.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or
            android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    }

    private fun scan() {
        try {
            search.scan(mode,kind,query,upper)
            if (mode == Mode.BASE) mode = Mode.CHANGED
            render()
        } catch (e: IllegalArgumentException) { a.notice(e.message ?: "Search failed.") }
    }
    private fun goBack(clear: Boolean) {
        if (clear) search.clear() else search.back()
        val frame=search.latest
        mode=frame?.mode ?: Mode.EXACT
        kind=frame?.type
        query=frame?.a ?: initial
        upper=frame?.b ?: ""
        render()
    }

    private fun controlBar() {
        controls.removeAllViews()
        controls.pad(14)
        controls.put(count,0,MATCH,1f,before=3)
        fun action(text: String, color: Int=SUB, go: () -> Unit) {
            val button = a.label(text,13,color,true,true).apply { pad(7); pressable(action=go) }
            controls.put(button,WRAP,42)
        }
        if (tab==2) {
            count.text=a.getString(R.string.karakuri_history, session.history.size)
            fun change(reverse:Boolean) {
                try { if (reverse) session.undo() else session.redo() }
                catch (e: IllegalArgumentException) { a.notice(e.message ?: "Could not apply change.") }
            }
            if (session.history.isNotEmpty()) action("Undo",MINT) { change(true) }
            if (session.canRedo) action("Redo",COOL) { change(false) }
        } else if (multi) {
            count.text=a.getString(R.string.karakuri_selected, selected.size)
            val all=selected.size==visibleFields.size
            action(if(all) "None" else "All") {
                selected.clear()
                if(!all) selected.addAll(visibleFields.map { it.id })
                refreshRows()
            }
            action("Edit",if (selected.isEmpty()) SUB else MINT) {
                if (selected.isNotEmpty()) edit(selected.toList()) else a.notice("Select a value first.")
            }
            action("Done") { multi=false; selected.clear(); render() }
        } else {
            val title=if(tab==1) "Watchlist" else if(search.active) "Results" else "All values"
            count.text = a.getString(R.string.karakuri_count, title, visibleFields.size)
            if (tab==0 && search.active) {
                action("Back") { goBack(false) }
                action("Clear") { goBack(true) }
            }
            if (visibleFields.isNotEmpty()) action("Select",MINT) { multi=true; render() }
        }
    }

    private fun edit(ids: List<String>) = a.editDialog(session, ids) {
        if (multi) { multi=false; selected.clear(); render() } else update()
    }

    private fun watch(id: String) {
        if (!session.watch.add(id)) session.watch.remove(id)
        prefs.edit().putStringSet("watch", session.watch.toSet()).apply()
        refreshRows()
    }

    private fun toggle(id: String) {
        if(!selected.add(id)) selected.remove(id)
        refreshRows()
    }

    private inner class Rows : BaseAdapter() {
        override fun getCount()=if (tab==2) session.history.size else visibleFields.size
        override fun getItem(position:Int):Any = if(tab==2) session.history[position] else visibleFields[position]
        override fun getItemId(position:Int)=position.toLong()
        override fun getViewTypeCount()=2
        override fun getItemViewType(position:Int)=if (tab==2) 1 else 0
        override fun getView(position:Int, convertView:View?, parent:ViewGroup): View {
            if (tab==2) {
                val change=session.history[position]
                val row=a.line(true).apply { pad(12,12) }
                row.put(a.label("${date.format(Date(change.time))}    ${change.title}  ·  ${change.new.size}",13,MINT,true))
                val detail=change.detail(bank)
                row.note(detail.lineSequence().take(3).joinToString("\n"), INK,14,5)
                row.pressable { a.sheet(change.title) { note(detail, INK) } }
                return row
            }
            val field=visibleFields[position]
            val row=convertView as? FieldRow ?: FieldRow()
            row.bind(field)
            return row
        }
    }

    private inner class FieldRow : LinearLayout(a) {
        val star = put(a.icon("star","Watchlist"),44,52)
        val names = put(a.line(true).apply { gravity = Gravity.CENTER_VERTICAL },0,62,1.22f)
        val title = names.put(a.label("",15,INK,true))
        val id = names.put(a.label("",11,SUB).apply { typeface=Typeface.MONOSPACE },top=4)
        val numbers = put(a.line(true).apply { gravity=Gravity.CENTER_VERTICAL },0,62,1f,3)
        val value = numbers.put(a.label("",18,INK,true).apply {
            gravity=Gravity.END or Gravity.CENTER_VERTICAL
            typeface=Typeface.MONOSPACE
            setAutoSizeTextTypeUniformWithConfiguration(10,19,1,TypedValue.COMPLEX_UNIT_SP)
        },MATCH,25)
        val delta = numbers.put(a.label("",11,SUB).apply { gravity=Gravity.END })
        val snow = put(a.icon("snow","Freeze"),44,48,before=5)
        fun bind(f: Field) {
            val marked=selected.contains(f.id)
            val watched=f.id in session.watch
            star.name=if (multi) (if (marked) "checkOn" else "check") else "star"
            star.tint=if (multi) (if (marked) MINT else SUB) else if (watched) AMBER else SUB
            star.contentDescription = f.label + if(multi) ", select" else if(watched) ", unwatch" else ", watch"
            star.pressable { if (multi) toggle(f.id) else watch(f.id) }
            star.invalidate()
            title.text=f.label
            id.text=a.getString(R.string.karakuri_field, f.kind.name, f.id)
            value.text=f.state.number.display()
            value.setTextColor(if(f.state.frozen) COOL else INK)
            val diff=search.latest?.values?.get(f.id)?.let { f.value - it }
            delta.visibility=if(diff==null || diff.signum()==0) GONE else VISIBLE
            if(diff!=null) {
                delta.text=a.getString(R.string.karakuri_diff, if (diff.signum()>0) "+" else "", diff.stripTrailingZeros().toPlainString())
                delta.setTextColor(if(diff.signum()>0) MINT else HOT)
            }
            snow.visibility=if(multi) INVISIBLE else VISIBLE
            snow.tint=if(f.state.frozen) COOL else SUB
            snow.contentDescription = f.label + if(f.state.frozen) ", unfreeze" else ", freeze"
            snow.pressable(if(f.state.frozen) 0x182aabff else 0) {
                session.edit(listOf(f.id), freeze=!f.state.frozen)
            }
            snow.invalidate()
            pressable(if(marked) TEAL else 0) { if(multi) toggle(f.id) else edit(listOf(f.id)) }
        }
    }
}
