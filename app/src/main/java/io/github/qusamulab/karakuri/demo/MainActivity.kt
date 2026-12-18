package io.github.qusamulab.karakuri.demo

import android.app.Activity
import android.graphics.*
import android.graphics.drawable.*
import android.content.res.ColorStateList
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import io.github.qusamulab.karakuri.*
import io.github.qusamulab.karakuri.studio.*
import androidx.activity.ComponentActivity
import androidx.activity.viewModels
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlin.math.*

class MainActivity : ComponentActivity() {
    private val model: StudioModel by viewModels {
        viewModelFactory {
            initializer { StudioModel(application, Stats(), listOf(CombatReport())) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false)
        installStudio(model, Arena(this, model.game as Stats, model))
    }
}

private class CombatReport : StudioPlugin {
    override val title = "Combat report"
    override fun action(api: DebugSession) = api.readings().filter { it.category=="Combat" }
        .joinToString("  ·  ") { "${it.name} ${it.value}" }
    override fun onEvent(name: String, fields: List<Reading>): String? =
        if (name == "action:Attack" && fields.any { it.id == "enemyHp" && it.value=="0" }) "Enemy defeated" else null
}

internal class Stats : GameHost {
    override val bank = ValueBank()
    override val commands = listOf("Mine","Attack","Heal","Loot")
    var gameTime = 0L
    override fun tick(frame: Long) {
        gameTime = frame*1000/60
        if (autoMine && frame%60L == 0L) gold=(gold+mining).coerceAtMost(99999999)
    }
    var gold by bank.int("gold","Gold",120,0,99999999)
    var hp by bank.int("hp","Player HP",85,0,100)
    var potions by bank.int("potion","Potions",3,0,9999)
    var enemy by bank.int("enemyHp","Slime HP",120,0,120)
    var power by bank.int("power","Attack power",25,1,9999)
    var damage by bank.int("damage","Damage taken",8,0,100)
    var heal by bank.int("heal","Healing",30,1,100)
    var bounty by bank.int("bounty","Gold reward",50,0,99999)
    var combo by bank.float("mult","Attack scale",1.0f,0.1f,10f)
    var ore by bank.double("ore","Mining scale",1.0,0.1,100.0)
    var score by bank.long("score","Total score",0L,0,999999999999L)
    var stage by bank.int("stage","Stage",1,1,9999)

    var autoMine by bank.boolean("autoMine","Auto mine",false)
    var player by bank.string("player","Player name","Ari",32)
    var seed by bank.long("seed","Loot seed",42L,0,2147483647)
    init {
        bank.category("Player","player","gold","hp","potion","score")
        bank.category("Combat","enemyHp","power","damage","heal","bounty","mult")
        bank.category("World","ore","seed","stage","autoMine")
    }
    val mining get() = (10*ore).roundToInt()
    override fun dispatch(index: Int): String {
        val beforeGold=gold
        val beforeHp=hp
        val beforeEnemy=enemy
        var note=""
        bank.update {
            when (index) {
                3 -> {
                    seed = (1664525L * seed + 1013904223L) % 2147483648L
                    gold = (gold + (seed % 50).toInt() + 1).coerceAtMost(99999999)
                    note = "$player  +${gold-beforeGold} G"
                }
                0 -> {
                    gold=(gold+mining).coerceAtMost(99999999)
                    note=if(gold==beforeGold) "Gold is frozen or full" else "+${gold-beforeGold} G"
                }
                1 -> when {
                    hp==0 -> note="Heal before attacking"
                    enemy==0 -> {
                        enemy=120
                        if (enemy>0) {
                            stage=(stage+1).coerceAtMost(9999)
                            note="STAGE $stage"
                        } else note="Slime HP is frozen"
                    }
                    else -> {
                        enemy=(enemy-max(1,(power*combo).roundToInt())).coerceAtLeast(0)
                        val dealt=beforeEnemy-enemy
                        score=(score+dealt).coerceAtMost(999999999999L)
                        if (enemy==0) {
                            gold=(gold+bounty).coerceAtMost(99999999)
                            note="Victory!  +${gold-beforeGold} G"
                        } else {
                            hp=(hp-damage).coerceAtLeast(0)
                            note="Slime −$dealt   HP −${beforeHp-hp}"
                        }
                    }
                }
                2 -> when {
                    hp>=100 -> note="HP is full"
                    potions==0 -> {
                        if (gold>=20) {
                            potions=1
                            if (potions>0) {
                                gold-=20
                                note="Bought a potion"
                            } else note="Potions are frozen"
                        } else note="You need 20 gold"
                    }
                    else -> {
                        hp=(hp+heal).coerceAtMost(100)
                        if (hp>beforeHp) {
                            potions--
                            note="HP +${hp-beforeHp}"
                        } else note="HP is frozen"
                    }
                }
            }
        }
        return note
    }
}

private class Arena(a: Activity, private val stats: Stats, private val model: StudioModel) : LinearLayout(a) {
    private val scene=BattleScene(a,stats)
    private val density=resources.displayMetrics.density
    private fun dp(v:Int)=(density*v).roundToInt()
    private val keys=mutableListOf<TextView>()
    init {
        orientation=VERTICAL
        setBackgroundColor(0xff12192b.toInt())
        addView(scene,LayoutParams(-1,0,1f))
        val actions=LinearLayout(a).apply { setPadding(dp(12),dp(6),dp(12),dp(10)) }
        addView(actions,LayoutParams(-1,dp(62)))
        for(i in 0..2) {
            val color=intArrayOf(0xffffdc85.toInt(),0xffd4ddff.toInt(),0xffffaec3.toInt())[i]
            val key=TextView(a).apply {
                gravity=Gravity.CENTER
                isSingleLine=true
                typeface=Typeface.create("sans-serif-medium", Typeface.NORMAL)
                textSize=15f
                setTextColor(color)
                setAutoSizeTextTypeUniformWithConfiguration(11,15,1,TypedValue.COMPLEX_UNIT_SP)
                setPadding(dp(5),0,dp(5),0)
                val bg=GradientDrawable().apply {
                    cornerRadius=dp(10).toFloat()
                    setColor(intArrayOf(0xff3a3131.toInt(),0xff27314d.toInt(),0xff38283f.toInt())[i])
                    setStroke(dp(1),Color.argb(60,Color.red(color),Color.green(color),Color.blue(color)))
                }
                background=RippleDrawable(ColorStateList.valueOf(0x38ffffff),bg,null)
                setOnClickListener { model.command(i) }
            }
            keys+=key
            actions.addView(key,LayoutParams(0,-1,1f).apply { if (i>0) leftMargin=dp(8) })
        }
    }
    private var unsubscribe: (() -> Unit)? = null
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        model.feedback = scene::feedback
        unsubscribe=stats.bank.observe { redraw() }
        redraw()
    }
    override fun onDetachedFromWindow() {
        unsubscribe?.invoke()
        model.feedback=null
        super.onDetachedFromWindow()
    }
    private fun redraw() {
        keys[0].text=context.getString(R.string.mine_action, stats.mining)
        keys[1].text=if(stats.enemy==0) "Next stage" else "Attack"
        keys[2].text=if(stats.potions==0) "Buy · 20 G" else "Heal"
        scene.contentDescription="Gold ${stats.gold}, HP ${stats.hp}, Potions ${stats.potions}, Slime HP ${stats.enemy}"
        scene.invalidate()
    }
}

private class BattleScene(a: Activity, private val stats:Stats) : View(a) {
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
        isFilterBitmap=false
    }
    private val bounds=RectF()
    private val pixels=Paint().apply { isFilterBitmap=false }
    private val valley=BitmapFactory.decodeResource(resources,R.drawable.valley)
    private val knight=BitmapFactory.decodeResource(resources,R.drawable.knight)
    private val slime=BitmapFactory.decodeResource(resources,R.drawable.slime)
    private val symbols=listOf(R.drawable.coin,R.drawable.heart,R.drawable.bottle).map { BitmapFactory.decodeResource(resources,it) }
    private val dp=resources.displayMetrics.density
    private var actionAt=-5000L
    private var message=""
    private var action=0
    fun feedback(text:String,n:Int) {
        actionAt=stats.gameTime; message=text; action=n
        invalidate()
    }
    override fun onDraw(canvas: Canvas) = with(canvas) {
        if (width<=0 || height<=0) return@with
        val w=width.toFloat()
        val h=height.toFloat()
        val scale=max(w/288f,min(h/174f,w/245f))
        val top=(h-174*scale)*.55f
        val x=(w-288*scale)*.5f
        val ground=top+138*scale
        drawColor(0xff191f49.toInt())
        paint.color=0xff131933.toInt()
        drawRect(0f,ground,w,h,paint)
        bounds.set(x,top,x+288*scale,top+174*scale)
        drawBitmap(valley,null,bounds,pixels)
        val elapsed=stats.gameTime-actionAt
        val strike=if (elapsed in 0..340) sin(elapsed/340.0*Math.PI).toFloat() else 0f
        fun sprite(bitmap:Bitmap,cx:Float,base:Float,m:Float) {
            val dx=bitmap.width*m/2
            paint.color=0x66141938
            drawOval(cx-dx*.95f,ground-2*scale,cx+dx*.95f,ground+2*scale,paint)
            bounds.set(cx-dx,base-bitmap.height*m,cx+dx,base)
            drawBitmap(bitmap,null,bounds,pixels)
        }
        val heroX=w*.265f + (if (action==1) strike*w*.28f else 0f)
        sprite(knight,heroX,ground-strike*scale*7,scale*1.75f)
        val ex=w*.745f
        if(stats.enemy>0) {
            sprite(slime,ex+(if(action==1) strike*scale*6 else 0f),ground,scale*1.74f)
            val ey=ground-scale*36f
            paint.color=0xcd161831.toInt()
            drawRoundRect(ex-22*scale,ey-2*scale,ex+22*scale,ey+2*scale,scale,scale,paint)
            paint.color=0xffff7189.toInt()
            drawRect(ex-21*scale,ey-scale,ex-21*scale+42*scale*stats.enemy/120f,ey+scale,paint)
        }
        val margin=dp*12
        val barWidth=(w-2*margin-dp*12)/3f
        val fs=min(15*dp,w/25f)
        val cellH=dp*37
        val hudTop=dp*10
        paint.textAlign=Paint.Align.CENTER
        val values=listOf(stats.gold.toString(),"${stats.hp}/100",stats.potions.toString())
        for (i in 0..2) {
            val left=margin+i*(barWidth+dp*6)
            paint.color=0xcc0c1020.toInt()
            drawRoundRect(left,hudTop,left+barWidth,hudTop+cellH,dp*9,dp*9,paint)
            paint.textSize=fs
            val icon=fs*1.24f
            val text=values[i]
            val room=barWidth-icon-16*dp
            if(paint.measureText(text)>room) paint.textSize*=room/paint.measureText(text)
            val center=hudTop+cellH/2
            val edge=left+(barWidth-paint.measureText(text)-icon-6*dp)*.5f
            bounds.set(edge,center-icon*.5f,edge+icon,center+icon*.5f)
            drawBitmap(symbols[i],null,bounds,pixels)
            paint.color=Color.WHITE
            drawText(text,edge+icon+dp*6+paint.measureText(text)/2,center-(paint.ascent()+paint.descent())*.5f,paint)
        }
        if(elapsed in 0..1400) {
            paint.textSize=14f*dp
            val y=(h*.405f).coerceAtLeast(70*dp)
            val dx=paint.measureText(message)/2+dp*12
            paint.color=0xe0131832.toInt()
            drawRoundRect(w/2-dx,y-16*dp,w/2+dx,y+16*dp,8*dp,8*dp,paint)
            paint.color=Color.WHITE
            drawText(message,w/2,y+5*dp,paint)
            postInvalidateOnAnimation()
        } else if(top>90*dp) {
            paint.color=0xffd4ddff.toInt()
            paint.textSize=18*dp
            drawText("STAGE ${stats.stage}     ·     SCORE ${stats.score}",w/2,top*.72f,paint)
        }
    }
}
