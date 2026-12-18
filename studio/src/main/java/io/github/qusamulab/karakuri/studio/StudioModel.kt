package io.github.qusamulab.karakuri.studio

import android.app.Application
import android.os.Process
import android.widget.Toast
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.qusamulab.karakuri.*
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.roundToInt

enum class Page { Search, Monitor, Scripts, Game, Settings }

/** The owner is a ComponentActivity. No Activity or View is retained by this model. */
class StudioModel(
    application: Application,
    val game: GameHost,
    val plugins: List<StudioPlugin> = emptyList(),
    storage: String = "karakuri"
) : AndroidViewModel(application) {
    val api = DebugSession(game.bank)
    internal val store = Storage(application.getSharedPreferences(storage, 0))
    private val trace = Recorder()
    internal val clock = GameClock()
    private val unsubscribe: () -> Unit
    internal var fields by mutableStateOf(api.readings())
    internal var snapshots by mutableStateOf(fields.associate { it.id to it.value })
    internal val changed = mutableStateMapOf<String, Long>()
    internal var watch by mutableStateOf(setOf<String>())
    internal var favorites by mutableStateOf(store.list("favorites"))
    internal var shortcuts by mutableStateOf(store.list("shortcuts"))
    internal var tab by mutableStateOf(Page.Search)
    internal var order by mutableStateOf(Page.entries.toList())
    internal var opacity by mutableFloatStateOf(1f)
    internal var theme by mutableStateOf("Dark")
    internal var japanese by mutableStateOf(false)
    internal var collapsed by mutableStateOf(false)
    internal var floating by mutableStateOf(false)
    internal var notice by mutableStateOf("")
    internal var preview by mutableStateOf<Preview?>(null)
    internal var onApply: (() -> Unit)? = null
    internal var revision by mutableIntStateOf(0)
    internal var timeline by mutableStateOf(emptyList<Event>())
    internal var rec by mutableStateOf(true)
    internal var paused by mutableStateOf(false)
    internal var scale by mutableFloatStateOf(1f)
    internal var metrics by mutableStateOf("")
    internal var comparison by mutableStateOf(fields.associateBy { it.id })
    internal var pastSearches by mutableStateOf(store.list("recent"))
    internal var savedSearches by mutableStateOf(store.list("queries"))
    internal var query by mutableStateOf("")
    internal var queryError by mutableStateOf("")
    internal var category by mutableStateOf("")
    internal var filteredIds by mutableStateOf<List<String>?>(null)
    internal var favoriteOnly by mutableStateOf(false)
    internal val alarms = mutableStateMapOf<String, Alarm>()
    internal var replayFrame by mutableIntStateOf(-1)
    internal var replayData by mutableStateOf(emptyList<Point>())
    internal var playingTrace by mutableStateOf(false)
    private var playback: Job? = null
    private var lastFrame = 0L
    private var metricAt = 0L
    private var cpu = 0L
    private var frames = 0
    private val queued = ArrayDeque<Int>()
    private var scenario: MutableList<Step>? = null
    private var scenarioAt = 0L
    private var scenarioInitial = emptyList<Reading>()
    private var replaySteps = ArrayDeque<Step>()
    internal var scenarioStatus by mutableStateOf("")
    var feedback: ((String, Int) -> Unit)? = null
    internal val scripts = ScriptDesk(this)
    private var banner: Job? = null

    init {
        loadOptions()
        unsubscribe = api.observe(::onValues)
        log("System", "Studio attached · ${fields.size} fields")
    }

    internal fun tx(en: String, ja: String) = if (japanese) ja else en
    internal fun safe(task: () -> Unit) {
        try { task() } catch (e: Exception) { message(e.message ?: "Invalid input") }
    }

    internal fun message(text: String) {
        notice = text
        banner?.cancel()
        banner = viewModelScope.launch { delay(3000); notice = "" }
    }

    internal fun log(category: String, text: String) {
        timeline = (listOf(Event(System.currentTimeMillis(),category,text.take(512))) + timeline).take(256)
    }

    private fun emit(event: String) {
        for (plugin in plugins) runCatching {
            plugin.onEvent(event, fields)?.let { log(plugin.title, it) }
        }.onFailure { log("Plugin",it.message.orEmpty()) }
        scripts.trigger(event)
    }

    internal fun loadOptions() {
        theme = store.text("theme","Dark")
        japanese = store.text("language","en") == "ja"
        opacity = store.text("opacity","1").toFloatOrNull()?.coerceIn(.45f,1f) ?: 1f
        val tabs = store.list("tabs").mapNotNull { n -> Page.entries.find { it.name == n } }
        order = (tabs + Page.entries).distinct()
        favorites = store.list("favorites")
        shortcuts = store.list("shortcuts").filter { it in game.commands }
        savedSearches = store.list("queries")
        val selected = store.prefs.getStringSet("watch",emptySet()).orEmpty()
        val categories = JSONObject(store.text("categories","{}"))
        val limits = JSONObject(store.text("alarms","{}"))
        alarms.clear()
        for (f in fields) {
            api.watch(f.id, f.id in selected)
            if (categories.has(f.id)) game.bank.category(categories.getString(f.id), f.id)
            if (limits.has(f.id)) {
                val str = limits.getString(f.id)
                alarms[f.id] = Alarm(str.drop(1).toDouble(), str.first() == '>')
            }
        }
        fields = api.readings()
        watch = api.watched
        revision++
        markBaseline()
    }

    internal fun reorder(page: Page) {
        val items = order.toMutableList()
        val index = items.indexOf(page)
        items.removeAt(index)
        items.add(if (index == 0) items.size else index - 1, page)
        order = items
        store.save("tabs",JSONArray(items.map { it.name }).toString())
    }

    internal fun toggleWatch(id: String) {
        api.watch(id, id !in watch)
        watch = api.watched
        store.prefs.edit().putStringSet("watch", watch).apply()
        if (id in watch && rec) trace.add(Point(System.currentTimeMillis(),id,fields.first { it.id==id }.value))
        revision++
    }

    internal fun setAlarm(id: String, text: String) {
        if (text.isBlank()) alarms.remove(id) else {
            require(text.first() in "<>" && text.drop(1).trim().toDoubleOrNull()?.isFinite() == true) { "Use >100 or <20" }
            alarms[id] = Alarm(text.drop(1).toDouble(), text.first()=='>')
            if (id !in watch) toggleWatch(id)
        }
        val result = JSONObject()
        alarms.forEach { (key,a) -> result.put(key,(if (a.above) ">" else "<") + a.threshold) }
        store.save("alarms",result.toString())
    }

    internal fun group(id: String, name: String) {
        require(name.length in 1..80)
        game.bank.category(name,id)
        store.save("categories",JSONObject(store.text("categories","{}")).put(id,name).toString())
        fields = api.readings()
    }

    private fun onValues(ids: Set<String>) {
        val old = fields.associateBy { it.id }
        fields = api.readings()
        val now = System.currentTimeMillis()
        for (f in fields) {
            if (f.id !in ids) continue
            val previous = old[f.id] ?: continue
            if (f.value == previous.value) continue
            changed[f.id] = now
            trace.mark(f.id, now)
            if (rec && f.id in watch) trace.add(Point(now,f.id,f.value))
            if (alarms[f.id]?.crossed(previous.value, f.value) == true) {
                val text = "${f.name}  ${previous.value} → ${f.value}"
                log("Alert", text)
                message(text)
                Toast.makeText(getApplication(),text,Toast.LENGTH_SHORT).show()
            }
            log("Value", "${f.name}  ${previous.value} → ${f.value}")
            emit("change:${f.id}")
        }
        revision++
    }

    internal fun frequency(id: String) = trace.frequency(id,System.currentTimeMillis())
    internal fun results(): List<Reading> {
        val prior = filteredIds
        return fields.filter {
            (prior == null || it.id in prior) && (category.isEmpty() || it.category == category) &&
                (!favoriteOnly || it.id in favorites)
        }
    }
    private val previousFilters = ArrayDeque<Pair<List<String>?,Map<String,String>>>()
    internal fun search(text: String, refine: Boolean = false) {
        try {
            val compiled = FieldQuery(text)
            val source = if (refine) results() else fields
            val ids = source.filter { compiled.matches(QueryInput(it,frequency(it.id),snapshots[it.id])) }.map { it.id }
            previousFilters.addLast(filteredIds to snapshots)
            if (previousFilters.size > 32) previousFilters.removeFirst()
            filteredIds = ids
            snapshots = fields.associate { it.id to it.value }
            queryError = ""
            query = text
            if (text.isNotBlank()) {
                pastSearches = (listOf(text) + pastSearches).distinct().take(40)
                store.save("recent",JSONArray(pastSearches).toString())
            }
        } catch (e: IllegalArgumentException) { queryError = e.message.orEmpty() }
    }
    internal fun clearSearch(back: Boolean) {
        val prior = if (back) previousFilters.removeLastOrNull() else null
        if (!back) previousFilters.clear()
        filteredIds = prior?.first
        snapshots = prior?.second ?: fields.associate { it.id to it.value }
        query = ""; queryError = ""; category = ""; favoriteOnly = false
    }

    internal fun edit(ids: List<String>, text: String?, freeze: Boolean?, reset: Boolean = false) {
        api.edit(ids,text,freeze,reset)
    }

    internal fun offer(p: Preview, after: (() -> Unit)? = null) {
        onApply = after
        preview = p
    }

    internal fun accept() {
        val pending = preview ?: return
        preview = null
        pending.apply()
        onApply?.invoke()
        onApply = null
        log("Edit", pending.details)
        message(tx("Changes applied", "変更を適用しました"))
    }
    internal fun saveState(name: String, watched: Boolean) {
        require(name.isNotBlank() && name.length <= 64)
        val items = if (watched) fields.filter { it.id in watch } else fields
        require(items.isNotEmpty()) { "Watch a field first." }
        store.save((if (watched) "watch-preset.v1." else "state.") + name, items.encode().toString())
        if (!watched) store.save("clock.$name", clock.elapsed.toString())
        revision++
        message(tx("Saved", "保存しました"))
    }
    internal fun restoreState(name: String, watched: Boolean) {
        val key = (if (watched) "watch-preset.v1." else "state.") + name
        val data = decodeState(JSONArray(store.text(key)), fields)
        if (!watched) require(data.size == fields.size) { "Game schema changed." }
        offer(api.restore(name, data)) {
            if (!watched) {
                clock.reset(store.text("clock.$name","0").toLong())
                queued.clear()
                replaySteps.clear()
                scenarioStatus = ""
            }
        }
    }

    private fun markBaseline() {
        if (!rec) return
        val time = System.currentTimeMillis()
        for (f in fields) if (f.id in watch) trace.add(Point(time,f.id,f.value))
    }
    internal fun capture(start: Boolean, clear: Boolean = false) {
        rec = start
        if (clear) trace.clear()
        if (start) markBaseline()
        revision++
    }
    internal fun samples(): List<Point> { revision; return trace.data() }

    internal fun seek(points: List<Point>, index: Int) {
        playback?.cancel()
        playingTrace = false
        replayData = points
        replayFrame = index.coerceIn(-1,points.lastIndex)
    }
    internal fun playTrace(points: List<Point>) {
        require(points.isNotEmpty()) { "No samples yet" }
        playback?.cancel()
        replayData = points
        playingTrace = true
        playback = viewModelScope.launch {
            val start = if (replayData == points && replayFrame in 0 until points.lastIndex) replayFrame else 0
            for (i in start..points.lastIndex) {
                if (i > start) delay((points[i].ms-points[i-1].ms).coerceIn(0,30000))
                replayFrame = i
            }
            playingTrace = false
        }
    }

    fun command(index: Int) {
        if (paused) {
            if (queued.size < 64) queued.addLast(index)
            message(tx("Queued for the next frame","次のフレームで実行します"))
        } else dispatch(index)
    }
    private fun dispatch(index: Int) {
        val command = game.commands[index]
        if (scenario != null) {
            scenario?.add(Step(clock.elapsed - scenarioAt,index))
            if (scenario!!.size >= 512) recordScenario(false)
        }
        val result = game.dispatch(index)
        feedback?.invoke(result,index)
        log("Action","$command · $result")
        emit("action:$command")
    }
    internal fun recordScenario(start: Boolean) {
        if (start) {
            scenarioInitial = fields
            scenario = mutableListOf()
            scenarioAt = clock.elapsed
            replaySteps.clear()
            scenarioStatus = "REC"
        } else {
            val steps = JSONArray()
            scenario.orEmpty().forEach { steps.put(JSONArray().put(it.at).put(it.index)) }
            store.save("scenario",JSONObject().put("initial",scenarioInitial.encode())
                .put("steps",steps).put("frame",scenarioAt).toString())
            scenario = null
            scenarioStatus = ""
            revision++
        }
    }
    internal fun replayScenario() {
        require(scenario == null) { "Stop recording first." }
        val data = JSONObject(store.text("scenario","{}"))
        val steps = data.getJSONArray("steps")
        require(steps.length()>0) { "Record at least one action." }
        val parsed = List(steps.length()) { i ->
            val row = steps.getJSONArray(i)
            Step(row.getLong(0),row.getInt(1).also { require(it in game.commands.indices) })
        }
        val baseline = decodeState(data.getJSONArray("initial"), fields)
        offer(api.restore("Replay", baseline)) {
            scripts.disarm()
            queued.clear()
            clock.reset(data.getLong("frame"))
            scenarioAt = clock.elapsed
            replaySteps = ArrayDeque(parsed)
            scenarioStatus = "PLAY"
            pause(false)
            playDue()
        }
    }
    private fun playDue() {
        while (replaySteps.isNotEmpty() && replaySteps.first().at <= clock.elapsed - scenarioAt)
            dispatch(replaySteps.removeFirst().index)
        if (replaySteps.isEmpty() && scenarioStatus == "PLAY") scenarioStatus = ""
    }
    internal fun stopReplay() { replaySteps.clear(); scenarioStatus = "" }
    internal fun pause(state: Boolean) { paused = state; clock.paused = state }
    internal fun speed(value: Float) { clock.scale = value; scale = value }
    internal fun step() { pause(true); tick(0,true); revision++ }
    private fun tick(ns: Long, single: Boolean = false) {
        val start = clock.elapsed
        val count = clock.advance(ns,single)
        repeat(count) { offset ->
            clock.elapsed = start + offset + 1
            if (queued.isNotEmpty()) dispatch(queued.removeFirst())
            game.tick(clock.elapsed)
            playDue()
        }
    }
    internal fun frame(now: Long) {
        if (lastFrame != 0L) tick(now-lastFrame)
        lastFrame = now
        frames++
        if (now - metricAt >= 1_000_000_000L) {
            val cpuNow = Process.getElapsedCpuTime()
            if (metricAt != 0L) {
                val ms = (now-metricAt)/1e6
                val heap = (Runtime.getRuntime().totalMemory()-Runtime.getRuntime().freeMemory()) / 1048576
                metrics = String.format(Locale.US,"%d FPS   ·   CPU %.1f%%   ·   %d MB", (frames*1000/ms).roundToInt(), (cpuNow-cpu)*100.0/ms, heap)
            }
            cpu = cpuNow
            frames = 0
            metricAt = now
        }
    }
    fun background() {
        scripts.disarm()
        playback?.cancel()
        playingTrace = false
        lastFrame = 0L
        metricAt = 0L
    }
    override fun onCleared() { unsubscribe(); api.close() }
}
