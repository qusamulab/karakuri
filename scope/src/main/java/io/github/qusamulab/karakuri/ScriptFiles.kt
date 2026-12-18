package io.github.qusamulab.karakuri

import android.app.Activity
import android.content.Intent
import java.io.InputStream
import kotlin.concurrent.thread

/** Optional Android document picker adapter. The host forwards its onActivityResult here. */
class ScriptFiles(private val activity: Activity, private val requestCode: Int = 19428) {
    private var load: ((String) -> Unit)? = null
    private var save: String? = null

    internal fun read(callback: (String) -> Unit) {
        load = callback
        launch(Intent(Intent.ACTION_OPEN_DOCUMENT).apply { type = "*/*" })
    }

    internal fun write(name: String, body: String) {
        save = body
        val safeName = name.replace(Regex("[^\\p{L}\\p{N}_. -]"), "_").removeSuffix(".js")
        launch(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            type = "application/javascript"
            putExtra(Intent.EXTRA_TITLE, "$safeName.js")
        })
    }

    private fun launch(intent: Intent) {
        try {
            activity.startActivityForResult(intent.addCategory(Intent.CATEGORY_OPENABLE), requestCode)
        } catch (_: Exception) {
            load = null; save = null
            activity.notice("Could not open the file picker.")
        }
    }

    fun onActivityResult(request: Int, result: Int, data: Intent?): Boolean {
        if (request != requestCode) return false
        val reader = load
        val source = save
        load = null; save = null
        val uri = data?.data
        if (result != Activity.RESULT_OK || uri == null) return true
        if (uri.scheme != "content" || (reader == null && source == null)) {
            activity.notice("Select the file again.")
            return true
        }
        thread(name="karakuri document") {
            val outcome = runCatching {
                val resolver = activity.contentResolver
                if (reader != null) {
                    requireNotNull(resolver.openInputStream(uri)).use(::readScript)
                } else {
                    requireNotNull(resolver.openOutputStream(uri,"wt")).use {
                        it.write(requireNotNull(source).toByteArray(Charsets.UTF_8))
                    }
                    ""
                }
            }
            activity.runOnUiThread {
                if (!activity.isDestroyed && !activity.isFinishing) {
                    outcome.onSuccess {
                        if (reader != null) reader(it) else activity.notice("Script exported.")
                    }.onFailure {
                        activity.notice(if (reader != null) "Choose a UTF-8 script with up to 24,000 characters." else "Could not export the script.")
                    }
                }
            }
        }
        return true
    }
}

internal fun readScript(input: InputStream): String {
    val reader = java.io.InputStreamReader(input, Charsets.UTF_8.newDecoder())
    val buffer = CharArray(2048)
    val content = StringBuilder()
    while (true) {
        val n = reader.read(buffer)
        if (n < 0) break
        require(content.length + n <= 24001)
        content.append(buffer,0,n)
    }
    return content.toString().removePrefix("\uFEFF").also {
        require(it.length <= 24000 && it.isNotBlank() && '\u0000' !in it)
    }
}
