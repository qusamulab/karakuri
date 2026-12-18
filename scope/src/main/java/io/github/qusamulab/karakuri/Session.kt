package io.github.qusamulab.karakuri

internal data class Change(
    val title: String, val old: Map<String, State>, val new: Map<String, State>,
    val time: Long = System.currentTimeMillis()
)

/** Validate a whole batch before committing it. Undo must never overwrite later game activity. */
internal class Session(val bank: ValueBank) {
    val search = Search(bank)
    val watch = WatchLog(bank)
    private val edits = mutableListOf<Change>()
    val history: List<Change> get() = edits
    private val redos = mutableListOf<Change>()
    val canRedo get() = redos.isNotEmpty()

    fun edit(ids: Collection<String>, value: String? = null, freeze: Boolean? = null, reset: Boolean = false): Boolean {
        bank.checkThread()
        require(ids.isNotEmpty()) { "Select values to edit." }
        val number = value?.let { decimal(it) }
        val before = ids.associateWith { bank[it].state }
        val updated = before.mapValues { (id, current) ->
            val field = bank[id]
            if (reset) State(field.start)
            else State(number?.let { field.checked(it) } ?: current.number, freeze ?: current.frozen)
        }
        val title = when {
            reset -> "Reset"
            number != null -> "Edit"
            freeze == true -> "Freeze"
            else -> "Unfreeze"
        }
        return record(diff(title, before, updated))
    }

    fun snapshot(): Map<String, State> {
        bank.checkThread()
        return bank.fields.associate { it.id to it.state }
    }

    fun preview(
        snapshot: Map<String, State>,
        updates: Map<String, Pair<String, Boolean>>,
        title: String = "JavaScript"
    ): Change {
        bank.checkThread()
        require(updates.keys.all { it in snapshot }) { "The script returned an unknown ID." }
        val updated = updates.mapValues { (id, entry) ->
            State(bank[id].checked(decimal(entry.first)), entry.second)
        }
        return diff(title, snapshot, updated)
    }

    private fun diff(title: String, before: Map<String, State>, after: Map<String, State>): Change {
        val changed = after.filter { (id, state) -> before.getValue(id) != state }
        return Change(title, changed.keys.associateWith { before.getValue(it) }, changed)
    }

    fun applyPreview(snapshot: Map<String, State>, change: Change) {
        bank.checkThread()
        require(snapshot == snapshot()) { "Game values changed. Refresh the preview." }
        if (change.new.isNotEmpty()) record(change.copy(time = System.currentTimeMillis()))
    }

    private fun record(change: Change): Boolean {
        if (change.new.isEmpty()) return false
        redos.clear()
        edits.add(0, change)
        if (history.size > 100) edits.removeAt(history.lastIndex)
        commit(change.new)
        return true
    }

    fun undo() = transfer(edits, redos, true)
    fun redo() = transfer(redos, edits, false)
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
