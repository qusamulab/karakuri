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

import kotlinx.coroutines.delay

@Composable internal fun SearchPage(vm: StudioModel) {
    var options by remember { mutableStateOf(false) }
    var selection by remember { mutableStateOf(setOf<String>()) }
    var editing by remember { mutableStateOf(emptyList<String>()) }
    val results = vm.results()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(vm.revision) {
        now=System.currentTimeMillis()
        delay(1100)
        now=System.currentTimeMillis()
    }
    Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            Tag("☰",vm.savedSearches.isNotEmpty()) { options=true }
            Entry(vm.query,vm.tx("Name, ID or value","変数名、ID、値"),Modifier.weight(1f)) { vm.query=it.take(512) }
            Tag(if (vm.filteredIds==null) vm.tx("Search","検索") else vm.tx("Refine","絞り込み"),true) {
                vm.search(vm.query,vm.filteredIds!=null); selection=emptySet()
            }
        }
        if(vm.queryError.isNotEmpty()) Hint(vm.queryError, colors.error)
        RowStrip {
            if(vm.filteredIds!=null) {
                Tag(vm.tx("Back","戻る")) { vm.clearSearch(true); selection=emptySet() }
                Tag(vm.tx("Clear","クリア")) { vm.clearSearch(false); selection=emptySet() }
            }
            Tag("★",vm.favoriteOnly) { vm.favoriteOnly=!vm.favoriteOnly; selection=emptySet() }
            for (category in listOf("") + vm.fields.map { it.category }.distinct()) {
                Tag(category.ifEmpty { vm.tx("All","すべて") }, vm.category==category) {
                    vm.category=category; selection=emptySet()
                }
            }
        }
        Row(verticalAlignment=Alignment.CenterVertically,modifier=Modifier.fillMaxWidth()) {
            Hint(if(selection.isEmpty()) vm.tx("${results.size} fields","${results.size}件") else vm.tx("${selection.size} selected","${selection.size}件選択中"))
            Spacer(Modifier.weight(1f))
            if (selection.isNotEmpty()) {
                Tag(vm.tx("Edit","編集"),true) { editing=selection.toList() }
                Tag(vm.tx("Done","終了")) { selection=emptySet() }
            } else {
                Text(vm.tx("Snapshot","基準値"),Modifier.clickable { vm.search(""); vm.message(vm.tx("Baseline captured","基準値を記録しました")) }.padding(8.dp), color=colors.secondary,fontSize=13.sp)
                Text(vm.tx("Select all","全選択"),Modifier.clickable { selection=results.map { it.id }.toSet() }.padding(8.dp),color=colors.primary,fontSize=13.sp)
            }
        }
        LazyColumn(Modifier.weight(1f)) {
            items(results,key={it.id}) { f ->
                val id = f.id
                val picked = id in selection
                val recent = now - (vm.changed[id] ?: 0L) < 1000
                fun select(){ selection=if (picked) selection-id else selection+id }
                Row(Modifier.fillMaxWidth().background(when {
                    picked -> colors.primary.copy(alpha=.17f)
                    recent -> colors.secondary.copy(alpha=.14f)
                    else -> Color.Transparent
                },RoundedCornerShape(10.dp)).heightIn(min=58.dp),verticalAlignment=Alignment.CenterVertically) {
                    val starred = id in vm.watch
                    Text(if(selection.isNotEmpty()) (if(picked)"☑" else "☐") else if (starred)"★" else "☆",
                        Modifier.clickable { if(selection.isNotEmpty()) select() else vm.toggleWatch(id) }.padding(9.dp),
                        fontSize=21.sp,color=if(starred) Color(0xffe8aa41) else colors.onSurfaceVariant)
                    Row(Modifier.weight(1f).clickable { if (selection.isEmpty()) editing=listOf(id) else select() }.padding(vertical=7.dp),
                        verticalAlignment=Alignment.CenterVertically) {
                        Column(Modifier.weight(1.4f)) {
                            Text((if(id in vm.favorites) "★ " else "")+f.name,fontWeight=FontWeight.SemiBold,fontSize=15.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                            Text("${f.kind} · $id",fontSize=11.sp,color=colors.onSurfaceVariant,fontFamily=FontFamily.Monospace,maxLines=1,overflow=TextOverflow.Ellipsis)
                        }
                        Text(f.value,Modifier.weight(.95f),fontFamily=FontFamily.Monospace,fontSize=16.sp,
                            textAlign=androidx.compose.ui.text.style.TextAlign.End,maxLines=1,overflow=TextOverflow.Ellipsis,
                            color=if(f.frozen) colors.secondary else colors.onSurface)
                    }
                    Text("❄\uFE0E",Modifier.background(if(f.frozen) colors.primary.copy(alpha=.18f) else Color.Transparent,RoundedCornerShape(10.dp)).clickable { vm.safe { vm.edit(listOf(id),null,!f.frozen) } }.padding(10.dp),
                        fontSize=21.sp,color=if(f.frozen) colors.primary else colors.onSurfaceVariant)
                }
                HorizontalDivider(color=colors.outlineVariant,thickness=.5.dp)
            }
            if(results.isEmpty()) item { Hint(vm.tx("No matches. Try Clear or another category.","該当なし。条件を変えてください。")) }
        }
    }
    if (editing.isNotEmpty()) EditFields(vm,editing) { editing=emptyList(); selection=emptySet() }
    if (options) Sheet(vm.tx("Query library","検索ライブラリ"),{options=false}) {
        Hint(vm.tx("Combine clauses with AND or OR. AND is evaluated first. Use changes for the last 60 seconds.","AND・ORを使えます。ANDを優先し、changesは直近60秒の変更回数です。"))
        if(vm.query.isNotBlank()) Tag(if(vm.query in vm.savedSearches) vm.tx("Unsave","保存解除") else vm.tx("Save query","検索を保存"),true) {
            vm.savedSearches=vm.store.toggle("queries",vm.query)
        }
        val demo=listOf("value~100:5","name~^hp OR category:Combat","changes>=2","type=BOOLEAN AND value=true","type=STRING","increased","decreased","changed","frozen")
        for ((title,queries) in listOf(vm.tx("Saved","保存済み") to vm.savedSearches,vm.tx("Examples","例") to demo,vm.tx("Recent","履歴") to vm.pastSearches)) {
            if (queries.isEmpty()) continue
            Section(title)
            queries.forEach { q ->
                Text(q,Modifier.fillMaxWidth().clickable { vm.query=q; options=false }.padding(vertical=6.dp),
                    fontSize=13.sp,fontFamily=FontFamily.Monospace)
            }
        }
    }
}

@Composable internal fun EditFields(vm: StudioModel, ids: List<String>, dismiss: ()->Unit) {
    val base = remember(ids) { vm.fields.filter { it.id in ids } }
    val one = base.singleOrNull()
    var value by remember { mutableStateOf(one?.value.orEmpty()) }
    var frozen by remember { mutableStateOf(one?.frozen) }
    var error by remember { mutableStateOf("") }
    var alarm by remember { mutableStateOf(vm.alarms[one?.id]?.let { (if (it.above) ">" else "<")+it.threshold }.orEmpty()) }
    var category by remember { mutableStateOf(one?.category.orEmpty()) }
    fun checked(action:()->Unit) { try {action();error=""} catch(e:Exception) {error=e.message.orEmpty()} }
    Sheet(one?.name ?: vm.tx("Batch edit","一括編集"),dismiss) {
        if(one!=null) Hint("${one.kind} · ${one.id}   "+if(one.kind.numeric) "${one.min} – ${one.max}" else "")
        if(one?.kind==Kind.BOOLEAN) RowStrip { for (v in listOf("true","false")) Tag(v,v==value) {value=v} }
        else Entry(value,vm.tx("New value","新しい値"),Modifier.fillMaxWidth()) {value=it}
        RowStrip {
            if(one==null) Tag(vm.tx("Keep","現状維持"),frozen==null){frozen=null}
            Tag(vm.tx("Freeze","固定"),frozen==true){frozen=true}
            Tag(vm.tx("Release","解除"),frozen==false){frozen=false}
        }
        if(error.isNotEmpty()) Hint(error,colors.error)
        fun apply(reset:Boolean) = checked {
            require(base.all { old -> vm.fields.any { it.id==old.id && it.value==old.value && it.frozen==old.frozen } }) { "Values changed. Reopen this editor." }
            vm.edit(ids,if(reset || one==null && value.isBlank()) null else value,frozen,reset)
            dismiss()
        }
        RowStrip { Tag(vm.tx("Apply","適用"),true) {apply(false)}; Tag(vm.tx("Reset","初期値")) {apply(true)} }
        if(one!=null) {
            Section(vm.tx("Tools","ツール"))
            Tag("★ "+vm.tx("Favorite","お気に入り"),one.id in vm.favorites) { vm.favorites=vm.store.toggle("favorites",one.id) }
            Entry(category,vm.tx("Category","カテゴリ"),Modifier.fillMaxWidth()) {category=it}
            Tag(vm.tx("Set category","カテゴリを設定")) {checked {vm.group(one.id, category)}}
            if (one.kind.numeric) {
                Entry(alarm,vm.tx("Alert e.g. <30","通知の例 <30"),Modifier.fillMaxWidth()) {alarm=it}
                Tag(if(alarm.isBlank()) vm.tx("Clear alarm","通知を解除") else vm.tx("Set alarm","通知を設定")) {checked {vm.setAlarm(one.id,alarm);dismiss()}}
            }
        }
    }
}
