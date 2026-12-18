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

import java.text.SimpleDateFormat
import java.util.*

@Composable internal fun GamePage(vm:StudioModel) {
    var state by remember { mutableStateOf(false) }
    var logs by remember { mutableStateOf(false) }
    var seed by remember { mutableStateOf(vm.fields.find {it.id=="seed"}?.value ?: "42") }
    var error by remember {mutableStateOf("")}
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Section(vm.metrics.ifBlank {vm.tx("Collecting metrics…","測定中…")})
        RowStrip {
            Tag(if(vm.paused) vm.tx("Resume","再開") else vm.tx("Pause","停止"),vm.paused){vm.pause(!vm.paused)}
            Tag(vm.tx("Step","コマ送り")){vm.step()}
            Tag(vm.tx("Save / load","保存・復元")){state=true}
            for(cmd in vm.game.commands) Tag(cmd){vm.command(vm.game.commands.indexOf(cmd))}
        }
        RowStrip {
            for(speed in listOf(.25f,.5f,1f,2f,4f)) Tag("${speed.toString().removeSuffix(".0")}×", vm.scale==speed){vm.speed(speed)}
        }
        Hint(vm.tx("Fixed steps at 60 Hz. Paused actions run on the next step. CPU is measured per core. Memory shows the app's Java heap.",
            "60Hzの固定ステップです。停止中の操作は次のコマで実行。CPUは1コア基準、メモリはJavaヒープです。"))
        if(vm.fields.any{it.id=="seed"}) Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            Entry(seed,"Seed",Modifier.weight(1f)){seed=it}
            Tag(vm.tx("Set seed","シード設定")){vm.safe {vm.edit(listOf("seed"),seed,false)}}
        }
        Section(vm.tx("Scenario recorder","シナリオ記録")+"  "+vm.scenarioStatus)
        RowStrip {
            if(vm.scenarioStatus=="PLAY") Tag(vm.tx("Stop replay","再生停止")){vm.stopReplay()}
            else Tag(if(vm.scenarioStatus=="REC") vm.tx("Stop & save","停止して保存") else vm.tx("Record","記録"),vm.scenarioStatus=="REC"){
                vm.recordScenario(vm.scenarioStatus!="REC")
            }
            if(vm.scenarioStatus.isEmpty() && vm.store.text("scenario").isNotEmpty())
                Tag(vm.tx("Replay","再生")){vm.safe {vm.replayScenario()}}
            Tag(vm.tx("Logs","ログ")){logs=true}
        }
        Section(vm.tx("Event timeline","イベント履歴"))
        EventList(vm.timeline.take(24))
    }
    if(state) StateDialog(vm,false){state=false}
    if(logs) Sheet(vm.tx("Debug log","デバッグログ"),{logs=false}) {
        Entry(error,vm.tx("Filter events","検索"),Modifier.fillMaxWidth()){error=it}
        EventList(vm.timeline.filter { it.category.contains(error,true) || it.message.contains(error,true) })
    }
}
@Composable private fun EventList(events: List<Event>) {
    val format=remember { SimpleDateFormat("HH:mm:ss",Locale.US) }
    for(event in events) Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        Text(format.format(Date(event.at)),fontFamily=FontFamily.Monospace,fontSize=11.sp,color=colors.onSurfaceVariant)
        Text(event.category,color=colors.secondary,fontSize=12.sp)
        Text(event.message,fontSize=13.sp,lineHeight=18.sp,modifier=Modifier.weight(1f))
    }
}

@Composable internal fun SettingsPage(vm:StudioModel) {
    var incoming by remember { mutableStateOf<String?>(null) }
    var remote by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        RowStrip {
            Tag(vm.tx("Connect game","ゲーム接続"),true) {remote=true}
            Tag("English",!vm.japanese){vm.japanese=false;vm.store.save("language","en")}
            Tag("日本語",vm.japanese){vm.japanese=true;vm.store.save("language","ja")}
        }
        RowStrip {
            for(theme in listOf("Dark","Light","AMOLED")) Tag(theme,theme==vm.theme){vm.theme=theme;vm.store.save("theme",theme)}
        }
        Row(verticalAlignment=Alignment.CenterVertically) {
            Hint(vm.tx("Opacity","不透明度")+"  ${(vm.opacity*100).toInt()}%")
            Slider(vm.opacity,{vm.opacity=it},Modifier.weight(1f),valueRange=.45f..1f,onValueChangeFinished={vm.store.save("opacity",vm.opacity.toString())})
        }
        Section(vm.tx("Tap a tab to move it left","タップでタブを左に移動"))
        RowStrip { for(page in vm.order) Tag("‹ "+page.name){vm.reorder(page)} }
        Section(vm.tx("Quick actions","ショートカット"))
        RowStrip {
            for(cmd in vm.game.commands) Tag(cmd,cmd in vm.shortcuts){
                vm.shortcuts=vm.store.toggle("shortcuts",cmd)
            }
        }
        Section(vm.tx("Settings backup","設定のバックアップ"))
        RowStrip {
            Export(vm,"karakuri-settings.json","application/json",vm.tx("Export","書き出し")){vm.store.export()}
            Import(vm,vm.tx("Import","読み込み")){incoming=it}
        }
        Section(vm.tx("Plugins","プラグイン"))
        for(plugin in vm.plugins) Tag(plugin.title) {
            vm.safe {val result=plugin.action(vm.api);vm.message(result);vm.log(plugin.title,result)}
        }
        Hint("karakuri 2.0  ·  ${vm.fields.size} fields")
    }
    if(remote) RemotePanel(vm){remote=false}
    incoming?.let { source -> Sheet(vm.tx("Import settings?","設定を読み込みますか？"),{incoming=null}) {
        Hint(vm.tx("Replace preferences and watch subscriptions. Scripts and game saves stay on this device.","設定と監視対象を変更します。スクリプトとゲームのセーブは維持されます。"))
        Tag(vm.tx("Apply","適用"),true){
            incoming=null
            vm.safe {vm.store.import(source);vm.loadOptions()}
        }
    }}
}
