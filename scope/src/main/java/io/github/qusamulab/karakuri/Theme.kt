package io.github.qusamulab.karakuri

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

internal val BG = Color.rgb(16, 21, 33)
internal val CARD = Color.rgb(28, 35, 52)
internal val INK = Color.rgb(242, 246, 255)
internal val SUB = Color.rgb(156, 171, 196)
internal val EDGE = Color.rgb(46, 56, 77)
internal val MINT = Color.rgb(103, 240, 191)
internal val TEAL = Color.rgb(21, 58, 56)
internal val COOL = Color.rgb(115, 204, 255)
internal val HOT = Color.rgb(255, 142, 157)
internal val AMBER = Color.rgb(255, 211, 112)
internal const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
internal const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

internal fun Context.dp(n: Int) = if (n <= 0) n else (resources.displayMetrics.density * n).roundToInt()
internal fun View.pad(h: Int, v: Int = 0) = setPadding(context.dp(h), context.dp(v), context.dp(h), context.dp(v))
internal fun Context.box(fill: Int, radius: Int = 10, stroke: Int? = null) = GradientDrawable().apply {
    setColor(fill)
    cornerRadius = dp(radius).toFloat()
    if (stroke != null) setStroke(dp(1), stroke)
}
internal fun View.pressable(fill: Int = 0, radius: Int = 10, line: Int? = null, action: () -> Unit) {
    background = RippleDrawable(ColorStateList.valueOf(0x28ffffff), context.box(fill, radius, line), context.box(Color.WHITE, radius))
    setOnClickListener { action() }
    isFocusable = true
}
internal fun Context.line(vertical: Boolean = false) = LinearLayout(this).apply {
    orientation = if (vertical) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
    gravity = if (vertical) Gravity.NO_GRAVITY else Gravity.CENTER_VERTICAL
}
internal fun <V : View> LinearLayout.put(v: V, w: Int = MATCH, h: Int = WRAP, weight: Float = 0f, before: Int = 0, top: Int = 0): V {
    addView(v, LinearLayout.LayoutParams(context.dp(w), context.dp(h), weight).apply {
        marginStart = context.dp(before); topMargin = context.dp(top)
    })
    return v
}
internal fun Context.label(str: String, size: Int = 14, ink: Int = INK, bold: Boolean = false, center: Boolean = false) =
    TextView(this).apply {
        text = str
        setTextColor(ink)
        textSize = size.toFloat()
        typeface = Typeface.create(if (bold) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
        gravity = if (center) Gravity.CENTER else Gravity.CENTER_VERTICAL
        includeFontPadding = false
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
    }
internal fun Context.chip(title: String, fill: Int = CARD, ink: Int = INK, action: () -> Unit) =
    label(title, 13, ink, true, true).apply {
        pad(7)
        setAutoSizeTextTypeUniformWithConfiguration(10, 14, 1, TypedValue.COMPLEX_UNIT_SP)
        pressable(fill, 10, action = action)
    }
internal fun Context.icon(name: String, description: String, color: Int = SUB, size: Int = 21, action: (() -> Unit)? = null) =
    Glyph(this, name, color, size).apply {
        contentDescription = description
        if (action != null) pressable(action = action)
    }

/** Small density-independent strokes, so the panel doesn't need an icon font. */
internal class Glyph(ctx: Context, var name: String, var tint: Int, val side: Int) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val stroke = Path()
    override fun performClick(): Boolean = super.performClick()
    override fun onDraw(canvas: Canvas) = with(canvas) {
        val unit = context.dp(side) / 24f
        translate((width - 24*unit)/2f, (height - 24*unit)/2f)
        scale(unit, unit)
        p.color = tint
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1.85f
        fun line(vararg coords: Int) {
            val path = stroke.apply { rewind() }
            path.moveTo(coords[0].toFloat(), coords[1].toFloat())
            for (i in 2 until coords.size step 2) path.lineTo(coords[i].toFloat(), coords[i+1].toFloat())
            drawPath(path,p)
        }
        when (name) {
            "logo" -> {
                p.strokeWidth = 2.2f
                line(3,8,3,3,8,3); line(16,3,21,3,21,8)
                line(3,16,3,21,8,21); line(16,21,21,21,21,16)
                p.strokeWidth = 3.1f
                line(8,7,8,17)
                line(16,7,11,12,16,17)
            }
            "help" -> {
                drawCircle(12f,12f,9f,p)
                drawPath(stroke.apply { rewind();
                    moveTo(9f,9f); cubicTo(9f,5.5f,15f,5.5f,15f,9f)
                    cubicTo(15f,11f,12f,11.5f,12f,13f)
                },p)
                p.strokeWidth=2.4f; drawPoint(12f,16.7f,p)
            }
            "fold" -> line(5,9,12,16,19,9)
            "search" -> { drawCircle(10.4f,10.4f,7f,p); line(16,16,21,21) }
            "history" -> {
                drawArc(3.5f,3.5f,20.5f,20.5f,200f,309f,false,p)
                line(3,4,3,10,9,10); line(12,7,12,12,16,14)
            }
            "star" -> {
                val path = stroke.apply { rewind() }
                for (i in 0..9) {
                    val r = if (i%2 == 0) 9.7f else 5.1f
                    val theta = Math.PI * i / 5
                    val x = 12 + r*sin(theta).toFloat()
                    val y = 12.6f - r*cos(theta).toFloat()
                    if (i == 0) path.moveTo(x,y) else path.lineTo(x,y)
                }
                path.close()
                if (tint == AMBER) p.style = Paint.Style.FILL_AND_STROKE
                drawPath(path,p)
            }
            "snow" -> {
                p.strokeWidth = 1.7f
                repeat(6) {
                    line(12,2,12,12); line(9,4,12,7,15,4)
                    rotate(60f,12f,12f)
                }
            }
            "close" -> { line(6,6,18,18); line(6,18,18,6) }
            "check", "checkOn" -> {
                drawRoundRect(3f,3f,21f,21f,4f,4f,p)
                if (name == "checkOn") line(7,12,11,16,17,9)
            }
            else -> Unit
        }
    }
}
