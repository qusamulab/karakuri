package io.github.qusamulab.karakuri

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray

/** Persist numbers as strings to preserve 64-bit integers exactly. */
internal class PresetDialogs(
    private val context: Context,
    private val prefs: SharedPreferences,
    private val session: Session
) {
    private val prefix = "watch-preset.v1."

    fun open() {
        val names = prefs.all.keys.filter { it.startsWith(prefix) }.map { it.removePrefix(prefix) }.sorted()
        context.sheet("Watch presets") { d ->
            note("Save watched values and freeze settings. Restore a preset as one undoable edit.")
            put(context.chip("Save current watchlist", MINT, BG) {
                if (session.watch.ids.isEmpty()) context.notice("Star values in Search first.")
                else { d.dismiss(); create(Preset.capture(session)) }
            }, MATCH, 46, top=14)
            if (names.isNotEmpty()) note("Saved on this device", SUB, 13, 16)
            for (name in names) put(context.chip(name) {
                d.dismiss()
                review(name)
            }, MATCH, 44, top=8)
        }
    }

    private fun create(preset: Preset) = context.sheet("Save preset") { d ->
        val name = put(context.input("", "Preset name", numeric=false), MATCH, 50, top=8)
        note(preset.entries.entries.joinToString("\n") { (id, saved) ->
            "${session.bank[id].label}   ${saved.number}" + if (saved.frozen) " [frozen]" else ""
        }, INK)
        fun persist(key: String) {
            val encoded = JSONArray()
            for ((id, saved) in preset.entries) {
                encoded.put(JSONArray().put(id).put(saved.kind.name).put(saved.number).put(saved.frozen))
            }
            prefs.edit().putString(key, encoded.toString()).apply()
            context.notice("Preset saved.")
            d.dismiss()
        }
        put(context.chip("Save", MINT, BG) {
            val title = name.text.toString().trim()
            val key = prefix + title
            when {
                title.isEmpty() -> context.notice("Enter a preset name.")
                !prefs.contains(key) -> persist(key)
                else -> context.sheet("Replace preset?") { confirm ->
                    note(title, INK)
                    put(context.chip("Replace", MINT, BG) {
                        confirm.dismiss()
                        persist(key)
                    }, MATCH, 44, top=12)
                }
            }
        }, MATCH, 46, top=14)
    }

    private fun decode(key: String): Preset {
        val raw = JSONArray(prefs.getString(key, null) ?: error("Missing preset"))
        val entries = linkedMapOf<String, PresetValue>()
        for (i in 0 until raw.length()) {
            val row = raw.getJSONArray(i)
            val id = row.getString(0)
            require(id !in entries) { "Duplicate ID in preset." }
            entries[id] = PresetValue(Kind.valueOf(row.getString(1)), row.getString(2), row.getBoolean(3))
        }
        return Preset(entries)
    }

    private fun review(name: String) = context.sheet(name) { d ->
        val key = prefix + name
        val pending = try {
            decode(key).preview(name, session)
        } catch (e: Exception) {
            note(e.message ?: "This preset is incompatible with the current game.", HOT)
            null
        }
        if (pending != null) {
            if (pending.change.new.isEmpty()) note("The saved values already match the game.", MINT)
            else {
                note("Proposed edits", MINT)
                note(pending.change.detail(session.bank), INK, 15)
                put(context.chip("Apply preset", MINT, BG) {
                    try {
                        session.applyPreview(pending.snapshot, pending.change)
                        context.notice("Preset applied.")
                    } catch (e: IllegalArgumentException) {
                        context.notice(e.message ?: "Reopen this preset.")
                    }
                    d.dismiss()
                }, MATCH, 46, top=16)
            }
        }
        put(context.chip("Delete preset", CARD, HOT) {
            context.sheet("Delete preset?") { confirm ->
                note(name, INK)
                put(context.chip("Delete", CARD, HOT) {
                    prefs.edit().remove(key).apply()
                    confirm.dismiss()
                    d.dismiss()
                }, MATCH, 44, top=14)
            }
        }, MATCH, 46, top=10)
    }
}
