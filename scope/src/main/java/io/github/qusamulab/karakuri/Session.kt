package io.github.qusamulab.karakuri

import java.math.BigDecimal

internal enum class Mode(val label: String, val inputs: Int = 1, val comparison: Boolean = false) {
    EXACT("Exact"), BETWEEN("Range", 2), MORE("Above"), LESS("Below"), BASE("Snapshot", 0),
    HIGHER("Increased", 0, true), LOWER("Decreased", 0, true), CHANGED("Changed", 0, true),
    SAME("Unchanged", 0, true), DELTA("Delta", 1, true)
}

internal data class Frame(val values: Map<String, BigDecimal>, val mode: Mode, val type: Kind?, val a: String, val b: String)

/** A new search captures a baseline. Each refinement is relative to the last retained frame. */
internal class Search(private val bank: ValueBank) {
    private val frames = mutableListOf<Frame>()
    val latest get() = frames.lastOrNull()
    val active get() = frames.isNotEmpty()
    val candidates get() = latest?.values?.keys?.map { bank[it] } ?: bank.fields.toList()
    fun clear() = frames.clear()
    fun back() { if (active) frames.removeAt(frames.lastIndex) }

    fun scan(mode: Mode, type: Kind?, text: String = "", other: String = "") {
        bank.checkThread()
        val previous = latest?.values
        require(!mode.comparison || previous != null) { "Take a snapshot or run a search first." }
        val a = if (mode.inputs >= 1) decimal(text) else BigDecimal.ZERO
        val b = if (mode.inputs == 2) decimal(other) else a
        require(a <= b) { "The minimum cannot exceed the maximum." }
        val found = linkedMapOf<String, BigDecimal>()
        for (field in candidates) {
            if (type != null && field.kind != type) continue
            val n = field.value
            val old = previous?.getValue(field.id) ?: n
            val keep = when (mode) {
                Mode.EXACT -> n.compareTo(a) == 0
                Mode.BETWEEN -> n >= a && n <= b
                Mode.MORE -> n > a
                Mode.LESS -> n < a
                Mode.BASE -> true
                Mode.HIGHER -> n > old
                Mode.LOWER -> n < old
                Mode.CHANGED -> n.compareTo(old) != 0
                Mode.SAME -> n.compareTo(old) == 0
                Mode.DELTA -> (n - old).compareTo(a) == 0
            }
            if (keep) found[field.id] = n
        }
        frames += Frame(found, mode, type, text, other)
        if (frames.size > 32) frames.removeAt(0)
    }
}

internal data class Change(
    val title: String, val old: Map<String, State>, val new: Map<String, State>,
    val time: Long = System.currentTimeMillis()
)

/** Validate a whole batch before committing it. Undo must never overwrite later game activity. */
internal class Session(val bank: ValueBank) {
    val search = Search(bank)
    val watch = linkedSetOf<String>()
    val history = mutableListOf<Change>()
    private val redos = mutableListOf<Change>()
    val canRedo get() = redos.isNotEmpty()

    fun edit(ids: Collection<String>, value: String? = null, freeze: Boolean? = null, reset: Boolean = false): Boolean {
        bank.checkThread()
        require(ids.isNotEmpty()) { "Select values to edit." }
        val number = value?.let { decimal(it) }
        val old = linkedMapOf<String, State>()
        val new = linkedMapOf<String, State>()
        for (id in ids.distinct()) {
            val field = bank[id]
            val before = field.state
            val after = if (reset) State(field.start) else
                State(number?.let { field.checked(it) } ?: before.number, freeze ?: before.frozen)
            if (before != after) {
                old[id] = before
                new[id] = after
            }
        }
        if (new.isEmpty()) return false
        val title = when {
            reset -> "Reset"
            number != null -> "Edit"
            freeze == true -> "Freeze"
            else -> "Unfreeze"
        }
        return record(Change(title, old, new))
    }

    fun snapshot() = bank.fields.associate { it.id to it.state }

    fun preview(snapshot: Map<String, State>, updates: Map<String, Pair<String, Boolean>>): Change {
        bank.checkThread()
        require(updates.keys.all { it in snapshot }) { "The script returned an unknown ID." }
        val old = linkedMapOf<String, State>()
        val new = linkedMapOf<String, State>()
        for ((id, entry) in updates) {
            val state = State(bank[id].checked(decimal(entry.first)), entry.second)
            val before = snapshot.getValue(id)
            if (before != state) {
                old[id] = before
                new[id] = state
            }
        }
        return Change("JavaScript", old, new)
    }

    fun applyPreview(snapshot: Map<String, State>, change: Change) {
        bank.checkThread()
        require(snapshot == snapshot()) { "Game values changed. Run the script again." }
        if (change.new.isNotEmpty()) record(change.copy(time = System.currentTimeMillis()))
    }

    private fun record(change: Change): Boolean {
        redos.clear()
        history.add(0, change)
        if (history.size > 100) history.removeAt(history.lastIndex)
        commit(change.new)
        return true
    }

    fun undo() = transfer(history, redos, true)
    fun redo() = transfer(redos, history, false)
    private fun transfer(from: MutableList<Change>, to: MutableList<Change>, reverse: Boolean) {
        bank.checkThread()
        val change = from.firstOrNull() ?: return
        val expected = if (reverse) change.new else change.old
        require(expected.all { (id, state) -> bank[id].state == state }) {
            "A value changed in the game. Your current values are untouched."
        }
        to.add(0, from.removeAt(0))
        commit(if (reverse) change.old else change.new)
    }
    private fun commit(states: Map<String, State>) = bank.update {
        for ((id, value) in states) bank.put(bank[id], value)
    }
}
