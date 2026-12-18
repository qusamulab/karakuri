package io.github.qusamulab.karakuri.studio

import android.content.SharedPreferences
import androidx.core.content.edit
import io.github.qusamulab.karakuri.Kind
import io.github.qusamulab.karakuri.Reading
import org.json.JSONArray
import org.json.JSONObject

internal fun JSONArray.strings() = List(length()) { getString(it) }
internal fun List<Reading>.encode(): JSONArray = JSONArray().also { out ->
    forEach { out.put(JSONArray().put(it.id).put(it.kind.name).put(it.value).put(it.frozen)) }
}

internal fun decodeState(data: JSONArray, current: List<Reading>): List<Reading> {
    val byId = current.associateBy { it.id }
    return List(data.length()) { i ->
        val row = data.getJSONArray(i)
        val field = requireNotNull(byId[row.getString(0)]) { "Unknown field" }
        require(field.kind == Kind.valueOf(row.getString(1))) { "Type changed for ${field.name}" }
        field.copy(value = row.getString(2), frozen = row.getBoolean(3))
    }
}

internal fun exportTrace(data: List<Point>): String {
    val points = JSONArray()
    data.forEach { p ->
        points.put(JSONObject().put("ms", p.ms).put("id", p.id).put("value", p.value))
    }
    return JSONObject().put("format", "karakuri.trace.v1").put("points", points).toString()
}

internal fun parseTrace(source: String): List<Point> {
    val doc = JSONObject(source)
    require(doc.getString("format") == "karakuri.trace.v1")
    val points = doc.getJSONArray("points")
    require(points.length() in 1..4096)
    var previous = 0L
    return List(points.length()) { i ->
        val p = points.getJSONObject(i)
        val ms = p.getLong("ms")
        require(ms in previous..Long.MAX_VALUE / 2)
        previous = ms
        val id = p.getString("id")
        val value = p.getString("value")
        require(id.isNotEmpty() && id.length <= 512 && value.length <= 4096)
        Point(ms, id, value)
    }.also { require(it.map(Point::id).distinct().size <= 512) }
}

internal class Storage(val prefs: SharedPreferences) {
    fun text(name: String, fallback: String = ""): String = prefs.getString(name, fallback) ?: fallback
    fun save(name: String, value: String) { prefs.edit { putString(name, value) } }
    fun remove(name: String) { prefs.edit { remove(name) } }
    fun list(name: String) = runCatching { JSONArray(text(name, "[]")).strings() }.getOrDefault(emptyList())
    fun names(prefix: String) = prefs.all.keys.filter { it.startsWith(prefix) }.map { it.drop(prefix.length) }.sorted()
    fun toggle(key: String, value: String): List<String> {
        val result = list(key).toMutableList()
        if (!result.remove(value)) result.add(value)
        save(key, JSONArray(result).toString())
        return result
    }

    // Only these settings are portable. Scripts, recordings, game saves and automation stay local.
    private val allowed = setOf("theme","language","opacity","tabs","favorites","queries","shortcuts","alarms","categories")
    fun export(): String {
        val data = JSONObject()
        for (key in allowed) if (prefs.contains(key)) data.put(key, text(key))
        data.put("watch", JSONArray(prefs.getStringSet("watch", emptySet()).orEmpty().toList()).toString())
        return JSONObject().put("format","karakuri.settings.v1").put("settings",data).toString(2)
    }
    fun import(source: String) {
        require(source.length <= 150000)
        val doc = JSONObject(source)
        require(doc.getString("format") == "karakuri.settings.v1")
        val data = doc.getJSONObject("settings")
        prefs.edit {
            for (key in allowed + "watch") {
                if (!data.has(key)) continue
                val raw = data.getString(key)
                when (key) {
                    "language" -> require(raw in listOf("en","ja"))
                    "theme" -> require(raw in listOf("Dark","Light","AMOLED"))
                    "opacity" -> require(raw.toFloat() in .45f..1f)
                    "watch", "tabs", "favorites", "queries", "shortcuts" -> {
                        val values = JSONArray(raw).strings()
                        require(values.size <= 512)
                        if (key == "watch") {
                            putStringSet("watch",values.toSet())
                            continue
                        }
                    }
                    "alarms", "categories" -> {
                        val obj = JSONObject(raw)
                        for (id in obj.keys()) {
                            val v = obj.getString(id)
                            if (key == "alarms") require(v.first() in "<>" && v.drop(1).toDouble().isFinite())
                            else require(v.isNotBlank() && v.length <= 80)
                        }
                    }
                }
                putString(key, raw)
            }
        }
    }
}
