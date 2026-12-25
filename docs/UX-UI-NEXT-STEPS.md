# UX/UI: what's left to do

Written 2026-12-25. This is the remaining half of the UX/UI improvement plan, updated with the owner's color decisions. It is self-contained, so you don't need the original plan.

## Where things stand

| Phase | Content | Status |
|---|---|---|
| 1 | Things that were cut off, lost or misleading | Done (`d0fc5c1`) |
| 2 | Colors and readable small text | Done (`d90b168`, recolored in `22d1e88`) |
| 3 | Clearer screens | **To do** |
| 4 | Polish | **To do** |

**Before starting Phase 3, ask the owner two things:** whether to go ahead, and whether the current colors are final. They asked to stop after Phase 2 and have not confirmed the last color change.

Still unchecked from Phases 1 and 2: nothing has been run on the Pixel 7 phone itself, only on the S26 Ultra set to the Pixel 7's width. After the recolor, only the opening screen, Library, set builder, quiz setup and tracing screen were looked at again, mostly at normal text size. Look at the flashcards, quiz summaries, sheets, menus and dialogs too.

## Color rules from the owner

These replace every color in the original plan.

- **No cream, beige or brown.** The owner hates the stock "AI-made" look.
- **No large black buttons and no light pink**, including pale tints of the red.
- **The red is `#BC002D`**, the same as the launcher icon. Dark mode uses `#FF4D4D`, because the flag red is too dark to read on black.
- **Solid red is for the main action**, the selected tab and switches that are on.
- **Selected and secondary buttons use `secondaryContainer`**: gray with red text in light mode, deep red in dark mode.
- Cards are cool gray on white in light mode, and neutral gray on near-black in dark mode.
- Show the owner real screenshots before settling any new look.

One warm color is left: the default dark-mode ink, `InkChalk` (`#EFE7DA`). It is a saved setting's default, so ask before changing it.

## Limits

Improve how the app looks and reads **without changing how it works**. These stay the same: scoring, study order, defaults, saved data, the Room schema, quiz contents, and which actions exist. The owner has already accepted light vibration (4.4) and short fades (4.5).

Read `CLAUDE.md` first. These rules matter most here:

- Never hardcode a color in UI code. Use `MaterialTheme.colorScheme.*`, or `LocalKanaColors.current.*` for the paper. New colors go in `theme/`, with a light and a dark value.
- The writing grid must not move after the learner starts drawing. Header and footer strips on the paper keep a constant height per sheet.
- Flashcards and the reading quiz must not jump when the answer is revealed. Keep the reserved heights.
- Labels inside `SegmentedButton` must be plain `Text`. `AutoShrinkText` crashes there. Use `ChoiceRow` for pick-one rows.
- Don't put must-see content in a `FlowRow` inside a height-limited column. It silently drops children.
- Don't add dependencies, fonts or images.

Paths are relative to `app/src/main/java/com/hive/hiragana/presentation/`. Do the phases in order, and test each one before starting the next.

---

## Phase 3: clearer screens

### 3.1 Library: show the track, stop the title resizing
**Where:** `screens/LibraryScreen.kt`, `LibraryTopBar` and the tab area.
**Problem:** Reading and Writing look identical here. The "Library" title also shrinks in list view and becomes "Libr…" at font scale 1.3, because Sort joins the row.

- [ ] Move Sort out of the top bar into a slim row under the tabs, list view only. The Sets tab already works this way. On Words, share the row with Category.
- [ ] Under "Library", add a small second line: "Reading · Hiragana". If it doesn't fit at 360dp, show just "Reading" or "Writing". Don't ellipsize it.
- [ ] In Reading, replace the pencil icon on "Quiz me!" with a neutral one drawn like the app's other hand-drawn icons. A pencil suggests writing.

**Done when:** "Library" is the same size in every tab and view.

### 3.2 Quiz setup: keep Start visible
**Where:** `screens/QuizScreen.kt`, `QuizSetup`, `QuizCountEditor`, `QuizSourcePicker`.

- [ ] Pin "Start quiz" below the scrolling form. It must stay visible above the keyboard while typing a number.
- [ ] Put the presets and the − / number / + control under one "How many?" heading. Drop the separate "Exact number" heading and its hint.
- [ ] Replace the source text "Study scope" with the real source: "Hiragana · 46 characters". Sets read "Colors · 4 words". Do this in the button and the menu. Quizzing from the Words tab still defaults to characters, and this makes that visible.
- [ ] Replace "Each item is prompted by its sound only…" with "See the romaji and write the kana from memory. The guide appears after you submit." Mention the score only when scoring is on.

### 3.3 Tracing screen: calm the controls
**Where:** `components/FreePracticeActionBar.kt`, `components/CharacterGuidePanel.kt` (`PanelControlsRow`), and `QuizRunning` in `screens/QuizScreen.kt`.

- [ ] With an empty canvas the button says "Skip" in solid red. Make Skip a tonal button and keep Submit / Next solid. Keep the same position, size and behavior, in practice and in the writing quiz.
- [ ] Give the grid and あ guide toggles `secondaryContainer` colors when on, instead of solid red.
- [ ] On sheets without scoring, say so in the position line: "character 13 of 46 · not scored". This applies to L/M/S sheets and when scoring is off. Check that it fits at 360dp.

### 3.4 Options sheet: group it
**Where:** `screens/LibraryScreen.kt`, `ScopeSheetContent`, `ScopeToggleRow`.

- [ ] Title the sheet "Options" and use the same name for its icon's description. The app currently uses both "Study scope" and "Options".
- [ ] Add section headings: **Script and kana**, **Practice** (track, scoring, read aloud), **Learning aids** (memory hints, kanji reference), **Brush**, **Appearance**.
- [ ] Hide the Brush section in Reading.
- [ ] Rename the read-aloud switches: "Read aloud when shown" in Writing, "Read aloud after answering" in Reading.
- [ ] Make the whole `ScopeToggleRow` tappable, like `SettingsSwitchRow`. The ⓘ button must still work separately.

### 3.5 Progress bars
- [ ] Add a thin `LinearProgressIndicator` to the flashcards, the reading quiz and the writing quiz. Keep the existing "3/5" text. Take the height from existing padding, so glyph and canvas sizes don't change.

### 3.6 Bulk select in the set builder
**Where:** `screens/LibraryScreen.kt`, `SelectionModeContent`, the "All" menu.

- [ ] "All" opens a filter, so rename it "Select…".
- [ ] Its button becomes "Replace selection (12)" with the live count, because it clears the current selection first.
- [ ] It ignores the search text. While a search is active, say so in the menu: "Search text is ignored here."

---

## Phase 4: polish

### 4.1 Small text fixes
- [ ] "1 strokes" → "1 stroke" in `characterSubtitle` (`LibraryScreen.kt`).
- [ ] "Tap anything to practice it freely." also shows under "No words match". Hide it when the list is empty. Check its two siblings in `LibraryScreen.kt` as well: "Tap any cell…" and "Tap any word…".
- [ ] `QuizScoreThresholdStepper` (`QuizScreen.kt`): 70 and 90 split onto separate lines around the stepper. Put them together on one row under it.
- [ ] The Library's grid icon is drawn larger than its neighbors. Match their visual size.

### 4.2 Position within a set
**Where:** `viewmodels/PracticeViewModel.kt`, `practicePositionLabel`.
**Problem:** when practicing a 5-kana set, the label counts through the whole deck.

- [ ] Use `currentIndex + 1` of `freeCharacters.size`, or of `freeWords.size` for words. For items opened from the Library this gives the same text as today. Keep the current fallback for a single word with no queue.
- [ ] Add ViewModel tests for a character set, a word set and a Library item.

### 4.3 Screen reader support
- [ ] `PronunciationButton` has no label. Use "Play pronunciation" when the voice is ready and "Set up Japanese voice" otherwise.
- [ ] `FlashcardGlyph` (`ReadingFlashcardScreen.kt`) is a canvas with no description. Describe it with the glyph itself, marked as Japanese. Never include the romaji or meaning before the reveal.
- [ ] Brush color swatches need color names and a selected state. Also draw a visible ring on the selected one.
- [ ] `SelectableGridCell` and `SelectableChartCell` should announce whether they are selected. They already show a red outline.
- [ ] `SettingsSwitchRow` exposes the row and the switch separately. Make it one control using `toggleable` with `Role.Switch`.
- [ ] Make sure the "Correct" / "Not quite" message is announced once.

### 4.4 Vibration
None exists today. Use `LocalView.current.performHapticFeedback(...)`, which needs no permission and follows the phone's own setting. `CONFIRM` and `REJECT` need API 30 and minSdk is 26, so fall back to `VIRTUAL_KEY`.

- [ ] Submitting writing: a light confirm.
- [ ] Right answer: confirm. Wrong answer: reject.
- [ ] Don't vibrate while drawing.

### 4.5 Short fades between screens
- [ ] Fade in the new screen over about 150ms when the route in `PracticeScreen` changes.

**Don't use `AnimatedContent` or `Crossfade`.** They keep the old screen alive while its state (such as `uiState.quiz`) is already null, and two `BackHandler`s would be active. Animate only the new screen's alpha. Never fade between two characters on the tracing screen.

### 4.6 Smaller items
- [ ] **Opening screen:** あ on Reading and ア on Writing suggests that each track teaches a different script. Show き on both cards, printed on Reading and handwritten on Writing. Change the tagline to "Read and write hiragana and katakana."
- [ ] **Long words in Library lists:** the kana takes its width first and squeezes the meaning. For long words, put the kana on its own line. Test よろしくおねがいします and コンピューター.
- [ ] **Search hints:** "Kana or romaji", "Kana, romaji or meaning" or "Set name", depending on the tab.
- [ ] **Memory hint dialog:** add "Tap another hint to use it" above the alternatives.
- [ ] **"From my strong kana":** add a second line, "Words whose kana all score 85+ in reading and writing".
- [ ] **Loading and errors:** add "Loading your library…" under the spinner. Replace the raw exception text in `PracticeViewModel.kt` with "Couldn't load the library", keep Retry and log the detail.
- [ ] **Update dialog:** "Skip" becomes "Skip this version".
- [ ] **Score explainer:** add one sentence. "In a quiz, your result uses the score at submission; the handwriting check can still adjust the score in your Library afterwards."

---

## Considered and left out

- **Instruction lines on most screens.** The owner prefers a clean interface. The second line in 3.1 is enough.
- **Moving Edit, Rename and Delete into a "⋮" menu.** It adds a tap and changes how the app works.
- **Fixing the empty "No words match ‘ ’" message.** It can't appear with the current word list, because every category has at least one word in the default scope.
- **Changing the faint tracing guide.** It is faint on purpose.
- **Renaming "Beginner mode".** Low value.

## Testing

**Unit tests:** run `testDebugUnitTest` after each phase. `LightContrastTest` fails if a color change makes small text hard to read.

**On the virtual phones** (steps in `CLAUDE.md`, one phone at a time): check every changed screen on the Pixel 7 and the S26 Ultra, in light and dark, at font scale 1.0 and 1.3. Also check the set builder, the Library top bar and word feedback at 360dp wide (`wm density 480` on the S26). Afterwards run `wm density reset` and set the font scale back to 1.0.

If you restore the app's data on a phone, run `adb shell sync` before closing it. Otherwise the restore can be lost.

Walk through these before finishing:

1. Build a set, press Back, keep editing, save, then edit it and cancel without changes.
2. Reading quiz: one right, one wrong and one skipped, then retake. Do it in both directions.
3. Writing quiz: one good, one bad and one skipped, then the summary.
4. Practice いいえ and よろしくおねがいします on the XL sheet with scoring on. The second needs "Voiced kana" turned on.
5. Practice a set and read the position label.
6. Flashcards: miss an answer and confirm that nothing moves.

**Never covered so far:** a real stylus, TalkBack with real use, and learner testing.

## When you finish

Update `CLAUDE.md` and `docs/HISTORY.md` where they describe something you changed, such as the Sort position and the "Study scope" name, and delete this file. Don't change the version or the changelog.
