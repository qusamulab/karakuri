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

import android.content.pm.ApplicationInfo
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlin.math.roundToInt

internal val colors: ColorScheme @Composable get() = MaterialTheme.colorScheme
private val dark = darkColorScheme(
    background = Color(0xff101521), surface = Color(0xff101521), surfaceContainer = Color(0xff1c2436),
    surfaceVariant = Color(0xff263148), primary = Color(0xff68efbf), onPrimary = Color(0xff0b2423),
    secondary = Color(0xff8cccff), onSurface = Color(0xfff3f6ff), onSurfaceVariant = Color(0xffa3b2cd),
    error = Color(0xffff94a5), outlineVariant = Color(0xff2b354a)
)
private val light = lightColorScheme(primary=Color(0xff00694e),secondary=Color(0xff146392),
    surface=Color(0xfffafbff),background=Color(0xfffafbff),surfaceContainer=Color(0xffe7eef8))

@Composable internal fun Tag(label: String, active: Boolean = false, onPress: () -> Unit) =
    Tag(label, active, Modifier, onPress)

@Composable internal fun Tag(label: String, active: Boolean, modifier: Modifier,
                              onPress: () -> Unit) {
    Surface(onClick = onPress, shape=RoundedCornerShape(10.dp),
        color=if (active) colors.primary else colors.surfaceContainer,
        contentColor=if (active) colors.onPrimary else colors.onSurface,
        modifier=modifier.heightIn(min=38.dp)) {
        Box(Modifier.padding(horizontal=12.dp,vertical=7.dp), contentAlignment=Alignment.Center) {
            Text(label, fontSize=13.sp, fontWeight=FontWeight.SemiBold, maxLines=1, overflow=TextOverflow.Ellipsis)
        }
    }
}
@Composable internal fun RowStrip(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement=Arrangement.spacedBy(7.dp),
        verticalAlignment=Alignment.CenterVertically, content=content)
}
@Composable internal fun Hint(text: String, color: Color = colors.onSurfaceVariant) {
    Text(text,color=color,fontSize=13.sp,lineHeight=18.sp)
}
@Composable internal fun Section(text: String) {
    Text(text,fontWeight=FontWeight.Bold,color=colors.primary,fontSize=14.sp,modifier=Modifier.padding(top=5.dp))
}
@Composable internal fun Entry(value: String, hint: String, modifier: Modifier=Modifier, changed: (String)->Unit) {
    BasicTextField(value,changed,modifier.heightIn(min=42.dp).background(colors.surfaceContainer,RoundedCornerShape(10.dp))
        .padding(horizontal=12.dp,vertical=10.dp),singleLine=true,textStyle=TextStyle(color=colors.onSurface,fontSize=15.sp),
        cursorBrush=SolidColor(colors.primary),decorationBox={ inner ->
            Box(contentAlignment=Alignment.CenterStart) {
                if (value.isEmpty()) Text(hint,color=colors.onSurfaceVariant,fontSize=13.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                inner()
            }
        })
}
@Composable internal fun Sheet(title: String, dismiss: ()->Unit, body: @Composable ColumnScope.()->Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest=dismiss) {
        Surface(shape=RoundedCornerShape(20.dp), color=colors.surface, tonalElevation=3.dp) {
            Column(Modifier.fillMaxWidth().padding(18.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text(title,Modifier.weight(1f),fontWeight=FontWeight.SemiBold,fontSize=18.sp,maxLines=2)
                    Tag("×",onPress=dismiss)
                }
                Column(Modifier.fillMaxWidth().weight(1f,fill=false).verticalScroll(rememberScrollState()),
                    verticalArrangement=Arrangement.spacedBy(10.dp),content=body)
            }
        }
    }
}

/** Host the game view with the inspector in this Activity only. */
fun ComponentActivity.installStudio(model: StudioModel, gameView: View) {
    if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0) {
        setContentView(gameView)
        return
    }
    setContent {
        LaunchedEffect(model) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                try { while (true) withFrameNanos(model::frame) }
                finally { model.scripts.flush(); model.background() }
            }
        }
        val scheme = when (model.theme) {
            "Light" -> light
            "AMOLED" -> dark.copy(background=Color.Black,surface=Color.Black,surfaceContainer=Color(0xff12151b))
            else -> dark
        }
        MaterialTheme(colorScheme=scheme) {
            Surface(Modifier.fillMaxSize(),color=colors.background) {
                StudioLayout(model, gameView)
            }
        }
    }
}

@Composable private fun StudioLayout(vm: StudioModel, game: View) {
    var history by remember { mutableStateOf(false) }
    var location by remember { mutableStateOf(Offset.Zero) }
    var mini by remember { mutableStateOf(Offset.Zero) }
    BackHandler(!vm.collapsed) { vm.collapsed=true }
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
        val width = maxWidth
        val height = maxHeight
        val ime = WindowInsets.ime.getBottom(LocalDensity.current)>0
        val side = width >= 670.dp && !ime
        val free = vm.floating && !ime && height >= 440.dp
        val gameW = if (side) width * .46f else width
        val gameH = if (side) height else if (ime) 0.dp else (height*.345f).coerceAtMost(350.dp)
        val panelW = if (free) (width*.92f).coerceAtMost(530.dp) else if (side) width-gameW else width
        val panelH = if (free) (height*.68f).coerceAtLeast(315.dp).coerceAtMost(height) else if (side) height else height-gameH
        val density = LocalDensity.current
        fun pos(p: Offset, w: Dp, h: Dp) = with(density) {
            IntOffset(p.x.roundToInt().coerceIn(0,(width-w).roundToPx().coerceAtLeast(0)),
                p.y.roundToInt().coerceIn(0,(height-h).roundToPx().coerceAtLeast(0)))
        }
        val full = free || vm.collapsed
        AndroidView(factory={game},modifier=if (full) Modifier.fillMaxSize() else Modifier.size(gameW,gameH))
        if (vm.collapsed) {
            val row = vm.fields.filter { it.id in vm.watch }.take(3)
            Surface(Modifier.offset { pos(mini,170.dp,56.dp) }.width(170.dp).height(56.dp)
                .pointerInput(Unit) { detectDragGestures { c,delta -> c.consume(); mini+=delta } }
                .clickable { vm.collapsed=false },color=colors.surface.copy(alpha=.93f),shape=RoundedCornerShape(13.dp)) {
                Column(Modifier.padding(horizontal=10.dp),verticalArrangement=Arrangement.Center) {
                    Text("karakuri   ↗",color=colors.primary,fontWeight=FontWeight.Bold,fontSize=14.sp)
                    Text(row.joinToString("  ") { "${it.id} ${it.value}" }.ifEmpty { vm.metrics },maxLines=1,fontSize=11.sp,
                        overflow=TextOverflow.Ellipsis)
                }
            }
        } else {
            val panel = if (free) Modifier.offset { pos(location,panelW,panelH) }
                else Modifier.align(if (side) Alignment.CenterEnd else Alignment.BottomCenter)
            Surface(panel.size(panelW,panelH).graphicsLayer { alpha = vm.opacity },
                shape=RoundedCornerShape(if(free) 18.dp else 0.dp),color=colors.surface) {
                Column {
                    val compact = ime && height < 280.dp
                    if (!compact) {
                        Row(Modifier.fillMaxWidth().height(46.dp).padding(horizontal=12.dp),
                            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            Row(Modifier.weight(1f).fillMaxHeight().pointerInput(free) {
                                if (free) detectDragGestures { c,delta -> c.consume(); location+=delta }
                            },verticalAlignment=Alignment.CenterVertically) {
                                Text(if (free) "⠿" else "⌗", color=colors.primary,fontSize=23.sp,fontWeight=FontWeight.Bold)
                                Text(" karakuri",fontWeight=FontWeight.Bold,fontSize=18.sp)
                                if(panelW>365.dp) Text(if(vm.scripts.triggerName.isEmpty()) "   ● Live" else "  ● JS",
                                    fontSize=11.sp,color=colors.primary)
                            }
                            Tag("↶") { history=true }
                            Tag(if(vm.floating) "▣" else "↗",vm.floating) {
                                if (!vm.floating) location=Offset(12f,with(density) { (height*.25f).toPx() })
                                vm.floating=!vm.floating
                            }
                            Tag("⌄") { vm.collapsed=true }
                        }
                        Row(Modifier.fillMaxWidth().height(39.dp)) {
                            for (page in vm.order) {
                                val active=page==vm.tab
                                val name = if (vm.japanese) listOf("検索","監視","コード","ゲーム","設定")[page.ordinal] else page.name
                                Column(Modifier.weight(1f).fillMaxHeight().clickable { vm.tab=page },
                                    horizontalAlignment=Alignment.CenterHorizontally) {
                                    Box(Modifier.weight(1f),contentAlignment=Alignment.Center) {
                                        Text(name,color=if(active) colors.primary else colors.onSurfaceVariant,
                                            fontSize=if(panelW<365.dp) 11.sp else 13.sp,fontWeight=FontWeight.SemiBold,maxLines=1)
                                    }
                                    Box(Modifier.fillMaxWidth().height(2.dp).background(if(active) colors.primary else colors.outlineVariant))
                                }
                            }
                        }
                        if (vm.shortcuts.isNotEmpty()) RowStrip {
                            vm.shortcuts.forEach { command -> Tag("⚡ $command") { vm.command(vm.game.commands.indexOf(command)) } }
                        }
                    }
                    Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal=12.dp,vertical=7.dp)) {
                        when (vm.tab) {
                            Page.Search -> SearchPage(vm)
                            Page.Monitor -> MonitorPage(vm)
                            Page.Scripts -> ScriptsPage(vm,compact)
                            Page.Game -> GamePage(vm)
                            Page.Settings -> SettingsPage(vm)
                        }
                    }
                }
            }
        }
        if (vm.notice.isNotEmpty()) Surface(Modifier.align(Alignment.BottomCenter).padding(14.dp).clickable { vm.notice="" },
            color=colors.primary,shape=RoundedCornerShape(14.dp)) {
            Text(vm.notice,Modifier.padding(12.dp),color=colors.onPrimary,fontSize=13.sp,maxLines=4)
        }
    }
    vm.preview?.let { plan ->
        Sheet(vm.tx("Review changes","変更の確認"),{vm.preview=null}) {
            if (plan.log.isNotBlank()) Hint(plan.log)
            Text(plan.details.ifBlank { vm.tx("Restore simulation and clock","シミュレーションを復元") })
            Tag(vm.tx("Apply","適用"),true,Modifier.fillMaxWidth()) { vm.safe { vm.accept() } }
        }
    }
    if (history) Sheet(vm.tx("Edit history","編集履歴"),{history=false}) {
        vm.revision
        val edits = vm.api.history
        RowStrip {
            if (edits.isNotEmpty()) Tag(vm.tx("Undo","取り消す"),true) { vm.safe { vm.api.undo() } }
            if (vm.api.canRedo) Tag(vm.tx("Redo","やり直す")) { vm.safe { vm.api.redo() } }
        }
        if (edits.isEmpty()) Hint(vm.tx("No edits yet.","編集履歴はありません。"))
        for (item in edits) { Section(item.title); Hint(item.details) }
    }
}
