package io.github.qusamulab.karakuri.studio

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import io.github.qusamulab.karakuri.*

import android.content.*
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.*
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay

private data class RemoteValue(val id:String,val label:String,val type:String,val value:String,val frozen:Boolean)
private class Connection(private val context: Context) : ServiceConnection {
    private var endpoint: Messenger? = null
    private var bound = false
    private var generation = 0
    private var reply: Messenger? = null
    var writeError by mutableStateOf("")
    var status by mutableStateOf("")
    var fields by mutableStateOf(emptyList<RemoteValue>())
    var editable by mutableStateOf(false)
    var linked by mutableStateOf(false)
    var filter by mutableStateOf("")
    fun connect(component: ComponentName) {
        close()
        val token = generation
        reply = Messenger(Handler(Looper.getMainLooper()) { msg ->
            if (token == generation) runCatching {
                val data=msg.data
                val error = data.getString("error")
                if (msg.what == GameLink.WRITE) writeError = error.orEmpty()
                editable=data.getBoolean("edit")
                if (error!=null) {
                    status=error
                    fields=emptyList()
                } else {
                    fields = data.getStringArrayList("ids")!!.mapIndexed { i,id ->
                        RemoteValue(id,data.getStringArrayList("names")!![i],data.getStringArrayList("types")!![i],
                            data.getStringArrayList("values")!![i],data.getBooleanArray("frozen")!![i])
                    }
                    status=if(editable) "Live · editing enabled" else "Live · read only"
                }
            }.onFailure { status="Invalid response";fields=emptyList() }
            true
        })
        status="Connecting…"
        bound=runCatching {
            context.bindService(Intent(GameLink.ACTION).setComponent(component),this,Context.BIND_AUTO_CREATE)
        }.getOrDefault(false)
        if (!bound) status="Unable to connect"
    }
    override fun onServiceConnected(name: ComponentName, service: IBinder) {
        endpoint=Messenger(service);linked=true;send()
    }
    override fun onServiceDisconnected(name: ComponentName) {close();status="Disconnected"}
    fun close() {
        writeError=""
        generation++
        if (bound) runCatching {context.unbindService(this)}
        bound=false;linked=false;editable=false;fields=emptyList();endpoint=null;reply=null;status=""
    }
    fun send(field: RemoteValue?=null,value:String="",frozen:Boolean=false) {
        val msg = Message.obtain()
        msg.replyTo=reply
        msg.what=if (field==null) GameLink.READ else GameLink.WRITE
        if(field!=null) msg.data=Bundle().apply {
            putString("id",field.id); putString("value",value); putBoolean("frozen",frozen)
            putString("before",field.value); putBoolean("wasFrozen",field.frozen)
        }
        try {endpoint?.send(msg)} catch (_: RemoteException){close();status="Disconnected"}
    }
}

@Composable internal fun RemotePanel(vm: StudioModel,dismiss:()->Unit) {
    val context = LocalContext.current
    val pm = context.packageManager
    val client=remember { Connection(context) }
    var edit by remember { mutableStateOf<RemoteValue?>(null) }
    val services=remember {
        pm.queryIntentServices(Intent(GameLink.ACTION),0).map { it.serviceInfo }.filter {
            it.exported && it.packageName != context.packageName &&
            (it.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) &&
            pm.checkSignatures(context.packageName,it.packageName)==PackageManager.SIGNATURE_MATCH
        }
    }
    DisposableEffect(client){onDispose {client.close()}}
    LaunchedEffect(client.linked,edit) {
        while(client.linked && edit==null) {delay(500);client.send()}
    }
    Sheet(vm.tx("Connect game","ゲーム接続"),dismiss) {
        Hint(vm.tx("Open a linked debug game and allow access there. Return here to connect.",
            "連携するデバッグゲームを開き、接続を許可してから戻ってください。"))
        if (services.isEmpty()) Hint(vm.tx("No signed game links found. Install the playground APK to try it.","対応するゲームがありません。サンプルAPKをインストールしてください。"))
        for (info in services) {
            Section(info.applicationInfo.loadLabel(pm).toString())
            Hint(info.packageName)
            RowStrip {
                Tag(vm.tx("Open","起動")){vm.safe {context.startActivity(requireNotNull(pm.getLaunchIntentForPackage(info.packageName))
                    .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))}}
                Tag(vm.tx("Connect","接続"),true){client.connect(ComponentName(info.packageName,info.name))}
                if(client.linked) Tag(vm.tx("Disconnect","切断")){client.close()}
            }
        }
        Hint(client.status,colors.primary)
        if (client.writeError.isNotEmpty()) Hint(client.writeError,colors.error)
        if (client.fields.isNotEmpty()) Entry(client.filter,vm.tx("Filter fields","変数を検索"),Modifier.fillMaxWidth()) {client.filter=it}
        client.fields.filter { it.id.contains(client.filter,true) || it.label.contains(client.filter,true) }.forEach { f ->
            Row(Modifier.fillMaxWidth().clickable(enabled=client.editable) {edit=f}.padding(vertical=9.dp)) {
                Column(Modifier.weight(1f)){ Text(f.label);Hint(f.type+" · "+f.id) }
                Text((if(f.frozen)"❄ " else "")+f.value,Modifier.weight(.65f),color=colors.primary,maxLines=2)
            }
        }
    }
    edit?.let { field ->
        var text by remember {mutableStateOf(field.value)}
        var freeze by remember {mutableStateOf(field.frozen)}
        Sheet(field.label,{edit=null}){
            if (field.type == "BOOLEAN") RowStrip {
                for (v in listOf("true", "false")) Tag(v, text == v) { text = v }
            } else Entry(text,vm.tx("Value","値"),Modifier.fillMaxWidth()){text=it.take(4096)}
            Tag(vm.tx("Freeze","固定"),freeze){freeze=!freeze}
            Tag(vm.tx("Apply","適用"),true){client.send(field,text,freeze);edit=null}
        }
    }
}
