package io.github.qusamulab.karakuri

import java.math.MathContext

/**
 * A change-based trace. Keep the last 48 distinct, consecutive readings per watched ID.
 * Preserve the original numeric types, including LONG values beyond Double precision.
 */
internal class WatchLog(private val bank: ValueBank) {
    private val traces = linkedMapOf<String, ArrayDeque<Any>>()
    private val cachedTrends = mutableMapOf<String, Trend>()
    val ids: Set<String> get() = traces.keys

    fun trend(id: String): Trend {
        val trace = traces.getValue(id)
        return cachedTrends.getOrPut(id) { Trend(trace.filterIsInstance<Number>()) }
    }

    fun add(id: String): Boolean {
        bank.checkThread()
        if (id in traces) return false
        val initial = bank[id].state.raw
        traces[id] = ArrayDeque<Any>().apply { addLast(initial) }
        return true
    }

    fun remove(id: String) {
        bank.checkThread()
        traces.remove(id)
        cachedTrends.remove(id)
    }

    operator fun contains(id: String) = id in traces

    fun record(changed: Collection<String>) {
        bank.checkThread()
        for (id in changed) {
            val trace = traces[id] ?: continue
            val current = bank[id].state.raw
            if (current == trace.last()) continue
            if (trace.size >= LIMIT) trace.removeFirst()
            trace.addLast(current)
            cachedTrends.remove(id)
        }
    }

    fun samples(id: String): List<Any> = traces[id]?.toList().orEmpty()

    companion object { const val LIMIT = 48 }
}

/** Normalize the points only after subtracting the baseline, for precise 64-bit deltas. */
internal class Trend(samples: List<Number>) {
    private val values = samples.map(Number::asDecimal)
    val lastDelta = if (values.size < 2) null else values.last() - values[values.lastIndex - 1]
    val low = values.minOrNull()
    val high = values.maxOrNull()
    val points: FloatArray = when {
        low == null || high == null -> floatArrayOf()
        low.compareTo(high) == 0 -> FloatArray(values.size) { 0.5f }
        else -> {
            val span = high - low
            FloatArray(values.size) { (values[it] - low).divide(span, MathContext.DECIMAL64).toFloat() }
        }
    }
}

/** A preset names the watched fields and captures their values and freeze flags. */
internal data class PresetValue(val kind: Kind, val number: String, val frozen: Boolean)

internal class Preset(val entries: Map<String, PresetValue>) {
    init { require(entries.isNotEmpty()) { "Star at least one value before saving a preset." } }

    fun preview(name: String, session: Session): PendingEdit {
        val current = session.snapshot()
        val updates = entries.mapValues { (id, value) ->
            require(id in current) { "This game no longer registers $id." }
            require(session.bank[id].kind == value.kind) { "The type of $id has changed." }
            value.number to value.frozen
        }
        val change = session.preview(current, updates, "Preset · $name")
        return PendingEdit(current, change)
    }

    companion object {
        fun capture(session: Session): Preset {
            session.bank.checkThread()
            return Preset(session.watch.ids.associateWith { id ->
                val field = session.bank[id]
                PresetValue(field.kind, field.state.raw.toString(), field.state.frozen)
            })
        }
    }
}

internal data class PendingEdit(val snapshot: Map<String, State>, val change: Change)
