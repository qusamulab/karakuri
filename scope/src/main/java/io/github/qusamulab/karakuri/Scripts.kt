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

internal data class ScriptResult(val log: String, val change: Change, val input: Map<String,State>)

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

    fun run(source: String, reply: (Result<ScriptResult>) -> Unit) {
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
            val program = program(source, input)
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
                            finish(Result.success(ScriptResult(data.getString("log").take(4096), change, input)))
                        } catch (e: Exception) { fail(e) }
                    }, main)
                } catch (e: Exception) { fail(e) }
            }, main)
        } catch (e: Exception) { fail(e) }
    }

    private fun program(source: String, input: Map<String,State>): String {
        val list = JSONArray()
        input.forEach { (id,state) ->
            val f = session.bank[id]
            list.put(JSONArray().put(id).put(state.number.toString()).put(state.frozen)
                .put(f.kind.name).put(f.label).put(f.min.toString()).put(f.max.toString()))
        }
        return """
            (() => {
              "use strict";
              const table = new Map($list.map(([id,v,f,type,label,min,max]) =>
                [id,{id,v,f,type,label,min,max}]));
              const changed = new Set();
              const item = id => {
                if (!table.has(id)) throw Error("Unknown ID: " + String(id));
                return table.get(id);
              };
              function get(id) {
                const r = item(id);
                const n = Number(r.v);
                return r.type === "LONG" && !Number.isSafeInteger(n) ? BigInt(r.v) : n;
              }
              function set(id,n) {
                const r = item(id);
                if (typeof n !== "bigint" && (typeof n !== "number" || !Number.isFinite(n)))
                  throw Error("Expected a number for " + id);
                if (r.type === "LONG" && typeof n === "number" && !Number.isSafeInteger(n))
                  throw Error("Use BigInt for LONG values outside the safe integer range.");
                r.v = String(n); changed.add(id); return get(id);
              }
              function freeze(id, on = true) {
                if (typeof on !== "boolean") throw Error("Pass true or false to freeze().");
                item(id).f = on; changed.add(id);
              }
              const ids = () => Array.from(table.keys());
              const game = Object.freeze({
                ids, get, set, freeze,
                add: (id, by) => set(id, get(id) + by),
                find: value => ids().filter(id => get(id) === value),
                info(id) {
                  const {label,type,min,max,f} = item(id);
                  return {id,label,type,min,max,frozen:f,value:get(id)};
                }
              });
              let log = "";
              const console = Object.freeze({
                log(...args) {
                  if(log.length < 4096) log += args.map(v => typeof v === "object"
                    ? JSON.stringify(v, (_, x) => typeof x === "bigint" ? String(x) : x)
                    : String(v)).join(" ").slice(0,4096) + "\n";
                }
              });
              const result = (function(game, console) {
            $source
              })(game,console);
              if (result && typeof result.then === "function") throw Error("Use synchronous JavaScript.");
              return JSON.stringify({log:log.slice(0,4096),edits:Array.from(changed, id =>
                [id,item(id).v,item(id).f])});
            })()
        """.trimIndent()
    }
}
