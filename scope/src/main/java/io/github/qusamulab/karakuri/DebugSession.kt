package io.github.qusamulab.karakuri

import android.content.Context
import android.content.pm.ApplicationInfo
import org.json.JSONObject

/** The text representation keeps LONG precision in JSON and engine bindings. */
data class Reading(
    val id: String, val name: String, val kind: Kind, val category: String,
    val value: String, val frozen: Boolean, val min: String, val max: String
)

data class Widget(val type: String, val label: String, val value: String, val target: String)
class Preview internal constructor(
    val log: String, val details: String, val widgets: List<Widget>, val elapsedMs: Long,
    internal val commit: () -> Unit
) {
    fun apply() = commit()
}

data class EditRecord(val title: String, val details: String, val time: Long)

/** In-process, thread-confined API shared by Studio, Java and engine adapters. */
class DebugSession(val bank: ValueBank) : AutoCloseable {
    internal val session = Session(bank)
    private var engine: Scripts? = null
    private val unsubscribe = bank.observeChanges(session.watch::record)
    val watched get() = session.watch.ids.toSet()
    val history get() = session.history.map { EditRecord(it.title, it.detail(bank), it.time) }
    val canRedo get() = session.canRedo

    fun readings(): List<Reading> {
        bank.checkThread()
        return bank.fields.map { f ->
            Reading(f.id, f.label, f.kind, f.category, f.state.raw.toString(), f.state.frozen,
                f.min.toString(), f.max.toString())
        }
    }

    fun watch(id: String, active: Boolean) {
        if (active) session.watch.add(id) else session.watch.remove(id)
    }
    fun observe(block: (Set<String>) -> Unit) = bank.observeChanges(block)
    fun samples(id: String) = session.watch.samples(id)
    fun undo() = session.undo()
    fun redo() = session.redo()
    @JvmOverloads fun edit(ids: Collection<String>, value: String? = null, frozen: Boolean? = null, reset: Boolean = false) =
        session.edit(ids, value, frozen, reset)

    fun restore(title: String, values: List<Reading>): Preview {
        val snapshot = session.snapshot()
        require(values.map { it.id }.distinct().size == values.size) { "Duplicate ID" }
        val patch = values.associate { row ->
            require(row.id in snapshot && row.kind == bank[row.id].kind) { "Incompatible field: ${row.id}" }
            row.id to (row.value to row.frozen)
        }
        val change = session.preview(snapshot, patch, title)
        return Preview("", change.detail(bank), emptyList(), 0) { session.applyPreview(snapshot, change) }
    }

    fun execute(context: Context, source: String, event: String, callback: (Result<Preview>) -> Unit) {
        require(context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0)
        val js = engine ?: Scripts(context, session).also { engine = it }
        val start = android.os.SystemClock.elapsedRealtime()
        js.run(source, event) { result ->
            callback(result.mapCatching { r ->
                Preview(r.log, r.change.detail(bank), r.widgets, android.os.SystemClock.elapsedRealtime() - start) {
                    session.applyPreview(r.input, r.change)
                }
            })
        }
    }
    fun stop() { engine?.stop() }
    override fun close() { stop(); unsubscribe() }
}

/** Explicit typed bindings for Java and game engines. No process discovery or reflection. */
class GameApi {
    val bank = ValueBank()
    val session = DebugSession(bank)
    fun register(id: String, name: String, type: String, value: String, category: String) {
        when (Kind.valueOf(type.uppercase())) {
            Kind.INT -> bank.int(id, name, value.toInt())
            Kind.LONG -> bank.long(id, name, value.toLong())
            Kind.DOUBLE -> bank.double(id, name, value.toDouble())
            Kind.FLOAT -> bank.float(id, name, value.toFloat())
            Kind.STRING -> bank.string(id, name, value, 4096)
            Kind.BOOLEAN -> bank.boolean(id, name, value.lowercase().toBooleanStrict())
        }
        bank.category(category, id)
    }
    fun get(id: String): String { bank.checkThread(); return bank[id].state.raw.toString() }
    fun put(id: String, value: String): String {
        bank.checkThread()
        val field = bank[id]
        if (!field.state.frozen) bank.put(field, State(field.parse(value)))
        return get(id)
    }
    fun edit(id: String, value: String, frozen: Boolean) = session.edit(listOf(id), value, frozen)
    fun snapshot(): String = JSONObject().apply {
        for (v in session.readings()) put(v.id, v.value)
    }.toString()
    fun close() = session.close()
}
