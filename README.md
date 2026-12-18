# karakuri

Find and edit live values in your own Android game. The Kotlin inspector runs inside a debuggable Activity and works with variables you register. Use the included pixel RPG to try searches, freezes and JavaScript before integrating the library.

![Searching for gold, running JavaScript, reviewing the proposed edits and taking a hit with HP frozen](docs/karakuri.png)

## Try it in the demo

1. Start the **debug** build. Gold and Slime HP both start at 120.
2. Tap **Search** with the prefilled value, then tap **Mine +10**. Gold changes to 130.
3. Switch **Exact** to **Increased** and tap **Refine**. Gold is the only match.
4. Tap the row to edit it. Tap the star to watch it or the snowflake to freeze it. Try mining again.
5. Open **Scripts**, then **Run**. Check the console and proposed edits. Tap **Apply** and then **Attack**. Player HP stays at 100 while the slime takes damage.
6. Open **History** to undo the script as a single edit.

The header chevron minimizes the inspector to a draggable button. In landscape, the game and inspector sit side by side.

## Watch trends and reuse a game state

![Watch charts, a detailed HP trace and a saved preset preview](docs/watch.png)

Star a value in **Search** and open **Watch**. Each chart starts at the current reading and retains up to 48 readings. Tap the line to see the full sequence and its low and high values. The horizontal axis counts changes. Time spent at the same value adds no extra points. The number under a watched value shows the change since its last reading.

To reproduce a scenario, star the fields that matter. Use **Watch → Presets → Save current watchlist** and give the preset a name. After a restart, open that preset, review the differences and tap **Apply preset**. Only the captured values and freeze settings are restored. The current watchlist stays intact. A missing ID, changed type or invalid value cancels the entire restore. Use **History → Undo** to reverse it.

## Search and edit

| Task | How it works |
| --- | --- |
| Search by label or ID | Choose Name and type part of a label or ID. Matching ignores case. Try `hp` to find both health values, then refine by Decreased after combat. |
| Search a known value | Choose Exact, Above, Below or Range. Range includes both endpoints. Limit the search to INT, LONG, FLOAT or DOUBLE if needed. |
| Search an unknown value | Select Snapshot and tap Search. Play a turn, then refine by Increased, Decreased, Changed, Unchanged or Delta. Delta is the current value minus the previous value. |
| Revisit a search | Back restores the previous set of candidates. Clear starts over. Up to 32 search frames are kept. |
| Edit multiple values | Tap Select, choose rows and tap Edit. Leave the number blank to change only their freeze state. An invalid entry cancels the entire batch. |
| Undo or redo | History holds up to 100 edits. A conflicting game update prevents an undo or redo from overwriting the changed value. |

The watchlist, presets, script draft and named scripts are stored locally. Watch readings, search frames, active freezes and edit history belong to the current session. Presets are only applied on request. Starting a new demo process resets the game state.

## JavaScript

The editor supports synchronous JavaScript in an AndroidX JavaScript sandbox. Open **API** to see the registered IDs and insert one at the cursor. **Save** can store a named script or export a UTF-8 file. **Open** can import a file, load a saved script or restore the example. Imported code runs only when you tap **Run**.

```js
const before = game.get("gold");
game.add("gold", 500);
game.set("hp", 100);
game.freeze("hp");
console.log("Gold", before, "→", game.get("gold"));
```

| Function | Result |
| --- | --- |
| `game.ids()` | All registered IDs |
| `game.watched()` | IDs currently starred, in registration order |
| `game.history(id)` | A copy of up to 48 readings, oldest first. An unwatched field returns an empty array. |
| `game.info(id)` | ID, label, type, value and freeze state. The minimum and maximum are strings. |
| `game.get(id)` | Current value in this run |
| `game.set(id, n)`, `game.add(id, n)` | Proposed replacement or increment |
| `game.freeze(id, on = true)` | Proposed freeze state. Pass `false` to release it. |
| `game.find(n)` | IDs whose values strictly equal the argument |
| `console.log(...args)` | Text shown in the result dialog |

A run reads a snapshot. Subsequent reads see edits made earlier in the same script. The app validates the returned IDs, types and ranges before showing the preview. Only **Apply** commits the changes. If the game state changed during the run, run the script again. LONG values outside the safe integer range use BigInt, for example `9007199254740993n`.

Each run gets a fresh isolate with a three-second evaluation limit. Scripts are limited to 24,000 UTF-16 code units and the console displays up to 4,096. The app exposes no Android objects to JavaScript. It requests no network, global overlay or broad storage permissions. File access uses the system document picker.

Try [reading the watch charts](examples/watch.js), [inspecting the game](examples/inspect.js), [healing with a potion](examples/heal.js), [boosting gold and HP](examples/boost.js) or [releasing freezes](examples/unfreeze.js).

## Build

Use JDK 17, Android SDK 36 and the included Gradle wrapper. Open this folder in Android Studio or run the commands below. The first build needs Google Maven and Maven Central unless the dependencies are already cached.

```sh
./gradlew :app:assembleDebug :scope:assembleRelease
./gradlew :scope:testDebugUnitTest :app:lintDebug :scope:lintDebug
```

- Demo APK — `app/build/outputs/apk/debug/app-debug.apk`
- Library — `scope/build/outputs/aar/scope-release.aar`
- Android 8.0 (API 26) or newer. JavaScript needs a compatible Android System WebView 104 or newer.

## Run the JavaScript tests

With Node.js 20 or newer, run `node --test tests/*.test.mjs` to test the same runtime file that ships in the Android library. No npm installation is required. The tests use fixed data and the bundled examples. The Android app runs scripts in the device sandbox.

## Integrate with your game

See [the integration guide](docs/integration.md) and the [demo Activity](app/src/main/java/io/github/qusamulab/karakuri/demo/MainActivity.kt). The panel only sees properties registered in the same app. It cannot inspect other installed apps. The panel is disabled in non-debuggable builds.
