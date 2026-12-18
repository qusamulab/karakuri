# Add karakuri to a Kotlin game

The `:scope` Android library contains the inspector, value model and JavaScript runner. The demo is independent of the library.

## 1. Add the module

Copy the `scope` directory into your project and include `:scope` in your Gradle settings. Add the module dependency to the app. The example uses Android Gradle Plugin 9.3.2 with built-in Kotlin support.

```kotlin
dependencies {
    implementation(project(":scope"))
}
```

For a standalone AAR, put the library in `app/libs/karakuri.aar` and use these dependencies instead. A local AAR does not include its Maven dependencies.

```kotlin
dependencies {
    implementation(files("libs/karakuri.aar"))
    implementation("androidx.javascriptengine:javascriptengine:1.1.1")
}
```

## 2. Register the values you want to inspect

```kotlin
import io.github.qusamulab.karakuri.ValueBank

class Player {
    val bank = ValueBank()
    var gold by bank.int("gold", "Gold", 120, 0, 99_999_999)
    var hp by bank.int("hp", "Player HP", 85, 0, 100)
    var multiplier by bank.float("mult", "Multiplier", 1f, 0.1f, 10f)

    fun reward() = bank.update {
        gold = (gold + 10).coerceAtMost(99_999_999)
        hp = (hp + 5).coerceAtMost(100)
    }
}
```

Create and access the bank on the UI thread. Register stable, unique IDs before mounting the panel. Each delegate is the source of truth for its property. Frozen properties ignore normal writes until released. Writes outside the declared range throw an exception, so clamp gameplay calculations where appropriate. Use `bank.update { ... }` to combine notifications from related updates.

## 3. Mount the inspector

This minimal Activity displays the same values as the inspector and updates when a script commits a change.

```kotlin
import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.TextView
import io.github.qusamulab.karakuri.Karakuri
import io.github.qusamulab.karakuri.ScriptFiles

class DemoActivity : Activity() {
    private val player = Player()
    private val files = ScriptFiles(this)
    private var unsubscribe: (() -> Unit)? = null

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val game = TextView(this)
        fun render() {
            game.text = "Gold ${player.gold}   HP ${player.hp}"
        }
        game.setOnClickListener { player.reward() }
        unsubscribe = player.bank.observe { render() }
        render()
        setContentView(Karakuri.wrap(this, game, player.bank, files = files))
    }

    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        if (!files.onActivityResult(request, result, data)) {
            super.onActivityResult(request, result, data)
        }
    }

    override fun onDestroy() {
        unsubscribe?.invoke()
        super.onDestroy()
    }
}
```

Pass a content view that has no parent. Keep system bar and keyboard insets on the surrounding container, as in the bundled demo. The file adapter is optional. Omit it and the Activity result forwarding if scripts only need in-app storage. The adapter uses request code 19428 by default. Pass another code to the constructor if your Activity already uses it.

## 4. Identify saved state

Watch subscriptions and presets use stable field IDs. Each preset includes the numeric type, the exact value as text and the freeze flag. The panel validates every entry against the current game before offering a restore. Use a unique `storage` argument on `Karakuri.wrap` when two game modes have different meanings for the same IDs.

A call to `bank.update` records at most one final reading per watched field. Charts keep 48 readings per watched field in memory and stop recording after the inspector detaches. Removing a star clears that trace. A script sees the history captured at the start of its run.

## 5. Choose the build boundary

`Karakuri.wrap` returns the original view when the host is not debuggable. The dependency still ships if added with `implementation`. To exclude it entirely from a production APK, move the integration and registered model into your debug source set, provide the production model separately, and use `debugImplementation`.

Only register values meant for testing. JavaScript can read every property in its bank. The inspector runs inside the Activity, with no root access or global window permissions.
