# Integrate karakuri

## Choose the host

Use `:scope` for the field registry, game link, classic Views panel or JavaScript execution. Use `:studio` for the Compose inspector, which depends on `:scope`. The demo `:app` hosts Studio. The independent `:playground` module shows a connected game.

For Android Gradle projects, include the modules in settings and use `implementation(project(":studio"))` or `debugImplementation(project(":scope"))`. Keep debug-only references in a debug source set. For a separate AAR dependency, add the following to the Android game’s Gradle dependencies.

```kotlin
debugImplementation(files("libs/karakuri.aar"))
debugImplementation("org.jetbrains.kotlin:kotlin-stdlib:2.4.10")
debugImplementation("androidx.javascriptengine:javascriptengine:1.1.1")
debugImplementation("com.google.re2j:re2j:1.8")
```

Use AndroidX, Google Maven and Maven Central. AAR files do not include transitive dependencies. For the standalone Studio AAR also include `karakuri-studio.aar` and the AndroidX, Compose and coroutine dependencies from [studio/build.gradle](../studio/build.gradle). Use JDK 17 and min SDK 26.

## Embedded studio and plugins

Declare values once and keep access on the creating thread. Use the Android main thread for UI, scripting and game links. Store only values intended for the debugger.

```kotlin
class TrainingGame : GameHost {
    override val bank = ValueBank()
    override val commands = listOf("Collect")
    var gold by bank.int("gold", "Gold", 120, 0, 99999)
    var ready by bank.boolean("ready", "Ready", true)
    var player by bank.string("player", "Player", "Ari", 32)

    init { bank.category("Player", "gold", "ready", "player") }

    override fun dispatch(index: Int): String {
        bank.update { if (ready && gold < 99999) gold++ }
        return gold.toString()
    }
}

class GoldReport : StudioPlugin {
    override val title = "Gold report"
    override fun action(api: DebugSession) =
        api.readings().first { it.id == "gold" }.value
}
```

Use `viewModels` with a factory on a `ComponentActivity` to retain `StudioModel(application, TrainingGame(), listOf(GoldReport()))`. Pass the model and an unparented game View to `installStudio(model, gameView)`. See [MainActivity](../app/src/main/java/io/github/qusamulab/karakuri/demo/MainActivity.kt). The model owns the game. Keep Activity and View references outside it. Remove observers when a View detaches. Dispatch UI actions through `model.command(index)` to participate in pause and replay. Use `tick(frame)` for simulation and register every value needed to reproduce a scenario.

Plugins are compiled into the host. Settings lists their actions. Implement `onEvent(name, fields)` to receive field changes and actions, optionally returning a message for the event log. The classic numeric inspector remains available via `Karakuri.wrap(activity, content, bank)`.

## Attach a separate Android game

1. Include `:scope` or the core AAR in the game’s debug variant. Merge the [debug manifest](../playground/src/debug/AndroidManifest.xml) into that variant. Preserve the exported service, signature permission and package query. Keep the service out of release variants.
2. Build the inspector and the game with the same trusted debug signing key. Keep the inspector package `io.github.qusamulab.karakuri` and its [signature permission](../app/src/debug/AndroidManifest.xml). A downloaded inspector cannot attach to a locally built game with a different signature.
3. Make a `DebugSession(bank)`. Wire explicit buttons to `GameLink.allow(context, session, false)` for reading, `GameLink.allow(context, session, true)` for editing and `GameLink.revoke()` to stop access. Revoke and close the session at shutdown. See [Orchard](../playground/src/main/java/io/github/qusamulab/karakuri/playground/OrchardActivity.kt) and [the Java example](../integrations/java/PlayerDebug.java).
4. Use Settings → Connect game. The inspector requests a snapshot every 500 ms. Writes recheck permission, the prior value and freeze state. A link exposes up to 512 fields and less than 64,000 combined characters across names, IDs and values. Consent is process-local. Closing a link stops communication. Already committed values and freezes remain game state.

## Engine adapters

These are source integrations. Include the core Android dependencies, service manifest and matching debug signature described above in the engine’s Android Gradle export. Disable shrinking in that debug variant or add `-keep class io.github.qusamulab.karakuri.EngineBridge { public *; }`. Use one bridge per game. Register fields once. Sync returns immediately and exchanges updates with Android's UI thread asynchronously. Assign the return value back on each poll. An edit takes priority over queued game values. Check the error method after registration. A failed bridge revokes access.

Values use invariant text. Kinds are `INT`, `LONG`, `FLOAT`, `DOUBLE`, `BOOLEAN` and `STRING`. Connect permission methods only to deliberate debug UI actions. Apply game-specific bounds when consuming values.

### Unity

Add [the local package](../integrations/unity/package.json) with Package Manager. Add `KarakuriLink` to the active scene, assign it to a component and use an Android Development Build. Bind buttons to `AllowReadOnly`, `AllowEdits` and `Revoke`.

```csharp
public Qusamulab.Karakuri.KarakuriLink link;
public int coins = 10;
void Start() => link.Register("coins", "Coins", "INT", "10");
void Update() => coins = link.SyncInt("coins", coins);
```

### Godot

Copy [addons/karakuri](../integrations/godot/addons/karakuri) under the project's `addons` folder and enable the editor plugin. Use a Godot 4.4+ Android Gradle debug export. The plugin installs the `Karakuri` autoload. Call `Karakuri.allow(false)`, `Karakuri.allow(true)` or `Karakuri.revoke()` from your controls.

```gdscript
var coins := 10
func _ready():
    Karakuri.register_field("coins", "Coins", "INT", str(coins))

func _process(_delta):
    coins = Karakuri.sync("coins", str(coins)).to_int()
```

### Unreal Engine

Copy [Karakuri](../integrations/unreal/Karakuri) into `Plugins` in a UE5 C++ project. Enable the plugin, rebuild the project and configure the Android debug export. In Blueprints, get the Karakuri game instance subsystem. Call **Register Field** at BeginPlay and feed **Sync Field** the current value on a timer. Assign its returned string after converting to your type. Expose **Allow Game Link**, **Revoke Game Link** and **Last Link Error** on your debug screen. The JNI path is excluded in Shipping builds.

### Validation

The Android sample exercises the same service used by these adapters. The Java example is compiled against the release AAR in CI. The engine adapters require Android export checks in each target engine. The offline [dashboard](../integrations/dashboard/index.html) accepts the app's `karakuri.trace.v1` JSON and `time_ms,id,value` CSV. The [TypeScript declarations](../integrations/typescript/karakuri.d.ts) describe the sandbox globals.
