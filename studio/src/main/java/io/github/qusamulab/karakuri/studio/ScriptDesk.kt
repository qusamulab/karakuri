package io.github.qusamulab.karakuri.studio

import android.app.Application
import androidx.compose.runtime.*
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.viewModelScope
import io.github.qusamulab.karakuri.Widget
import kotlinx.coroutines.*

internal val templates = linkedMapOf(
    "Restore HP" to """// Add gold and freeze player HP.
game.add("gold", 500);
game.set("hp", 100);
game.freeze("hp");
console.log("Gold", game.get("gold"));""",
    "Watch report" to """for (const id of game.watched()) {
  console.log(id, game.history(id));
}""",
    "Inspect all" to """for (const id of game.ids()) {
  console.log(game.info(id));
}""",
    "Live panel" to """const hp = game.get("hp");
ui.text("Player health");
ui.meter("HP", hp, 100);
ui.button("Refill HP", "hp", 100);
console.log(game.event, hp);""",
    "Low HP" to """if (game.get("hp") < 35) {
  game.set("hp", 85);
  console.log("Recovered on", game.event);
}""",
    "Release freezes" to """for (const id of game.ids()) {
  game.freeze(id, false);
}"""
)

internal class ScriptDesk(private val vm: StudioModel) {
    var code by mutableStateOf(TextFieldValue(vm.store.text("draft", templates.values.first())))
    var busy by mutableStateOf(false)
    var lastMs by mutableLongStateOf(0)
    var errorLine by mutableIntStateOf(0)
    var widgets by mutableStateOf(emptyList<Widget>())
    var console by mutableStateOf(emptyList<String>())
    var triggerName by mutableStateOf("")
    var liveWrite by mutableStateOf(false)
    private var ticker: Job? = null
    private var queued: Job? = null
    private var draftJob: Job? = null
    private var applying = false
    private var armedSource = ""
    val completions = listOf("game.get(","game.set(","game.add(","game.ids()","game.info(","game.freeze(",
        "game.find(","game.history(","game.watched()","game.event","console.log(","ui.text(","ui.meter(","ui.button(")
    val suggestions: List<String> get() {
        val left = code.text.take(code.selection.min)
        val prefix = left.takeLastWhile { it.isLetterOrDigit() || it == '.' || it == '_' }
        val values = if (left.dropLast(prefix.length).endsWith("\"")) vm.fields.map { it.id } else completions
        return values.filter { it.startsWith(prefix, true) && it != prefix }.take(6)
    }
    fun insert(word: String) {
        val text = code.text
        val before = text.take(code.selection.min)
        val partial = before.takeLastWhile { it.isLetterOrDigit() || it == '.' || it == '_' }
        val start = if (word.startsWith(partial,true)) before.length - partial.length else before.length
        update(TextFieldValue(text.replaceRange(start,code.selection.max,word),TextRange(start+word.length)))
    }
    fun update(next: TextFieldValue) {
        if (next.text.length > 24000) { vm.message("Maximum 24,000 characters"); return }
        if (next.text != code.text) {
            if (triggerName.isNotEmpty()) disarm()
            errorLine = 0
            draftJob?.cancel()
            draftJob = vm.viewModelScope.launch { delay(350); flush() }
        }
        code = next
    }
    fun flush() { vm.store.save("draft",code.text) }
    fun save(name: String) {
        require(name.isNotBlank() && name.length <= 60) { "Enter a file name." }
        vm.store.save("src.$name",code.text)
        vm.message(vm.tx("Saved","保存しました"))
    }
    fun disarm() {
        queued?.cancel()
        ticker?.cancel()
        vm.api.stop()
        busy = false
        triggerName = ""
        armedSource = ""
        liveWrite = false
    }
    fun arm(event: String, seconds: Int, apply: Boolean) {
        require(code.text.isNotBlank())
        require(event.isNotBlank() && seconds in 1..3600)
        disarm()
        armedSource = code.text
        liveWrite = apply
        triggerName = event
        if (event=="timer") ticker = vm.viewModelScope.launch {
            while (isActive) { delay(seconds*1000L); trigger("timer") }
        }
        vm.log("Script","Armed $event · ${if (apply) "apply" else "preview"}")
    }
    fun trigger(event: String) {
        if (triggerName != event || busy || applying || queued?.isActive == true) return
        queued = vm.viewModelScope.launch {
            delay(120)
            if (!busy && event == triggerName) run(event)
        }
    }
    fun run(event: String = "manual") {
        if (busy) return
        flush()
        widgets = emptyList()
        busy = true
        errorLine = 0
        val automatic = event != "manual"
        val source = if (automatic) armedSource else code.text
        val started = android.os.SystemClock.elapsedRealtime()
        vm.api.execute(vm.getApplication<Application>(),source,event) { result ->
            busy = false
            lastMs = android.os.SystemClock.elapsedRealtime() - started
            result.onSuccess { plan ->
                widgets = plan.widgets
                val report = plan.log.trimEnd() + if (plan.details.isBlank()) "" else "\n" + plan.details
                print("$event · ${lastMs} ms\n${report.trim().ifEmpty { "OK" }}")
                if (plan.details.isNotBlank()) {
                    if (!automatic) vm.offer(plan)
                    else if (liveWrite) {
                        applying = true
                        try { plan.apply() } catch (e: Exception) {
                            print(e.message.orEmpty())
                        } finally { applying = false }
                    }
                }
            }.onFailure {
                val reason = it.message.orEmpty().take(1200)
                errorLine = Regex("""Line (\d+)""").find(reason)?.groupValues?.get(1)?.toIntOrNull()
                    ?: Regex(""":(\d+):\d+""").find(reason)?.groupValues?.get(1)?.toIntOrNull()?.minus(1)?.coerceAtLeast(1) ?: 0
                if (errorLine == 0 && "SyntaxError" in reason) {
                    val broken = reason.lines().getOrNull(1)?.trim()
                    val lines = source.lines()
                    val match = lines.indexOfFirst { it.trim() == broken }
                    errorLine = when {
                        match >= 0 -> match + 1
                        broken == "}" || lines.size == 1 -> lines.size
                        else -> 0
                    }
                }
                if (errorLine > 0 && code.text == source) {
                    val lines = source.split('\n')
                    val start = lines.take(errorLine-1).sumOf { line -> line.length+1 }.coerceAtMost(source.length)
                    code = code.copy(selection = TextRange(start, source.indexOf('\n',start).takeIf { n -> n>=0 } ?: source.length))
                }
                print("Error · ${lastMs} ms\n$reason")
                if (automatic) disarm()
            }
        }
    }
    private fun print(text: String) {
        console = (listOf(text) + console).take(60)
        vm.log("Script",text)
    }
}
