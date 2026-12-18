package io.github.qusamulab.karakuri

import java.math.BigDecimal

internal enum class Mode(val label: String, val inputs: Int = 1, val comparison: Boolean = false) {
    EXACT("Exact"), NAME("Name"), BETWEEN("Range", 2), MORE("Above"), LESS("Below"), BASE("Snapshot", 0),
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
        val needle = text.trim()
        if (mode == Mode.NAME) require(needle.isNotEmpty()) { "Enter a name or ID." }
        val a = if (mode.inputs >= 1 && mode != Mode.NAME) decimal(text) else BigDecimal.ZERO
        val b = if (mode.inputs == 2) decimal(other) else a
        require(a <= b) { "The minimum cannot exceed the maximum." }
        val found = linkedMapOf<String, BigDecimal>()
        for (field in candidates) {
            if (type != null && field.kind != type) continue
            val n = field.value
            val old = previous?.getValue(field.id) ?: n
            val keep = when (mode) {
                Mode.EXACT -> n.compareTo(a) == 0
                Mode.NAME -> field.id.contains(needle, ignoreCase = true) ||
                    field.label.contains(needle, ignoreCase = true)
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
