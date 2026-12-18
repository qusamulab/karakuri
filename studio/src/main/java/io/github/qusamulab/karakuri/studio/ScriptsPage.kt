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

import androidx.compose.ui.text.input.*
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalFocusManager

private val syntax = Regex("""//[^\n]*|"(?:\\.|[^"\\])*"|'(?:\\.|[^'\\])*'|\b(?:if|else|let|const|for|of|return|function|true|false|throw|var|while)\b|\b(?:game|console|ui)\.\w+|\b\d+(?:\.\d+)?\b""")
private fun highlight(text: AnnotatedString, light: Boolean): TransformedText {
    val result = buildAnnotatedString {
        append(text)
        for (token in syntax.findAll(text.text)) {
            val word = token.value
            val color = when {
                word.startsWith("//") -> if(light) 0xff47596f else 0xff93a1bd
                word.first() in "\"'" -> if(light) 0xff08624b else 0xff80e5be
                word.first().isDigit() -> if(light) 0xff904008 else 0xffffc078
                word.contains('.') -> if(light) 0xff095fb4 else 0xff81c8ff
                else -> if(light) 0xff873ca3 else 0xffd9a6ff
            }
            addStyle(SpanStyle(color=Color(color)),token.range.first,token.range.last+1)
        }
    }
    return TransformedText(result,OffsetMapping.Identity)
}

@Composable internal fun ScriptsPage(vm: StudioModel,compact:Boolean) {
    val desk=vm.scripts
    val keyboard=LocalSoftwareKeyboardController.current
    val focus=LocalFocusManager.current
    var dialog by remember { mutableStateOf("") }
    var large by remember { mutableStateOf(false) }
    val vertical=rememberScrollState()
    val horizontal=rememberScrollState()
    val light = vm.theme=="Light"
    val transform=remember(light){ VisualTransformation {highlight(it,light)} }
    val style=TextStyle(fontFamily=FontFamily.Monospace,fontSize=13.sp,lineHeight=20.sp,color=colors.onSurface)
    Column(Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(5.dp)) {
        if (!compact) RowStrip {
            Tag(if(desk.busy) "■" else vm.tx("▶ Run","▶ 実行"),true) {
                keyboard?.hide();focus.clearFocus()
                if(desk.busy) desk.disarm() else vm.safe {desk.run()}
            }
            Tag(vm.tx("Files","ファイル")){dialog="files"}
            Tag(vm.tx("Triggers","トリガー"), desk.triggerName.isNotEmpty()){dialog="trigger"}
            Tag("API"){dialog="api"}
            Tag(vm.tx("Console","コンソール")){large=!large}
        }
        if (!large || compact) {
            Box(Modifier.fillMaxWidth().weight(1f).background(colors.surfaceContainer,RoundedCornerShape(10.dp)).padding(8.dp)) {
                Row(Modifier.verticalScroll(vertical)) {
                    val count = desk.code.text.count { it=='\n' }+1
                    Text(buildAnnotatedString {
                        for (i in 1..count) {
                            withStyle(SpanStyle(if(i==desk.errorLine) colors.error else colors.onSurfaceVariant)){append(i.toString())}
                            if (i<count) append("\n")
                        }
                    },style=style,textAlign=androidx.compose.ui.text.style.TextAlign.End)
                    Spacer(Modifier.width(9.dp))
                    BoxWithConstraints(Modifier.weight(1f)) {
                        val width=maxWidth
                        BasicTextField(desk.code,desk::update,Modifier.horizontalScroll(horizontal).widthIn(min=width).heightIn(min=105.dp),
                            visualTransformation=transform,textStyle=style,cursorBrush=SolidColor(colors.primary))
                    }
                }
            }
            if(desk.suggestions.isNotEmpty()) RowStrip {
                for (word in desk.suggestions) Text(word,Modifier.clickable { desk.insert(word) }.padding(horizontal=6.dp,vertical=5.dp),
                    fontSize=12.sp,fontFamily=FontFamily.Monospace,color=colors.secondary)
            }
        }
        if(!compact) {
            Row(Modifier.fillMaxWidth().clickable { large=!large },verticalAlignment=Alignment.CenterVertically) {
                Text(vm.tx("Console","コンソール")+"  ·  ${desk.lastMs} ms",fontWeight=FontWeight.SemiBold,color=colors.primary,fontSize=13.sp)
                if(desk.errorLine>0) Hint("   L${desk.errorLine}",colors.error)
                Spacer(Modifier.weight(1f))
                Text(if(large)"⌄" else "⌃",fontSize=20.sp)
            }
            val consoleSize = if (large) Modifier.weight(1f) else Modifier.heightIn(max=if(desk.widgets.isEmpty()) 78.dp else 138.dp)
            Column(consoleSize.fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(5.dp)){
                for(w in desk.widgets) when(w.type) {
                    "text" -> Text(w.label,fontSize=14.sp)
                    "meter" -> { Hint(w.label); LinearProgressIndicator(progress={w.value.toFloatOrNull()?.coerceIn(0f,1f) ?: 0f},
                        modifier=Modifier.fillMaxWidth(),color=colors.primary) }
                    "button" -> Tag(w.label,true) { vm.safe {
                        val field=vm.fields.first { it.id==w.target }
                        vm.offer(vm.api.restore("Widget",listOf(field.copy(value=w.value))))
                    } }
                }
                if(desk.console.isEmpty()) Hint(vm.tx("Run a script to review its changes.","実行結果がここに表示されます。"))
                for (line in desk.console) {
                    Text(line,style=style.copy(fontSize=12.sp,lineHeight=17.sp),color=if(line.startsWith("Error")) colors.error else colors.onSurface)
                    HorizontalDivider(color=colors.outlineVariant)
                }
                if(large) Tag(vm.tx("Clear log","ログ消去")){desk.console=emptyList()}
            }
        }
    }
    when(dialog) {
        "files" -> Files(vm){dialog=""}
        "trigger" -> Triggers(vm){dialog=""}
        "api" -> Sheet(vm.tx("Script API","スクリプトAPI"),{dialog=""}) {
            Hint(vm.tx("Tap to insert at the cursor. Scripts run synchronously for up to three seconds.","タップで挿入。同期処理を3秒まで実行できます。"))
            for (word in desk.completions + vm.fields.map { JSONObjectQuote(it.id) }) {
                Text(word,Modifier.fillMaxWidth().clickable {desk.insert(word);dialog=""}.padding(6.dp),style=style)
            }
        }
    }
}

private fun JSONObjectQuote(s:String)=org.json.JSONObject.quote(s)

@Composable private fun Files(vm: StudioModel, dismiss:()->Unit) {
    val desk=vm.scripts
    var name by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf("") }
    var files by remember { mutableStateOf(vm.store.names("src.")) }
    Sheet(vm.tx("Script files","スクリプト管理"),dismiss) {
        if(pending!=null) {
            Hint(vm.tx("Replace your current draft?","下書きを置き換えますか？"))
            Text(pending.orEmpty().take(250),fontSize=12.sp,fontFamily=FontFamily.Monospace)
            RowStrip {
                Tag(vm.tx("Open","開く"),true) {desk.update(TextFieldValue(pending.orEmpty()));desk.flush();dismiss()}
                Tag(vm.tx("Cancel","キャンセル")){pending=null}
            }
        } else {
            Entry(name,vm.tx("File name","ファイル名"),Modifier.fillMaxWidth()){name=it.take(60);confirm=""}
            RowStrip {
                Tag(if(confirm=="replace") vm.tx("Replace?","上書き？") else vm.tx("Save","保存"),true) {
                    if(name in files && confirm!="replace") confirm="replace"
                    else vm.safe {desk.save(name);dismiss()}
                }
                Import(vm,vm.tx("Import","読込")){ require(it.length<=24000 && '\u0000' !in it);pending=it.removePrefix("\uFEFF") }
                Export(vm,name.ifBlank { "karakuri" }.removeSuffix(".js")+".js","application/javascript",vm.tx("Export","出力")){desk.code.text}
                Tag(vm.tx("New","新規")){pending=""}
            }
            for(file in files) Row(verticalAlignment=Alignment.CenterVertically) {
                Text(file,Modifier.weight(1f).clickable {pending=vm.store.text("src.$file")}.padding(8.dp))
                Tag(if(confirm=="del$file")vm.tx("Delete?","削除？") else "×"){
                    if(confirm=="del$file") {vm.store.remove("src.$file");files=vm.store.names("src.");confirm=""}
                    else confirm="del$file"
                }
            }
            Section(vm.tx("Templates","テンプレート"))
            for((title,body) in templates) Tag(title,false,Modifier.fillMaxWidth()){pending=body}
        }
    }
}

@Composable private fun Triggers(vm: StudioModel, dismiss:()->Unit) {
    val desk=vm.scripts
    var event by remember { mutableStateOf(desk.triggerName.ifEmpty{"timer"}) }
    var seconds by remember { mutableStateOf("5") }
    var auto by remember { mutableStateOf(desk.liveWrite) }
    Sheet(vm.tx("Run on event","実行条件"),dismiss) {
        Hint(vm.tx("Foreground only. Editing the script or leaving the app stops the trigger.","前面のみ有効です。コードの編集・アプリの切り替えで停止します。"))
        if(desk.triggerName.isNotBlank()) Tag(vm.tx("Stop","停止")+" · "+desk.triggerName,true) { desk.disarm();dismiss() }
        Section(vm.tx("Interval or action","定期実行・ゲーム操作"))
        RowStrip { for (e in listOf("timer")+vm.game.commands.map{"action:$it"}) Tag(e,event==e){event=e} }
        if(event=="timer") Entry(seconds,vm.tx("Seconds","秒"),Modifier.fillMaxWidth()){seconds=it.filter(Char::isDigit).take(4)}
        Section(vm.tx("Value changed","変数変更時"))
        RowStrip { for(f in vm.fields) Tag(f.id,event=="change:${f.id}"){event="change:${f.id}"} }
        Row(verticalAlignment=Alignment.CenterVertically) {
            Hint(vm.tx("Apply edits automatically","変更を自動適用する"))
            Spacer(Modifier.weight(1f)); Switch(auto,{auto=it})
        }
        Hint(if(auto) vm.tx("This will change live game values without further prompts.","以降は確認なしで値を変更します。") else vm.tx("Proposed edits go to the console.","変更案をコンソールに出力します。"))
        Tag(vm.tx("Start","開始")+" · $event",true,Modifier.fillMaxWidth()) {
            vm.safe { desk.arm(event,if(event=="timer") seconds.toInt() else 1,auto);dismiss() }
        }
    }
}
