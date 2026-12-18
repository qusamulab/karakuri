# karakuri

[![Android CI](https://github.com/qusamulab/karakuri/actions/workflows/ci.yml/badge.svg)](https://github.com/qusamulab/karakuri/actions/workflows/ci.yml)

An Android debugging toolkit for games you develop. Inspect registered values, plot changes, run JavaScript and replay actions in a debug build. The included RPG runs inside the studio. Orchard is a separate Android game that demonstrates opt-in attachment.

![Search, monitor, JavaScript widgets and a live connection to Orchard](docs/karakuri.png)

## Try the Android apps

Download the **karakuri** artifact from a successful [CI run](https://github.com/qusamulab/karakuri/actions/workflows/ci.yml) or build both debug APKs locally. Install both from the same build so their signing certificates match. Android 8.0 or later is required. JavaScript also needs a compatible Android System WebView 104 or later.

1. Launch **karakuri**. Enter `120` in Search. Gold and Slime HP match.
2. Tap **Mine +10**, replace the query with `increased`, then tap **Refine**. Only Gold remains.
3. Star Gold to watch it. Tap its name to change the value, category, favorite or threshold. Tap the snowflake to freeze it. Use **↶** for undo and redo.
4. In **Scripts**, tap **Run** to review the default script. Apply the changes and try **Attack**. The player keeps 100 HP.
5. In **Settings → Connect game**, open Orchard. Choose **Allow read only** or **Allow edits** in Orchard, return to karakuri and tap **Connect**. With editing enabled, tap Apples to edit or freeze it. **Revoke access** in Orchard stops further access.

Game links require two debuggable APKs signed by the same certificate, a declared service and explicit permission from the running game. The connection sheet shows only fields exposed by the game. It supports filtering, reading, editing and freezing. The main studio tabs, JavaScript, traces and game controls operate on the embedded game. There is no root, process scanning, global overlay or network service.

## Studio

| Tab | What to try |
| --- | --- |
| Search | Use `value~100:5` for 100 ± 5, `name~^hp OR category:Combat` for RE2 patterns and categories, or `changes>=2 AND type=INT` for changes in the last 60 seconds. AND binds first. Double quotes protect spaces and operators. Use ☰ for examples, saved searches and recent queries. |
| Monitor | Star several fields. Tap a legend label to isolate a series, switch to relative scales, set a new comparison baseline or scrub the recording. The latest 4,096 samples are kept in memory. Threshold crossings trigger a toast, a banner and an event. Presets store watched values and freeze flags. |
| Scripts | Open templates, save named files, import or export JS and insert API or field suggestions. The editor highlights tokens and source lines when the engine reports a location. The console shows timing and results. Choose a timer, action or change trigger. Automatic writes require opting in. Editing or leaving the app disarms triggers. |
| Game | Pause, queue an action and step one 60 Hz tick. Enable `autoMine` to see time scaling. Set the seed for Loot. Save named states or record and replay up to 512 game actions from a saved baseline. FPS counts UI frames, CPU uses a single-core scale and memory shows the Java heap. Filter events in Logs. |
| Settings | Switch between English and Japanese, dark, light and AMOLED themes. Adjust opacity, move tabs, choose quick actions and run registered plugins. Back up preferences, watch selections, categories, alerts and saved queries. Scripts and game state stay separate. |

Use **↗** to float the panel and drag its header. **⌄** collapses it to a movable mini monitor. Wide screens use two panes. All overlays stay inside the host Activity.

## JavaScript

```js
const hp = game.get("hp");
ui.text(game.event);
ui.meter("Health", hp, 100);
ui.button("Refill", "hp", 100);
console.log(game.history("hp"));
```

Each run gets a fresh AndroidX isolate and a snapshot. Manual edits and widget buttons go through a native preview with type, bounds and stale-state checks. Scripts are synchronous with a three-second execution limit. `LONG` values beyond the safe integer range use BigInt. History includes up to 48 recent readings per watched ID. See [type definitions](integrations/typescript/karakuri.d.ts) and [examples](examples).

## PC trace viewer

Open [index.html](integrations/dashboard/index.html) locally in a modern browser. Drop a JSON or CSV export from Monitor. Inspect the graph, filter fields, scrub or play at different speeds. JSON preserves exact text. Numeric plots on the PC use JavaScript numbers. The dashboard works offline with exported recordings.

![Desktop viewer with three series and a playback cursor](docs/watch.png)

## Build and integrate

Use JDK 17, Android SDK platform 37.0, build tools 37.0.0 and Node.js 22. Use the included Gradle wrapper.

```sh
./gradlew :app:assembleDebug :playground:assembleDebug :scope:assembleRelease :studio:assembleRelease
./gradlew :scope:createDebugUnitTestCoverageReport :studio:createDebugUnitTestCoverageReport :app:lintDebug :playground:lintDebug :scope:lintDebug :studio:lintDebug
node --test tests/*.test.mjs
python3 tools/reports.py
```

The APKs are under each application module’s `build/outputs/apk/debug`. Library AARs are under `build/outputs/aar`. The report script writes `build/reference/api.md` from the compiled JVM signatures and TypeScript declarations. CI uploads artifacts and reports for main, pull requests and manual runs. Only a successful push of a `v*` tag creates a GitHub Release. Debug signing keys can differ between CI runs.

See the [integration guide](docs/integration.md) for Kotlin, Java, Unity, Godot, Unreal Engine and the plugin API.
