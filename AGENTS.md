# AGENTS.md — HiraKataQuest

Android practice for reading and writing hiragana and katakana. Home opens the Library for the chosen track. Writing offers free tracing and memory quizzes with automatic scores. Reading offers flashcards and quizzes in either direction. The session scheduler was retired in July 2026. Preserve its dormant Room tables during migrations.

The single Kotlin module uses Compose Material 3, MVVM, Room via KSP and manual DI. The package is `com.hive.hiragana`. See [Architecture](docs/ARCHITECTURE.md) and [Data](docs/DATA.md) for the current flow and historical design notes.

## Build & run

### Path A — Android Studio (any machine)
Open the project root in Android Studio Koala or newer. Gradle sync provisions Gradle 8.7 from `gradle/wrapper/gradle-wrapper.properties`. Run the `app` configuration.

### Path B — CLI on the owner's Windows PC (verified 2026-12-25)
Installed per user, without Android Studio, and not on PATH:

| Tool | Location |
|---|---|
| JDK 17 (portable Temurin) | `$HOME\.jdks\jdk-17*` |
| Android SDK (platform 34, build-tools 34.0.0, emulator, Android 16 Google Play image) | `$HOME\AppData\Local\Android\Sdk` |
| Gradle 8.7 | `$HOME\.gradle-dist\gradle-8.7\bin\gradle.bat` |
| Virtual-phone scripts | `$HOME\AndroidPhones\` (`phone.ps1`, `ui.sh`) |

Build, from the root of your checkout or lane (PowerShell):
```powershell
$env:JAVA_HOME = (Get-ChildItem "$HOME\.jdks" -Directory -Filter 'jdk-17*')[0].FullName
$env:ANDROID_HOME = "$HOME\AppData\Local\Android\Sdk"
& "$HOME\.gradle-dist\gradle-8.7\bin\gradle.bat" assembleDebug --console=plain
```
A first build in a new lane takes about 5 minutes. The APK lands at `app/build/outputs/apk/debug/app-debug.apk`. Unit tests: the same command with `testDebugUnitTest`.

Notes:
- **No Gradle wrapper JAR / `gradlew` scripts are committed** — only `gradle-wrapper.properties`. On other machines run `gradle wrapper --gradle-version 8.7` once, or use a standalone Gradle 8.7 as above.
- `local.properties` is gitignored and not needed here: `ANDROID_HOME` is enough.

### Run it on a virtual phone (no real device needed)

| Phone | `-Phone` | `ui.sh` name | adb serial | Layout size |
|---|---|---|---|---|
| Pixel 7 | `Pixel_7` | `pixel` | `emulator-5554` | 411 × 914 dp |
| Galaxy S26 Ultra | `Galaxy_S26_Ultra` | `s26` | `emulator-5556` | 384 × 832 dp |

**Run one phone at a time** (owner's request): both together run the PC out of memory and Android stalls.

```powershell
$phone = 'Pixel_7'; $serial = 'emulator-5554'   # S26 Ultra: 'Galaxy_S26_Ultra' and 'emulator-5556'
$adb = "$HOME\AppData\Local\Android\Sdk\platform-tools\adb.exe"   # adb isn't on PATH
# Start the phone. The window opens at real-life size; the desktop shortcuts do the same.
powershell -NoProfile -ExecutionPolicy Bypass -File "$HOME\AndroidPhones\phone.ps1" -Phone $phone
$giveUp = (Get-Date).AddMinutes(3)
while ((& $adb -s $serial shell getprop sys.boot_completed 2>$null) -ne '1' -and (Get-Date) -lt $giveUp) { Start-Sleep 2 }
& $adb -s $serial install -r app\build\outputs\apk\debug\app-debug.apk
if ($LASTEXITCODE -eq 0) { & $adb -s $serial shell am start -n com.hive.hiragana/.MainActivity }
else { "INSTALL FAILED on ${phone}: it did not start, or it still has the old build. Do not test it." }
```

To click through screens and take screenshots, use `ui.sh` from Git Bash (its header lists every step). Its first argument is `pixel` or `s26`, whichever phone is open:
```bash
bash ~/AndroidPhones/ui.sh pixel tap:Writing wait:2 shot:library texts
bash ~/AndroidPhones/ui.sh pixel "sh:settings put system font_scale 1.3"   # set back to 1.0 afterwards
```

Check UI changes on both phones, in light and dark (Options sheet → Appearance), at font scale 1.0 and 1.3. When you're done with a phone, and always before starting the other one, close it:
```powershell
& $adb -s $serial emu kill
```

- `uiautomator` sees nothing while the loading spinner is up. Right after a phone restarts, loading can take 20+ seconds, so wait and retry.
- "System UI isn't responding" is the phone being short of memory, not the app: `& $adb -s $serial reboot`.
- A black or half-faded screen right after opening a phone is the emulator resuming its saved state badly, not the app (seen twice, 2026-12-25; most resumes are fine). Restart the app, and if it's still wrong, reboot the phone as above.
- The emulator can't show S Pen pressure, palm rejection or Samsung's One UI behavior.

## Project structure

- `app/src/main/java/com/hive/hiragana/` contains `MainActivity`, `HiraganaApplication` and the app layers.
- `presentation/viewmodels/` holds `PracticeViewModel`, `PracticeUiState`, quiz rules and the writing grader. The screens package includes the Library, set editor, quiz summary and flashcards.
- `domain/model/` owns kana units, scripts, words and sets. `domain/scoring/` contains the pure geometry and score combination rules.
- `data/local/` owns Room v8. `practice_history` is authoritative and `score_stats` is refreshed transactionally. `app/schemas/` holds the exported schema history.
- `drawing/` owns raw input, brush paths, sheet layout and guide playback.
- `app/src/main/assets/{hiragana,katakana}/` holds the manifests, character files and vocabulary. Run `python tools/validate_assets.py` after asset changes.
- Run `testDebugUnitTest`, `lintDebug`, `assembleDebug` and `assembleRelease` with the Gradle command above. With a single emulator running, use `connectedDebugAndroidTest -PisolatedSmoke` for Room migrations, rollback, ink and Compose tests. The suffix protects an installed practice database from test writes and uninstall.

## Conventions & architecture rules

- **Manual DI only.** Dependencies live in `AppContainer` (`HiraganaApplication.kt`): lazy Room DB + `AssetCharacterRepository` + `RoomPracticeRepository` + (Phase 3) `RoomLearningRepository` + `RoomVocabularyRepository`, sharing one lazy `HiraganaAssetDataSource`. ViewModels get them via `PracticeViewModel.Factory`. Do not introduce Hilt/Koin.
- **State split.** The ViewModel owns the deck, practice and quiz state. Keep transient ink in `CanvasState`, retained across Activity recreation by `CanvasStateHolder`. Clear on the monotonic `canvasClearKey` and freeze input after submission.
- **Input path.** `TracingCanvas` uses `pointerInteropFilter` -> `StrokeCapture`: raw MotionEvents, batched historical samples, pressure coerced 0..2, single-active-pointer palm rejection, stylus + finger. Don't replace with `detectDragGestures` — pressure and history would be lost.
- **Render order.** Cache the grid and handwritten ghost separately from the active and finished brush ribbons. Preserve every raw point and clip each stroke to its starting cell.
- **JSON parsing:** platform `org.json` on `Dispatchers.IO`. No kotlinx.serialization/Moshi/Gson — don't add one.
- **Dependencies** go through the version catalog `gradle/libs.versions.toml` only.
- **Theming:** Material 3 comes from Compose only; the platform theme is `android:Theme.Material.Light.NoActionBar` (`res/values/themes.xml`). No AppCompat, no Material Components XML themes.
- `StrokeOrderDiagram` is static: parses per-stroke SVG paths with Compose `PathParser`, scales from `viewBox` (default 100), numbered badges at each stroke's first `MoveTo`. Since Phase 2 it is the **fallback** rendering, used only when a character has no `strokeAnimations`.
- **Animation engine** (`drawing/animation/StrokeAnimationEngine.kt`) follows the `CanvasState` pattern: `@Stable`, UI-thread-only snapshot-state holder. Non-suspend controls (`play`/`pause`/`replay`/`setSpeed` 0.25–4×/`setAutoRepeat`/`reset`) only mutate desired state; a single `suspend run()` driver launched from a `LaunchedEffect` owns all suspend work (`Animatable` + LinearEasing clock, epoch-guarded outputs). One engine per character, `remember`ed on the glyph in `AnimatedStrokePreview`; `run()` and the auto-play `play()` need separate `LaunchedEffect`s.
- **`strokeAnimations` is derived data** — generated from `strokes[]` by `tools/generate_stroke_animations.py` (coordinates in the asset’s viewBox space, NOT normalized; per-stroke times in ms, strictly increasing from 0). Never hand-edit it; re-run the generator, which self-validates.
- **Scoring.** Keep geometry pure and timers injectable. Recognition may refine a single-character submission for two seconds. Use the same displayed headline for feedback, retakes and Library mastery.
- **Derived data covers vocabulary too.** `VocabularyWord.requiredCharacters` is never stored in `vocabulary.json` — it's derived from `kana` by `VocabularyWord.fromKana` (the one place the rule lives; parser and tests both call it), the same "one source of truth" discipline as `strokeAnimations`.
- **Room migrations are required from here on.** `exportSchema = true` (Phase 3) with the schema directory committed at `app/schemas/`; any future schema change needs a real `Migration`, additive-only where possible (see `HiraganaDatabase.MIGRATION_1_2` for the rename + new-tables pattern) — no more falling back to a version-1 wipe.
- **Reading and Writing.** Preserve independent script opt-ins, both answer directions and the light, dark and system appearance choices. Keep `adjustResize` for typed answers.

## Gotchas

- `strokeImage` file names are reserved. The PNG files do not exist. The parser can derive `svgPath` by joining the stroke paths.
- Invalid animation data falls back to the static diagram. Keep the validation in `HiraganaAssetDataSource`.
- Legacy `OKAY` grades decode to `GOOD`. Unrecognized sources decode to `FREE`.
- The app is portrait locked. An emulator can inject stylus events but cannot verify physical S Pen pressure or palm rejection.

## AI Hive coordination

Before doing substantial work, read `.aihive/board.md`. Append terse, dated entries to its Activity log (`- [AgentName] YYYY-MM-DD what you did/are doing`). **Never edit the roster block** between `AIHIVE:ROSTER:BEGIN/END` markers.

## Docs index

- `README.md` — user-facing overview, features, quick start.
- `docs/ARCHITECTURE.md` — layers, state ownership, DI graph, data flow.
- `docs/DRAWING.md` — input capture, smoothing, pressure width, render pipeline.
- `docs/DATA.md` — asset JSON schema, repositories, Room schema.
- `docs/PHASE2-DESIGN.md` — Phase 2 contract (strokeAnimations schema, engine API, UI contract) + as-built notes.
- `docs/PHASE3-DESIGN.md` — Phase 3 contract (SRS scheduler, lesson generator, vocabulary unlocking, Room v2 migration, session UI) + as-built amendments.
- `docs/HISTORY.md` — build/session history and Phase 1 vs Phase 2 vs Phase 3 status.
