package io.github.qusamulab.karakuri

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.util.concurrent.ConcurrentHashMap

/**
 * Non-blocking bridge for game loops outside the Android UI thread.
 * Register fields once, then assign each sync() result back to its game variable.
 * All Android-side operations are serialized on the main looper.
 */
class EngineBridge : AutoCloseable {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var api: GameApi
    private val fields = ConcurrentHashMap<String, Exchange>()
    @Volatile private var error = ""
    @Volatile private var closed = false

    init {
        main.post { api = GameApi() }
    }

    private fun enqueue(block: () -> Unit) {
        check(!closed) { "Bridge closed" }
        main.post {
            if (!closed) try {
                block()
            } catch (e: Exception) {
                error = e.message ?: "Game link failed"
                if (GameLink.api === api.session) GameLink.revoke()
            }
        }
    }

    fun register(id: String, name: String, type: String, value: String, category: String) = enqueue {
        api.register(id, name, type, value, category)
        fields[id] = Exchange(api.get(id))
    }

    fun allow(context: Context, edits: Boolean) = enqueue {
        check(error.isEmpty()) { error }
        GameLink.allow(context, api.session, edits)
    }

    fun revoke() = enqueue { if (GameLink.api === api.session) GameLink.revoke() }

    fun lastError(): String = error

    fun sync(id: String, current: String): String {
        val exchange = fields[id] ?: return current
        if (closed || error.isNotEmpty()) return current
        val outgoing = exchange.offer(current)
        if (outgoing.schedule) enqueue {
            val actual = api.get(id)
            val next = exchange.take(actual)
            if (next != null) exchange.publish(next, api.put(id, next))
        }
        return outgoing.value
    }

    override fun close() {
        if (closed) return
        closed = true
        main.post {
            if (GameLink.api === api.session) GameLink.revoke()
            api.close()
            fields.clear()
        }
    }
}

/** Coalesce fast frames. A debugger edit wins over pending engine input. */
internal class Exchange(initial: String) {
    data class Output(val value: String, val schedule: Boolean)
    private var last = initial
    private var submitted = initial
    private var override: String? = null
    private var pending = false

    @Synchronized fun offer(current: String): Output {
        submitted = override ?: current
        override = null
        return Output(submitted, !pending).also { pending = true }
    }

    @Synchronized fun take(actual: String): String? {
        pending = false
        if (last != actual) {
            override = actual
            last = actual
        }
        return if (override != null) null else submitted
    }

    @Synchronized fun publish(requested: String, actual: String) {
        if (actual != requested) override = actual
        last = actual
    }
}
