package io.github.qusamulab.karakuri

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.javascriptengine.IsolateStartupParameters
import androidx.javascriptengine.JavaScriptIsolate
import androidx.javascriptengine.JavaScriptSandbox
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executor

internal data class ScriptResult(val log: String, val change: Change, val input: Map<String,State>, val widgets: List<Widget>)

/**
 * Each run gets a fresh AndroidX JS isolate and a copy of the registered values.
 * No Java objects or host callbacks are exposed. Treat the returned JSON as untrusted data.
 */
internal class Scripts(context: Context, private val session: Session) {
    private val app = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private val main = Executor { handler.post(it) }
    private var sandbox: JavaScriptSandbox? = null
    private var isolate: JavaScriptIsolate? = null
    private var generation = 0
    private var timer: Runnable? = null
    private var callback: ((Result<ScriptResult>) -> Unit)? = null
    val running get() = callback != null

    fun stop() {
        generation++
        timer?.let { handler.removeCallbacks(it) }
        timer = null
        callback = null
        runCatching { isolate?.close() }
        isolate = null
        runCatching { sandbox?.close() }
        sandbox = null
    }

    private fun finish(result: Result<ScriptResult>) {
        val reply = callback
        stop()
        reply?.invoke(result)
    }

    fun run(source: String, event: String = "manual", reply: (Result<ScriptResult>) -> Unit) {
        check(!running)
        val serial = ++generation
        val input = session.snapshot()
        callback = reply
        fun timeout(ms: Long, message: String) {
            timer?.let { handler.removeCallbacks(it) }
            timer = Runnable {
                if (serial == generation) finish(Result.failure(IllegalStateException(message)))
            }.also { handler.postDelayed(it, ms) }
        }
        fun fail(e: Exception) = finish(Result.failure(e.cause ?: e))
        try {
            require(source.isNotBlank() && source.length <= 24000) { "Enter a script with up to 24,000 characters." }
            require(JavaScriptSandbox.isSupported()) { "Update Android System WebView to version 104 or later." }
            val program = program(source, input, event)
            require(program.toByteArray().size < 300000) { "The script or data set is too large." }
            val connection = JavaScriptSandbox.createConnectedInstanceAsync(app)
            timeout(10000, "The JavaScript engine took too long to start.")
            connection.addListener({
                if (serial != generation) {
                    runCatching { connection.get().close() }
                    return@addListener
                }
                try {
                    val engine = connection.get()
                    sandbox = engine
                    val params = IsolateStartupParameters()
                    if (engine.isFeatureSupported(JavaScriptSandbox.JS_FEATURE_ISOLATE_MAX_HEAP_SIZE))
                        params.setMaxHeapSizeBytes(32L * 1024 * 1024)
                    if (engine.isFeatureSupported(JavaScriptSandbox.JS_FEATURE_EVALUATE_WITHOUT_TRANSACTION_LIMIT))
                        params.setMaxEvaluationReturnSizeBytes(65536)
                    val js = engine.createIsolate(params)
                    isolate = js
                    timeout(3000, "Script stopped after the 3-second time limit.")
                    val future = js.evaluateJavaScriptAsync(program)
                    future.addListener(result@{
                        if (serial != generation) return@result
                        try {
                            val output = future.get()
                            require(output.length <= 65536) { "Script output is too large." }
                            val data = JSONObject(output)
                            val edits = data.getJSONArray("edits")
                            require(edits.length() <= input.size) { "The script returned too many edits." }
                            val changes = linkedMapOf<String, Pair<String, Boolean>>()
                            for (i in 0 until edits.length()) {
                                val e = edits.getJSONArray(i)
                                val id = e.getString(0)
                                require(id in input && id !in changes && e.get(2) is Boolean) { "The script returned an invalid edit." }
                                changes[id] = e.getString(1) to e.getBoolean(2)
                            }
                            val change = session.preview(input, changes)
                            val widgets = data.optJSONArray("widgets") ?: JSONArray()
                            require(widgets.length() <= 24) { "Too many UI elements" }
                            val parsed = List(widgets.length()) { i ->
                                val row = widgets.getJSONArray(i)
                                Widget(row.getString(0), row.getString(1).take(128), row.getString(2).take(4096), row.getString(3))
                            }
                            finish(Result.success(ScriptResult(data.getString("log").take(4096), change, input, parsed)))
                        } catch (e: Exception) { fail(e) }
                    }, main)
                } catch (e: Exception) { fail(e) }
            }, main)
        } catch (e: Exception) { fail(e) }
    }

    private val runtime by lazy {
        app.assets.open("karakuri/runtime.js").bufferedReader().use { it.readText() }
    }

    private fun program(source: String, input: Map<String, State>, event: String): String {
        val rows = JSONArray()
        for ((id, state) in input) {
            val f = session.bank[id]
            val trace = JSONArray()
            for (sample in session.watch.samples(id)) trace.put(sample.toString())
            rows.put(JSONArray().put(id).put(state.raw.toString()).put(state.frozen)
                .put(f.kind.name).put(f.label).put(f.min.toString()).put(f.max.toString()).put(trace))
        }
        return """function karakuriUser(game, console, ui) { "use strict";
$source
}
$runtime($rows, karakuriUser, ${JSONObject.quote(event)})"""
    }
}
