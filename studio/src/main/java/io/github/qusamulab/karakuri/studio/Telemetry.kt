package io.github.qusamulab.karakuri.studio

import io.github.qusamulab.karakuri.*
import java.util.ArrayDeque

data class Point(val ms: Long, val id: String, val value: String)
data class Alarm(val threshold: Double, val above: Boolean) {
    fun crossed(before: String, after: String): Boolean {
        val a = before.toDoubleOrNull() ?: return false
        val b = after.toDoubleOrNull() ?: return false
        return if (above) a <= threshold && b > threshold else a >= threshold && b < threshold
    }
}

internal class Recorder(private val limit: Int = 4096) {
    private val points = ArrayDeque<Point>()
    private val counts = mutableMapOf<String, ArrayDeque<Long>>()
    fun mark(id: String, now: Long) {
        val times = counts.getOrPut(id) { ArrayDeque() }
        times.addLast(now)
        prune(times, now)
    }
    private fun prune(times: ArrayDeque<Long>, now: Long) {
        while (times.isNotEmpty() && times.first < now - 60000) times.removeFirst()
    }
    fun frequency(id: String, now: Long): Int {
        val times = counts[id] ?: return 0
        prune(times, now)
        return times.size
    }
    fun add(sample: Point) {
        if (points.size == limit) points.removeFirst()
        points.addLast(sample)
    }
    fun data() = points.toList()
    fun clear() = points.clear()
}

internal fun csv(points: List<Point>): String {
    fun cell(raw: String): String {
        val escape = if (raw.trimStart().firstOrNull() in listOf('=', '+', '-', '@') && raw.toDoubleOrNull() == null) "'" else ""
        return "\"" + escape + raw.replace("\"", "\"\"") + "\""
    }
    return "time_ms,id,value\r\n" + points.joinToString("\r\n") { "${it.ms},${cell(it.id)},${cell(it.value)}" }
}

interface GameHost {
    val bank: ValueBank
    val commands: List<String>
    fun dispatch(index: Int): String
    fun tick(frame: Long) {}
}

interface StudioPlugin {
    val title: String
    fun onEvent(name: String, fields: List<Reading>): String? = null
    fun action(api: DebugSession): String
}

internal data class Event(val at: Long, val category: String, val message: String)
internal data class Step(val at: Long, val index: Int)
internal class GameClock {
    var scale = 1f
    var paused = false
    var elapsed = 0L
    private var carry = 0.0
    fun advance(nanos: Long, single: Boolean = false): Int {
        if (paused && !single) return 0
        if (single) { elapsed++; return 1 }
        carry += nanos.coerceIn(0, 250_000_000) / 1e9 * scale * 60
        val steps = carry.toInt()
        carry -= steps
        elapsed += steps
        return steps
    }
    fun reset(value: Long = 0) { elapsed = value; carry = 0.0 }
}
