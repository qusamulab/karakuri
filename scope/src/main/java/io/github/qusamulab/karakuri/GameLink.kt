package io.github.qusamulab.karakuri

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.*

/** Explicit, process-local consent. Include the service declaration in the game's debug manifest. */
object GameLink {
    const val ACTION = "io.github.qusamulab.karakuri.GAME_LINK_V1"
    const val READ = 1
    const val WRITE = 2
    internal var api: DebugSession? = null
    internal var edit = false
    internal var client = ""

    @JvmStatic @JvmOverloads
    fun allow(context: Context, session: DebugSession, allowEdit: Boolean, clientPackage: String = "io.github.qusamulab.karakuri") {
        require(context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0)
        check(Looper.getMainLooper() == Looper.myLooper())
        api = session
        edit = allowEdit
        client = clientPackage
    }

    @JvmStatic fun revoke() {
        check(Looper.getMainLooper() == Looper.myLooper())
        api = null
        edit = false
        client = ""
    }
}

class GameLinkService : Service() {
    private fun permitted(uid: Int): Boolean {
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0) return false
        if (packageManager.checkSignatures(uid, Process.myUid()) != PackageManager.SIGNATURE_MATCH) return false
        val client = packageManager.getPackagesForUid(uid)?.singleOrNull() ?: return false
        return client == GameLink.client &&
            packageManager.getApplicationInfo(client,0).flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
    }

    private val endpoint by lazy {
        Messenger(Handler(Looper.getMainLooper()) { request ->
            val response = Bundle()
            try {
                val session = GameLink.api
                require(session != null && permitted(request.sendingUid)) { "Enable the link in the game first." }
                require(request.what == GameLink.READ || request.what == GameLink.WRITE)
                val rows = session.readings()
                require(rows.size <= 512 && rows.sumOf { it.value.length + it.name.length + it.id.length } < 64000)
                if (request.what == GameLink.WRITE) {
                    require(GameLink.edit) { "Read-only session." }
                    val data = request.data
                    val field = rows.first { it.id == data.getString("id") }
                    require(field.value == data.getString("before") && field.frozen == data.getBoolean("wasFrozen")) {
                        "Value changed. Reopen the editor."
                    }
                    val value = requireNotNull(data.getString("value"))
                    require(value.length <= 4096)
                    session.edit(listOf(field.id), value, data.getBoolean("frozen"))
                }
                val after = session.readings()
                response.putBoolean("edit",GameLink.edit)
                response.putStringArrayList("ids", ArrayList(after.map { it.id }))
                response.putStringArrayList("names", ArrayList(after.map { it.name }))
                response.putStringArrayList("types", ArrayList(after.map { it.kind.name }))
                response.putStringArrayList("values", ArrayList(after.map { it.value }))
                response.putBooleanArray("frozen", after.map { it.frozen }.toBooleanArray())
            } catch (e: Exception) {
                response.putString("error",e.message ?: "Link unavailable")
            }
            runCatching { request.replyTo?.send(Message.obtain().apply { what = request.what; data = response }) }
            true
        })
    }
    override fun onBind(intent: Intent): IBinder? =
        if (intent.action == GameLink.ACTION && applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) endpoint.binder else null
}
