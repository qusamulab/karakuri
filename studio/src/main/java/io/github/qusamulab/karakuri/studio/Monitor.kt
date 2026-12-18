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

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.*
import java.text.SimpleDateFormat
import java.util.*

@Composable internal fun Export(vm: StudioModel, name: String, mime: String, label: String, body: ()->String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var content by remember { mutableStateOf("") }
    val launcher = rememberLauncherForActivityResult(CreateDocument(mime)) { uri ->
        if (uri!=null) scope.launch {
            try {
                val text = content
                withContext(Dispatchers.IO) {
                    requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).bufferedWriter().use { it.write(text) }
                }
                vm.message(vm.tx("Exported","書き出しました"))
            } catch(e: Exception) {vm.message(e.message.orEmpty())}
        }
    }
    Tag(label) { vm.safe { content=body(); launcher.launch(name) } }
}

@Composable internal fun Import(vm: StudioModel, label: String, receive: (String)->Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val launcher = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri!=null) scope.launch {
            try {
                val text = withContext(Dispatchers.IO) {
                    requireNotNull(context.contentResolver.openInputStream(uri)).bufferedReader().use { reader ->
                        val buf = CharArray(4096)
                        val body = StringBuilder()
                        while(true) {
                            val n = reader.read(buf)
                            if (n<0) break
                            require(body.length+n<=4_000_000) { "File too large." }
                            body.append(buf,0,n)
                        }
                        body.toString().removePrefix("\uFEFF")
                    }
                }
                receive(text)
            } catch(e: Exception) { vm.message(e.message ?: "Invalid file") }
        }
    }
    Tag(label) { launcher.launch(arrayOf("*/*")) }
}

private fun Point.plottable(): Boolean {
    if (value.length > 48) return false
    val number = value.toBigDecimalOrNull() ?: return false
    return number.scale() in -512..512
}

private val palette = listOf(0xff40cc9a,0xff69a9ff,0xffffa457,0xffc391ff,0xffff759b,0xff09bbc4).map { Color(it) }
private fun timeTag(ms: Long) = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(ms))

@Composable internal fun MonitorPage(vm: StudioModel) {
    val live = remember(vm.revision) { vm.samples() }
    val isReplay = vm.replayFrame >= 0
    val source = if(isReplay) vm.replayData else live
    val points = if(isReplay) source.take(vm.replayFrame+1) else source.filter { it.id in vm.watch }
    val labels = if (isReplay) vm.replayData.map { it.id }.distinct() else vm.watch.toList()
    var edit by remember { mutableStateOf("") }
    var presets by remember { mutableStateOf(false) }
    var solo by remember { mutableStateOf("") }
    var normalized by remember { mutableStateOf(false) }
    var clear by remember { mutableStateOf(false) }
    val active = if(solo in labels) listOf(solo) else labels
    val first = points.firstOrNull()?.ms ?: 0
    val end = points.lastOrNull()?.ms ?: 0
    val lines = remember(points,active) {
        active.map { id -> points.filter { it.id==id && it.plottable() } }
    }
    val all = lines.flatten().map { it.value.toBigDecimal() }
    val lo = all.minOrNull()
    val hi = all.maxOrNull()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        RowStrip {
            Tag(if(vm.rec) "● REC" else vm.tx("Record","記録"), vm.rec) {vm.capture(!vm.rec)}
            Tag(vm.tx("Presets","プリセット")){presets=true}
            Tag(if(vm.playingTrace) vm.tx("Pause","一時停止") else vm.tx("Replay","再生"),isReplay){
                vm.safe { if(vm.playingTrace) vm.seek(source,vm.replayFrame) else vm.playTrace(source) }
            }
            Tag(vm.tx("Scale each","個別目盛り"),normalized){normalized=!normalized}
        }
        if (labels.isEmpty() && !isReplay) Hint(vm.tx("Star fields in Search to start a trace.","検索で★を付けるとグラフに表示します。"))
        if (all.isNotEmpty()) {
            val grid = colors.outlineVariant
            Canvas(Modifier.fillMaxWidth().height(125.dp).background(colors.surfaceContainer,RoundedCornerShape(12.dp)).padding(10.dp)) {
                for(i in 0..4) drawLine(grid,Offset(0f,size.height*i/4f),Offset(size.width,size.height*i/4f),1.dp.toPx())
                for ((index,line) in lines.withIndex()) {
                    if (line.isEmpty() || lo==null || hi==null) continue
                    val min = if(normalized) line.minOf { it.value.toBigDecimal() } else lo
                    val max = if(normalized) line.maxOf { it.value.toBigDecimal() } else hi
                    val seriesColor = palette[labels.indexOf(active[index])%palette.size]
                    var prev: Offset? = null
                    for(p in line) {
                        val v = if(max.compareTo(min)==0) .5f else (p.value.toBigDecimal()-min).divide(max-min,java.math.MathContext.DECIMAL64).toFloat()
                        val xy=Offset(size.width*(p.ms-first).toFloat()/(end-first).coerceAtLeast(1),size.height*(1-v))
                        prev?.let { drawLine(seriesColor,it,xy,2.dp.toPx()) }
                        if (line.size < 64) drawCircle(seriesColor,2.5.dp.toPx(),xy)
                        prev=xy
                    }
                    prev?.let { drawLine(seriesColor,it,Offset(size.width,it.y),1.dp.toPx()) }
                }
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                Hint(timeTag(first));Hint(if(normalized) vm.tx("Relative","相対値") else "$lo – $hi");Hint(timeTag(end))
            }
        }
        if (source.isNotEmpty()) Row(verticalAlignment=Alignment.CenterVertically) {
            Slider(value=if (isReplay) vm.replayFrame.toFloat() else source.lastIndex.toFloat(),
                onValueChange={vm.seek(source,it.toInt())},valueRange=0f..source.lastIndex.coerceAtLeast(1).toFloat(),modifier=Modifier.weight(1f).height(32.dp))
            if (isReplay) Tag(vm.tx("Live","ライブ")){vm.seek(emptyList(),-1)}
            else Hint("  ${points.size} pts")
        }
        val lastRows = points.associateBy { it.id }
        for ((i,id) in labels.withIndex()) {
            val field=vm.fields.find { it.id==id }
            val current = if (isReplay) lastRows[id]?.value ?: "—" else field?.value ?: "—"
            val before = if (isReplay) points.firstOrNull { it.id==id }?.value else vm.comparison[id]?.value
            Row(Modifier.fillMaxWidth().heightIn(min=37.dp),verticalAlignment=Alignment.CenterVertically) {
                Text("●  "+(field?.name ?: id),Modifier.weight(1.3f).clickable { solo=if (solo==id) "" else id }.padding(vertical=6.dp),
                    color=if(solo.isEmpty() || id==solo) palette[i%palette.size] else colors.onSurfaceVariant,fontSize=14.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                Text(if(before!=null && current!=before) "$before → $current" else current,Modifier.weight(1f),
                    fontSize=13.sp,fontFamily=FontFamily.Monospace,maxLines=2,overflow=TextOverflow.Ellipsis)
                if(field!=null && !isReplay) Text(if(id in vm.alarms) "◆" else "⋯",Modifier.clickable {edit=id}.padding(7.dp),color=colors.primary)
            }
        }
        RowStrip {
            Tag(vm.tx("Compare from now","比較基準を更新")){vm.comparison=vm.fields.associateBy { it.id }}
            Export(vm,"trace.csv","text/csv","CSV") {csv(source)}
            Export(vm,"trace.json","application/json","JSON") {exportTrace(source)}
            Import(vm,vm.tx("Open trace","記録を開く")) {vm.seek(parseTrace(it),0)}
            Tag(vm.tx("Clear","消去")) {clear=true}
        }
        Hint(vm.tx("Tap a label to isolate its line. Drag the slider to inspect a past reading.","名前で単独表示。スライダーで記録を確認できます。"))
    }
    if (edit.isNotEmpty()) EditFields(vm,listOf(edit)){edit=""}
    if (presets) StateDialog(vm,true){presets=false}
    if (clear) Sheet(vm.tx("Clear recording?","監視記録を消去しますか？"),{clear=false}) {
        Tag(vm.tx("Clear","消去"),true){vm.capture(vm.rec,true);vm.seek(emptyList(),-1);clear=false}
    }
}

@Composable internal fun StateDialog(vm: StudioModel, watch: Boolean, dismiss:()->Unit) {
    val prefix = if(watch) "watch-preset.v1." else "state."
    var name by remember { mutableStateOf("") }
    var failure by remember { mutableStateOf("") }
    var replace by remember { mutableStateOf(false) }
    var remove by remember { mutableStateOf("") }
    Sheet(if(watch) vm.tx("Watch presets","監視プリセット") else vm.tx("Game states","ゲーム状態"),dismiss) {
        val files = remember(vm.revision) { vm.store.names(prefix) }
        Entry(name,vm.tx("New name","新しい名前"),Modifier.fillMaxWidth()){name=it.take(64);replace=false}
        Tag(if(replace) vm.tx("Confirm overwrite","上書きを確定") else vm.tx("Save current","現在の値を保存"),true) {
            try {
                if (name in files && !replace) replace=true
                else {vm.saveState(name,watch);dismiss()}
            } catch(e:Exception) {failure=e.message.orEmpty()}
        }
        if(failure.isNotEmpty()) Hint(failure,colors.error)
        for(key in files) Row(verticalAlignment=Alignment.CenterVertically) {
            Text(key,Modifier.weight(1f).clickable {
                try { vm.restoreState(key,watch);dismiss() } catch(e:Exception) {failure=e.message.orEmpty()}
            }.padding(vertical=8.dp))
            Tag(if(remove==key) vm.tx("Confirm","確認") else "×") {
                if(remove==key) {
                    vm.store.remove(prefix+key)
                    if(!watch) vm.store.remove("clock."+key)
                    vm.revision++
                    remove=""
                } else remove=key
            }
        }
    }
}
