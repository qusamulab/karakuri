package io.github.qusamulab.karakuri.playground

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.widget.*
import io.github.qusamulab.karakuri.*

class OrchardActivity : Activity() {
    private val bank = ValueBank()
    private val session = DebugSession(bank)
    private var apples by bank.int("apples", "Apples", 12, 0, 100000)
    private var trees by bank.int("trees", "Trees", 2, 1, 1000)
    private var sunny by bank.boolean("sunny", "Sun bonus", true)
    private var farmer by bank.string("farmer", "Farmer", "Ari", 32)

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val box=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            gravity=Gravity.CENTER
            setBackgroundColor(Color.rgb(14,38,35))
            val pad=(resources.displayMetrics.density*22).toInt()
            setPadding(pad,pad,pad,pad)
        }
        fun label(title:String,size:Float)=TextView(this).apply {
            text=title; textSize=size;gravity=Gravity.CENTER;setPadding(0,15,0,15)
            setTextColor(Color.rgb(181,249,202));box.addView(this)
        }
        fun key(title:String,run:()->Unit)=Button(this).apply {
            text=title;isAllCaps=false;setOnClickListener {run()};box.addView(this,-1,-2)
        }
        label("Orchard",29f)
        val hud=label("",19f)
        fun draw(){hud.text=getString(R.string.summary,farmer,trees,apples,if(sunny)"☀" else "")}
        bank.observe {draw()}
        draw()
        key("Harvest"){ apples=(apples+trees*(if(sunny) 2 else 1)).coerceAtMost(100000) }
        key("Plant a tree  ·  10 apples"){ if(apples>=10 && trees<1000) bank.update {trees++;apples-=10} }
        if(applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            val status=label("Game link is off",16f)
            key("Allow read only"){GameLink.allow(this,session,false);status.setText(R.string.access_read)}
            key("Allow edits"){GameLink.allow(this,session,true);status.setText(R.string.access_write)}
            key("Revoke access"){GameLink.revoke();status.setText(R.string.access_off)}
            key("Return to karakuri"){
                packageManager.getLaunchIntentForPackage("io.github.qusamulab.karakuri")?.let {
                    it.addFlags(android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                    startActivity(it)
                }
            }
        }
        setContentView(ScrollView(this).apply {isFillViewport=true;addView(box)})
    }
    override fun onDestroy() {
        GameLink.revoke()
        session.close()
        super.onDestroy()
    }
}
