package io.github.qusamulab.karakuri

import java.math.BigDecimal
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

enum class Kind { INT, LONG, FLOAT, DOUBLE }

private val numericPattern = Regex("[+-]?(?:[0-9]+(?:[.][0-9]*)?|[.][0-9]+)(?:[eE][+-]?[0-9]{1,3})?")

internal fun decimal(text: String): BigDecimal {
    val input = text.trim()
    require(input.length in 1..48 && input.matches(numericPattern)) {
        "Enter a number."
    }
    return BigDecimal(input)
}

internal fun Number.asDecimal() = BigDecimal(toString())
internal fun Number.display(): String = toString().removeSuffix(".0")

/** Owns only explicitly declared game values. All access belongs to the creating thread. */
class ValueBank {
    private val owner = Thread.currentThread()
    private val entries = linkedMapOf<String, Field>()
    internal val fields: Collection<Field> get() = entries.values
    internal operator fun get(id: String): Field = entries.getValue(id)
    private val observers = mutableSetOf<() -> Unit>()
    private var nesting = 0
    private val pending = linkedSetOf<String>()
    private val changeObservers = mutableSetOf<(Set<String>) -> Unit>()
    internal var frozenCount: Int = 0
        private set

    /** One set of affected IDs per completed outer update, even for batch edits. */
    internal fun observeChanges(observer: (Set<String>) -> Unit): () -> Unit {
        checkThread()
        changeObservers += observer
        return { checkThread(); changeObservers.remove(observer) }
    }

    internal fun checkThread() = check(Thread.currentThread() === owner) { "Use ValueBank on its owner thread" }

    fun observe(listener: () -> Unit): () -> Unit {
        checkThread()
        observers += listener
        return { checkThread(); observers.remove(listener) }
    }

    /** Coalesce redraws while the game updates several stats. */
    fun update(block: () -> Unit) {
        checkThread()
        nesting++
        try { block() } finally {
            nesting--
            if (nesting == 0 && pending.isNotEmpty()) {
                val changed = pending.toSet()
                pending.clear()
                changeObservers.toList().forEach { it(changed) }
                observers.toList().forEach { it() }
            }
        }
    }

    internal fun put(field: Field, state: State) = update {
        if (state != field.state) {
            if (field.state.frozen != state.frozen) frozenCount += if (state.frozen) 1 else -1
            field.state = state
            pending += field.id
        }
    }

    private fun <T : Number> register(id: String, label: String, kind: Kind, start: T, min: T, max: T): ReadWriteProperty<Any?, T> {
        checkThread()
        require(id.isNotBlank() && id !in entries && label.isNotBlank()) { "id must be unique and labels nonempty" }
        val field = Field(id, label, kind, start, min, max)
        field.checked(start.asDecimal())
        entries[id] = field
        return object : ReadWriteProperty<Any?, T> {
            @Suppress("UNCHECKED_CAST")
            override fun getValue(thisRef: Any?, property: KProperty<*>): T {
                checkThread()
                return field.state.number as T
            }
            override fun setValue(thisRef: Any?, property: KProperty<*>, value: T) {
                checkThread()
                if (field.state.frozen || value == field.state.number) return
                put(field, State(field.checked(value.asDecimal())))
            }
        }
    }

    fun int(id: String, label: String, start: Int, min: Int = Int.MIN_VALUE, max: Int = Int.MAX_VALUE) =
        register(id, label, Kind.INT, start, min, max)
    fun long(id: String, label: String, start: Long, min: Long = Long.MIN_VALUE, max: Long = Long.MAX_VALUE) =
        register(id, label, Kind.LONG, start, min, max)
    fun float(id: String, label: String, start: Float, min: Float = -Float.MAX_VALUE, max: Float = Float.MAX_VALUE) =
        register(id, label, Kind.FLOAT, start, min, max)
    fun double(id: String, label: String, start: Double, min: Double = -Double.MAX_VALUE, max: Double = Double.MAX_VALUE) =
        register(id, label, Kind.DOUBLE, start, min, max)
}

internal data class State(val number: Number, val frozen: Boolean = false)

internal class Field(
    val id: String, val label: String, val kind: Kind, val start: Number, val min: Number, val max: Number
) {
    var state = State(start)
    val value: BigDecimal get() = state.number.asDecimal()
    private val lower = min.asDecimal()
    private val upper = max.asDecimal()

    fun checked(raw: BigDecimal): Number {
        require(raw >= lower && raw <= upper) {
            "Enter a value between ${min.display()} and ${max.display()} for $label."
        }
        val number = try {
            when (kind) {
                Kind.INT -> raw.intValueExact()
                Kind.LONG -> raw.longValueExact()
                Kind.FLOAT -> raw.toFloat()
                Kind.DOUBLE -> raw.toDouble()
            }
        } catch (_: ArithmeticException) {
            throw IllegalArgumentException("Enter a whole number for $label.")
        }
        require(number.toDouble().isFinite() && (raw.signum() == 0 || number.toDouble() != 0.0)) {
            "This number is outside the supported range for $label."
        }
        return number
    }
}
