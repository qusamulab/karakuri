package io.github.qusamulab.karakuri

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import java.math.BigDecimal

/** Points are equally spaced changes, not time samples. */
private class TraceView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val path = Path()
    private var points = floatArrayOf()
    private var color = SUB
    private val dots = FloatArray(WatchLog.LIMIT * 2)
    private var x = 0f
    private var y = 0f

    fun bind(trend: Trend) {
        if (points === trend.points) return
        points = trend.points
        color = when {
            points.size < 2 -> SUB
            points.last() < points.first() -> HOT
            else -> MINT
        }
        rebuild()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = rebuild()

    private fun rebuild() {
        path.rewind()
        val margin = context.dp(5).toFloat()
        val dx = (width - margin * 2) / (points.size - 1).coerceAtLeast(1)
        for ((i, v) in points.withIndex()) {
            x = margin + i * dx
            y = margin + (height - margin * 2) * (1 - v)
            dots[2 * i] = x
            dots[2 * i + 1] = y
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        if (points.size == 1) {
            x = width - margin
            path.lineTo(x, y)
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (points.isEmpty()) return
        paint.color = EDGE
        paint.strokeWidth = 1f
        canvas.drawLine(0f, height / 2f, width.toFloat(), height / 2f, paint)
        paint.style = Paint.Style.STROKE
        paint.color = color
        paint.strokeWidth = context.dp(2).toFloat()
        canvas.drawPath(path, paint)
        paint.style = Paint.Style.FILL
        if (points.size > 1 && width > points.size * context.dp(9)) {
            paint.strokeWidth = context.dp(4).toFloat()
            canvas.drawPoints(dots, 0, points.size * 2, paint)
        }
        canvas.drawCircle(x, y, context.dp(3).toFloat(), paint)
    }
}

private fun Context.showTrace(field: Field, readings: List<Any>) = sheet(field.label) { dialog ->
    val trend = Trend(readings.filterIsInstance<Number>())
    note("Recent readings   ${readings.size} / ${WatchLog.LIMIT}", SUB)
    put(TraceView(this@showTrace).apply { bind(trend) }, MATCH, 120, top=14)
    note("Low  ${trend.low}      High  ${trend.high}", INK, 14, 12, true)
    note("Each point marks a change. Only the final value of a batch is recorded.")
    note(readings.joinToString("  →  ") { it.display() }, MINT, 13, 15, true)
    put(context.chip("Close") { dialog.dismiss() }, MATCH, 44, top=16)
}

/** A recycled result row. Callbacks are bound once and always refer to the current field. */
internal class FieldRow(
    context: Context,
    private val session: Session,
    private val toggleWatch: (String) -> Unit,
    private val toggleSelection: (String) -> Unit,
    private val edit: (List<String>) -> Unit
) : LinearLayout(context) {
    private val star = put(context.icon("star", "Watch"), 44, 52)
    private val names = put(context.line(true).apply { gravity = Gravity.CENTER_VERTICAL }, 0, 62, 1.2f)
    private val title = names.put(context.label("", 15, INK, true))
    private val idLabel = names.put(context.label("", 11, SUB).apply { typeface = Typeface.MONOSPACE }, top=4)
    private val trace = put(TraceView(context), 0, 44, .87f, 4)
    private val numbers = put(context.line(true).apply { gravity = Gravity.CENTER_VERTICAL }, 0, 62, .95f, 3)
    private val value = numbers.put(context.label("",18,INK,true).apply {
        gravity = Gravity.END or Gravity.CENTER_VERTICAL
        typeface = Typeface.MONOSPACE
        setAutoSizeTextTypeUniformWithConfiguration(10,19,1,TypedValue.COMPLEX_UNIT_SP)
    }, MATCH, 25)
    private val delta = numbers.put(context.label("", 11, SUB).apply { gravity = Gravity.END })
    private val snow = put(context.icon("snow","Freeze"),44,48,before=5)
    private lateinit var item: Field
    private var selecting = false
    private var previousMark: Boolean? = null
    private var previousFreeze: Boolean? = null

    init {
        star.pressable { if (selecting) toggleSelection(item.id) else toggleWatch(item.id) }
        trace.pressable { context.showTrace(item, session.watch.samples(item.id)) }
    }

    fun bind(f: Field, watchTab: Boolean, multi: Boolean, marked: Boolean) {
        item = f
        selecting = multi
        val watched = f.id in session.watch
        star.name = if (multi) (if (marked) "checkOn" else "check") else "star"
        star.tint = if (multi) (if (marked) MINT else SUB) else if (watched) AMBER else SUB
        star.contentDescription = f.label + if (multi) ", select" else if (watched) ", unwatch" else ", watch"
        star.invalidate()
        title.text = f.label
        val showTrace = watchTab && !multi && f.kind.numeric
        trace.visibility = if (showTrace) VISIBLE else GONE
        val trend = if (showTrace) session.watch.trend(f.id) else null
        if (trend != null) {
            trace.bind(trend)
            trace.contentDescription = "View ${f.label} history"
        }
        idLabel.text = if (showTrace) f.id else context.getString(R.string.karakuri_field, f.kind.name, f.id)
        value.text = f.state.raw.display()
        value.setTextColor(if (f.state.frozen) COOL else INK)
        val difference = if (trend != null) trend.lastDelta
            else (session.search.latest?.values?.get(f.id) as? Number)?.let { f.numericValue?.minus(it.asDecimal()) }
        bindDelta(difference)
        snow.visibility = if (multi) GONE else VISIBLE
        val frozen = f.state.frozen
        snow.tint = if (frozen) COOL else SUB
        snow.contentDescription = f.label + if (frozen) ", unfreeze" else ", freeze"
        if (previousFreeze != frozen) {
            previousFreeze = frozen
            snow.pressable(if (frozen) 0x182aabff else 0) {
                session.edit(listOf(item.id), freeze = !item.state.frozen)
            }
        }
        snow.invalidate()
        if (previousMark != marked) {
            previousMark = marked
            pressable(if (marked) TEAL else 0) {
                if (selecting) toggleSelection(item.id) else edit(listOf(item.id))
            }
        }
    }

    private fun bindDelta(diff: BigDecimal?) {
        if (diff == null || diff.signum() == 0) {
            delta.visibility = GONE
            return
        }
        delta.visibility = VISIBLE
        val positive = diff.signum() > 0
        delta.text = context.getString(R.string.karakuri_diff, if (positive) "+" else "", diff.stripTrailingZeros().toPlainString())
        delta.setTextColor(if (positive) MINT else HOT)
    }
}
