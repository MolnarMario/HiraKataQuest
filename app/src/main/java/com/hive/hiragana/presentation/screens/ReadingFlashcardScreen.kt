package com.hive.hiragana.presentation.screens

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.res.ResourcesCompat
import com.hive.hiragana.R
import com.hive.hiragana.domain.audio.VoiceStatus
import com.hive.hiragana.domain.matching.MatchSide
import com.hive.hiragana.domain.model.HiraganaCharacter
import com.hive.hiragana.domain.model.MeaningMatch
import com.hive.hiragana.domain.model.PrintDivergence
import com.hive.hiragana.domain.model.RomajiMatch
import com.hive.hiragana.domain.model.SpecialKana
import com.hive.hiragana.presentation.components.AnnounceVerdict
import com.hive.hiragana.presentation.components.AutoShrinkText
import com.hive.hiragana.presentation.components.ChoiceRow
import com.hive.hiragana.presentation.components.CustomMnemonicStore
import com.hive.hiragana.presentation.components.KanjiBadge
import com.hive.hiragana.presentation.components.MissedChoice
import com.hive.hiragana.presentation.components.MnemonicBadge
import com.hive.hiragana.presentation.components.MnemonicHintButton
import com.hive.hiragana.presentation.components.MultipleChoiceNextButton
import com.hive.hiragana.presentation.components.MultipleChoiceOptionsGrid
import com.hive.hiragana.presentation.components.MultipleChoiceRowHeight
import com.hive.hiragana.presentation.components.PrintDivergenceBadge
import com.hive.hiragana.presentation.components.PronunciationButton
import com.hive.hiragana.presentation.components.ReadingReveal
import com.hive.hiragana.presentation.components.SpecialKanaBadge
import com.hive.hiragana.presentation.components.SpentOptionRows
import com.hive.hiragana.presentation.components.StudyProgressBar
import com.hive.hiragana.presentation.components.confirmHaptic
import com.hive.hiragana.presentation.components.rejectHaptic
import com.hive.hiragana.presentation.components.rememberRevealStacks
import com.hive.hiragana.presentation.components.toNonScalingSp
import com.hive.hiragana.presentation.theme.LocalKanaColors
import com.hive.hiragana.presentation.theme.correctColor
import com.hive.hiragana.presentation.theme.practiceMissColor
import com.hive.hiragana.presentation.viewmodels.ReadingAnswerStyle
import com.hive.hiragana.presentation.viewmodels.ReadingFlashcardState
import kotlin.random.Random

// The reveal region's FIXED reserved height. It is reserved in every state
// (blank/Hint before answering, the result after) and the glyph takes the
// leftover above it — so the glyph box, hence the glyph, is identical in the
// question and answer states and nothing jumps on reveal. Sized to hold the
// tallest reveal we show: Correct!/Not quite + the reading·audio·meaning row +
// the badges row (the "Looks different" badge and the "How to remember" chip
// share ONE row — the chip goes icon-only when the badge is also present, the
// same rule the practice footer uses — so this stays 3 rows, never 4).
//
// ⚠️ IF YOU ADD A REVEAL ROW (or un-share the badges): raise this so it still
// fits. Do NOT drop the reserve / switch to wrapContentHeight / shrink the
// bottom section to "make room" — that regrows the card and makes the glyph
// jump. Under-sizing this reserve is what clipped the mnemonic chip on device
// (2026-07-26); the verticalScroll on the reveal is only an extreme-font safety.
private val RevealReserve = 132.dp

/** Space beside the card, and inside it beside its content. */
private val CardSideGap = 24.dp
private val CardInnerSide = 20.dp

/**
 * [RevealReserve] grown by however much the reveal's three text rows grow at
 * the current font scale: the result line (titleMedium), the reading line
 * (headlineSmall) and the badge chips (labelSmall). 132dp holds them at font
 * scale 1, but at 2.0 the rows grow ~45dp and the badges row fell out of the
 * reserve, visible only by scrolling (S26 emulator, 2026-10-16).
 *
 * Still a constant for a given font scale, reserved in both the question and
 * answer states, so the glyph never jumps on reveal; it just gets a little
 * smaller at large font sizes. Font scale 1 is unchanged. Sp-to-dp goes
 * through [Density], which applies Android 14's nonlinear font scaling.
 */
@Composable
private fun rememberRevealReserve(): Dp {
    val density = LocalDensity.current
    val typography = MaterialTheme.typography
    return remember(density, typography) {
        val growth = listOf(typography.titleMedium, typography.headlineSmall, typography.labelSmall)
            .map { style ->
                val line = style.lineHeight
                if (!line.isSp) 0.dp else (with(density) { line.toDp() } - line.value.dp).coerceAtLeast(0.dp)
            }
            .fold(0.dp) { sum, d -> sum + d }
        RevealReserve + growth
    }
}

/** Vertical padding inside the flashcard card, around the glyph and reveal. */
private val CardInnerPad = 12.dp

/** Height the glyph keeps when the card is too short for the full reveal reserve. */
private val MinGlyphShare = 48.dp

// Every bottom-section slot uses MultipleChoiceRowHeight so the section is
// the same height whether it shows the two-pill-per-row options or just Next
// (with SpentOptionRows holding the used-up rows' height) — that
// constant height keeps the card above from resizing, so the glyph doesn't
// jump on reveal.

/**
 * Reading-track flashcard study: flip through the scoped deck/words. The front
 * shows the printed (gothic) glyph/word.
 *
 * A **Choose | Type | Match control at the top** switches between equal study
 * styles at any time:
 * - **Choose** — tap the reading among deck distractors; the card reveals
 *   Correct!/Not quite + the answer, then Next advances.
 * - **Type** — productive recall: a romaji field with an inline Check/Next
 *   button (~2/3 field, 1/3 button); type + Check (or the keyboard's Done)
 *   reveals the answer via the lenient [RomajiMatch]. Once revealed the field
 *   stops accepting input (the answer is locked) but keeps focus so the
 *   keyboard stays open, and its bottom-right key becomes Next — the whole run
 *   can be driven from the keyboard without it ever closing.
 * - **Match** — the board of the reading quiz ([MatchPanel]) takes the place of
 *   the card and the bottom section, in endless rounds through the deck.
 *
 * An optional **"Also test meaning"** toggle (words only — characters have no
 * meaning) adds a second step: after the reading, the learner answers what the
 * word means, in the SAME style (type it, tap it, or match it in a round of its own).
 * The card reveals both results together. Shown only for word decks.
 *
 * Pure study — answers are deliberately NOT recorded into the reading-quiz
 * percentages; only the reading quiz writes `reading_progress`.
 *
 * Layout: the glyph and the result/meaning region get FIXED shares of the card
 * ([GLYPH_SHARE]/[REVEAL_SHARE]) and the bottom section reserves a constant
 * height (a [MultipleChoiceRowHeight] row per two options), so the card never resizes and the glyph
 * stays the same size AND position before and after the result shows — nothing
 * jumps on reveal. The reveal gets the larger share, sized to hold all its rows
 * (result + reading + the "Looks different" badge + the "How to remember" chip)
 * so none of them clip; its verticalScroll is only a small-screen / large-font
 * safety. Nothing clips when the keyboard shrinks the window (adjustResize; on
 * API 30+ the IME arrives via PracticeScreen's safeDrawing inset host instead).
 * The field keeps focus across card flips, so the keyboard stays open for a
 * smooth run; it only closes when switching to Choose or Match.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReadingFlashcardScreen(
    state: ReadingFlashcardState,
    onReveal: (Boolean) -> Unit,
    onNext: () -> Unit,
    onSetAnswerStyle: (ReadingAnswerStyle) -> Unit,
    onMatchTap: (MatchSide, Int) -> Unit,
    onClose: () -> Unit,
    onSpeak: (String) -> Unit,
    ttsStatus: VoiceStatus,
    // Deck characters for a kana string's reading units — feeds the
    // "print differs" badge on the reveal (it needs strokes to render the
    // handwritten form next to the printed front).
    modifier: Modifier = Modifier,
    unitCharactersFor: (String) -> List<HiraganaCharacter> = { emptyList() },
    // Whether to also test the word's meaning after the reading (words only).
    testMeaning: Boolean = false,
    onSetTestMeaning: (Boolean) -> Unit = {},
    // Memory hints: the pre-answer Hint button + the "How to remember" chip
    // on the reveal (both render only where a kana has a mnemonic), plus the
    // learner's promoted alternates and the picker's selection sink.
    mnemonicsEnabled: Boolean = true,
    // Whether the informative "Kanji" button shows (opt-in; question + reveal).
    kanjiHintsEnabled: Boolean = false,
    mnemonicChoices: Map<String, String> = emptyMap(),
    onChooseMnemonic: (String, String?) -> Unit = { _, _ -> },
    customMnemonics: CustomMnemonicStore = CustomMnemonicStore(),
) {
    val card = state.current ?: return
    // Special marks (ー, small tsu, small vowels) are answered by their role
    // ("long vowel", "small tsu") and always by choice, since there is no romaji
    // to type. ん/を read normally, so markCard is false and they type as usual.
    val readingAnswer = SpecialKana.readingLabel(card.glyph) ?: card.romaji
    val markCard = SpecialKana.readingLabel(card.glyph) != null
    val match = state.match
    // Typing is suppressed on a mark card even when Type is selected.
    val effectiveTyping = state.answerStyle == ReadingAnswerStyle.TYPE && !markCard
    // Reading answer + result (shared by both answer styles). Keyed on
    // state.serial, NOT state.index: a 1-card deck wraps index 0→0 on Next, so
    // an index key would never reset and the card would re-reveal forever off
    // its stale answer (see ReadingFlashcardState.serial).
    var typed by rememberSaveable(state.serial) { mutableStateOf("") }
    var readingOk by rememberSaveable(state.serial) { mutableStateOf<Boolean?>(null) }
    // Meaning answer + result — used only when meaning practice is on and the
    // card is a word (characters have no meaning).
    var meaningTyped by rememberSaveable(state.serial) { mutableStateOf("") }
    var meaningOk by rememberSaveable(state.serial) { mutableStateOf<Boolean?>(null) }
    // The options tapped in multiple choice, so a miss can name the mix-up.
    var pickedReading by rememberSaveable(state.serial) { mutableStateOf<String?>(null) }
    var pickedMeaning by rememberSaveable(state.serial) { mutableStateOf<String?>(null) }

    // Meaning practice is words-only; the toggle is hidden for a character deck.
    val isWordDeck = state.cards.any { it.meaning != null }
    val needMeaning = testMeaning && card.meaning != null

    // Option sets (correct + up to 3 deck distractors, fixed per card): reading
    // draws from the readings, meaning from the other meanings (distinct seed).
    val readingOptions = remember(state.index, state.options) {
        // Correct answer + pool both use each card's readable reading (a role
        // label for marks, romaji otherwise) so no placeholder like "xtsu" shows.
        readingChoiceOptions(
            readingAnswer,
            state.options.readings,
            state.index,
        )
    }
    val meaningOptions = remember(state.index, state.options) {
        readingChoiceOptions(card.meaning.orEmpty(), state.options.meanings, state.index + 7)
    }

    // The card's reading units, resolved once per card (the reveal badges and
    // the hint all need them).
    val cardUnits = remember(card.glyph) { unitCharactersFor(card.glyph) }
    // Whether this card also carries the "Looks different in handwriting" badge
    // (only さ/き/り). When it does, the mnemonic chip beside it goes icon-only
    // so the two fit one row (keeps the reveal at 3 rows — see RevealReserve).
    val hasDivergence = remember(cardUnits) {
        cardUnits.any { PrintDivergence.noteFor(it.character) != null }
    }
    // A special-kana note (ー, small tsu, small vowels, ん, を). Present with a
    // mnemonic only on ん/を, so it takes text precedence over the mnemonic chip
    // (which goes icon-only) but yields to the rarer divergence warning.
    val hasSpecial = remember(cardUnits) {
        cardUnits.any { SpecialKana.noteFor(it.character) != null }
    }
    // The word's kanji spelling, if any — the informative "see the kanji" chip
    // (opt-in via the Kanji-reference toggle).
    val hasKanji = kanjiHintsEnabled && card.kanji != null

    // Reading answered but the meaning still owed — the intermediate step
    // before the card reveals.
    val inMeaningPhase = readingOk != null && needMeaning && meaningOk == null && !state.revealed
    // Combined pass: reading right AND (if tested) meaning right.
    val allOk = readingOk == true && (meaningOk != false)

    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current

    // Keyboard follows the answer type: opens with Type, closes with the
    // others. Focus is never cleared on Next, so it stays open across
    // cards for a continuous flow.
    LaunchedEffect(effectiveTyping) {
        if (effectiveTyping) {
            runCatching { focusRequester.requestFocus() }
        } else {
            focusManager.clearFocus()
        }
    }

    val view = LocalView.current
    fun reveal(correct: Boolean) {
        if (correct) view.confirmHaptic() else view.rejectHaptic()
        onReveal(correct)
    }

    // Reveal once the reading is answered and no meaning is owed — covers both
    // the meaning-off path and turning the toggle off mid-card.
    LaunchedEffect(readingOk, needMeaning, state.revealed) {
        if (readingOk != null && !needMeaning && !state.revealed) reveal(readingOk == true)
    }

    // Answer the reading step; the effect above reveals when no meaning is owed.
    fun answerReading(correct: Boolean) { readingOk = correct }
    // Answer the meaning step and reveal the card.
    fun answerMeaning(correct: Boolean) { meaningOk = correct; reveal(readingOk == true && correct) }

    Surface(modifier = modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        // The activity is windowSoftInputMode=adjustResize, so the window shrinks
        // to sit above the keyboard — the content lays out in the reduced height
        // (card shrinks, field + button stay just above the keys), no panning.
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                // The progress bar below stands in for the bottom padding.
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 8.dp, end = 16.dp, top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onClose) {
                    Icon(imageVector = Icons.Default.Close, contentDescription = "Close flashcards")
                }
                AutoShrinkText(
                    // Slightly smaller than the title scale so the meaning toggle
                    // fits beside it; takes the leftover width and shrinks first.
                    text = if (match != null) "Match ${match.matchedPairs} of ${match.totalPairs}"
                    else "Card ${state.index + 1} of ${state.cards.size}",
                    style = MaterialTheme.typography.titleSmall,
                    minFontSize = 10.dp.toNonScalingSp(),
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                )
                // Words can also be quizzed on their MEANING (characters have
                // none, so this is hidden for a character deck). It sits in the
                // top-right corner to save a full row; flippable mid-run. The
                // meaning is asked in the SAME style as the reading, after it.
                if (isWordDeck) {
                    AutoShrinkText(
                        text = "Test meaning",
                        style = MaterialTheme.typography.labelLarge,
                        minFontSize = 10.dp.toNonScalingSp(),
                        // Leaves the count beside it half the row at large fonts.
                        modifier = Modifier.widthIn(max = 110.dp),
                    )
                    // The Material switch is oversized next to a label-scale
                    // caption, so scale it down to read as proportional to it.
                    Switch(
                        checked = testMeaning,
                        onCheckedChange = onSetTestMeaning,
                        modifier = Modifier
                            .padding(start = 6.dp)
                            .scale(0.7f),
                    )
                }
            }

            StudyProgressBar(
                number = match?.matchedPairs ?: (state.index + 1),
                total = match?.totalPairs ?: state.cards.size,
            )

            // Equal ways to study, so a pick-one row, not an on/off switch. No
            // icons or checkmark, so all three stay on one line at large fonts.
            ChoiceRow(
                labels = READING_ANSWER_CHOICES.map { it.second },
                selectedIndex = READING_ANSWER_CHOICES.indexOfFirst { it.first == state.answerStyle },
                onSelect = { onSetAnswerStyle(READING_ANSWER_CHOICES[it].first) },
                showCheckmark = false,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )

            if (match != null) {
                MatchPanel(
                    match = match,
                    words = isWordDeck,
                    reverse = false,
                    onTap = onMatchTap,
                    missColor = practiceMissColor(LocalKanaColors.current.isDark),
                )
            } else {
                // Card area. The glyph and the result/meaning region get FIXED
                // shares of the card height, so the word stays exactly the same
                // size before and after the result shows — the result region is
                // reserved even while blank, rather than stealing height from the
                // glyph on reveal. The result region scrolls if a long meaning +
                // badge can't fit its share (never clips).
                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    val avail = maxHeight
                    val vPad = when {
                        avail >= 360.dp -> 32.dp
                        avail >= 240.dp -> 20.dp
                        else -> 10.dp
                    }
                    // The card's inner height is constant across the question and
                    // answer states, so capping against it keeps the reserve
                    // constant too. The cap only bites when the card is tiny (S26 at
                    // font 2.0 with the keyboard up: ~95dp, less than the reserve),
                    // where it used to squeeze the glyph to a sliver. The glyph is
                    // what the learner is answering about, so it keeps at least
                    // MinGlyphShare or half the card, whichever is smaller.
                    val cardInner = (avail - vPad * 2 - CardInnerPad * 2).coerceAtLeast(0.dp)
                    val revealReserve = rememberRevealReserve()
                        .coerceAtMost(maxOf(cardInner - MinGlyphShare, cardInner / 2))
                    val gap = when {
                        avail >= 320.dp -> 16.dp
                        avail >= 240.dp -> 10.dp
                        else -> 8.dp
                    }
                    // A lone mark reveals its role, not its placeholder romaji.
                    val revealReading = SpecialKana.readingLabel(card.glyph) ?: card.romaji
                    val stacks = rememberRevealStacks(
                        reading = revealReading,
                        meaning = card.meaning,
                        marked = needMeaning,
                        width = maxWidth - CardSideGap * 2 - CardInnerSide * 2,
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = CardSideGap, vertical = vPad),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = CardInnerSide, vertical = CardInnerPad),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                // The glyph takes the LEFTOVER above the reveal's fixed
                                // reserve ([RevealReserve]). Because that reserve is a
                                // constant and the card height is constant (the bottom
                                // section reserves a constant height — see below), the
                                // glyph's box is identical in the question and answer
                                // states, so the glyph stays the exact same size AND
                                // position when you answer. Nothing jumps on reveal.
                                // FlashcardGlyph also size-caps itself, so extra
                                // leftover on a tall screen is just padding, never a
                                // stretched glyph.
                                BoxWithConstraints(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .weight(1f),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    FlashcardGlyph(
                                        glyph = card.glyph,
                                        boxWidth = this.maxWidth,
                                        boxHeight = this.maxHeight,
                                    )
                                }
                                // Result/meaning region: the FIXED [RevealReserve]
                                // height (see its doc for the sizing rule + the ⚠️
                                // warning), reserved in both states so the glyph above
                                // never moves. verticalScroll is an extreme-font safety
                                // only; at normal sizes nothing scrolls. Content is
                                // BOTTOM-aligned (was centered) so the short pre-answer
                                // prompt sits right above the answer pills instead of
                                // floating mid-reserve with a dead gap below it (device
                                // feedback, 2026-08-22) — the reserve's own box is
                                // unaffected, so the glyph above never moves.
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(revealReserve)
                                        .verticalScroll(rememberScrollState()),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(
                                        // A stacked reveal is taller; tighter gaps keep it in the reserve.
                                        if (state.revealed && stacks) gap / 2 else gap,
                                        Alignment.Bottom,
                                    ),
                                ) {
                                    if (state.revealed) {
                                    val verdict = state.streakMessage
                                        ?: if (allOk) "Correct!" else "Not quite"
                                    AnnounceVerdict(verdict)
                                    AutoShrinkText(
                                        // The streak encouragement is the headline; a
                                        // gentle amber streak-broken line stands in for
                                        // "Not quite" (practice is low-stakes). One
                                        // line: a second pushed the badges out of the
                                        // reserve (360dp, font 1.3).
                                        text = verdict,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = if (allOk) {
                                            correctColor(LocalKanaColors.current.isDark)
                                        } else {
                                            practiceMissColor(LocalKanaColors.current.isDark)
                                        },
                                    )
                                    // Reading · audio · meaning on ONE line, or stacked
                                    // when they can't fit. When meaning was tested,
                                    // each part carries a ✓/✗ so the learner sees
                                    // which step they missed.
                                    ReadingReveal(
                                        reading = revealReading,
                                        meaning = card.meaning,
                                        stacked = stacks,
                                        readingMark = if (needMeaning) {
                                            { ResultMark(readingOk == true) }
                                        } else {
                                            null
                                        },
                                        meaningMark = if (needMeaning) {
                                            { ResultMark(meaningOk == true) }
                                        } else {
                                            null
                                        },
                                    ) {
                                        PronunciationButton(
                                            glyph = card.glyph,
                                            status = ttsStatus,
                                            onSpeak = onSpeak,
                                        )
                                    }
                                    // Both badges share ONE row so the reveal stays 3
                                    // rows (see RevealReserve). The divergence warning
                                    // (only さ/き/り) keeps its text; the mnemonic chip
                                    // goes icon-only when the divergence badge is also
                                    // present so the pair fits 360dp — the same rule
                                    // the practice footer uses. Each badge renders
                                    // nothing when it has no content, so this Row is
                                    // usually just the mnemonic chip (or empty).
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        PrintDivergenceBadge(
                                            unitCharacters = cardUnits,
                                            label = "Looks different in handwriting",
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        SpecialKanaBadge(
                                            unitCharacters = cardUnits,
                                            iconOnly = hasDivergence,
                                        )
                                        KanjiBadge(
                                            kanji = card.kanji.takeIf { kanjiHintsEnabled },
                                            reading = card.romaji,
                                            meaning = card.meaning.orEmpty(),
                                            kanjiUsage = card.kanjiUsage,
                                            otherForms = card.otherKanjiForms,
                                            compact = hasDivergence || hasSpecial,
                                        )
                                        if (mnemonicsEnabled) {
                                            MnemonicBadge(
                                                unitCharacters = cardUnits,
                                                iconOnly = hasDivergence || hasSpecial || hasKanji,
                                                mnemonicChoices = mnemonicChoices,
                                                onChoose = onChooseMnemonic,
                                                customs = customMnemonics,
                                            )
                                        }
                                    }
                                } else if (inMeaningPhase) {
                                    // Reading answered — confirm it, then ask the meaning.
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        ResultMark(readingOk == true)
                                        Text(
                                            text = "Reading: ${card.romaji}",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Text(
                                        text = "What does it mean?",
                                        style = MaterialTheme.typography.titleMedium,
                                    )
                                } else {
                                    // Pre-answer: the reserved result region is
                                    // otherwise blank, so the Hint + Kanji buttons
                                    // sit here and are replaced by the result on
                                    // reveal — nothing moves. Both are opt-in taps
                                    // (each renders nothing when unavailable): the
                                    // Hint keyword nudges the sound; the "Kanji"
                                    // button opens the reference glyph for the word.
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        if (mnemonicsEnabled) {
                                            MnemonicHintButton(
                                                unitCharacters = cardUnits,
                                                showGlyph = true,
                                                mnemonicChoices = mnemonicChoices,
                                                onChoose = onChooseMnemonic,
                                                customs = customMnemonics,
                                            )
                                        }
                                        KanjiBadge(
                                            kanji = card.kanji.takeIf { kanjiHintsEnabled },
                                            reading = card.romaji,
                                            meaning = card.meaning.orEmpty(),
                                            kanjiUsage = card.kanjiUsage,
                                            otherForms = card.otherKanjiForms,
                                        )
                                    }
                                }
                                }
                            }
                        }
                    }
                }

                // Bottom section: the answer input for the current step (reading,
                // then meaning if enabled). Extra bottom margin (vs. the 16dp top)
                // lifts it off the physical screen edge for easier one-handed
                // reach (device feedback, 2026-08-22) — same reasoning as
                // MultipleChoiceRowHeight. With the keyboard up the section already
                // sits on top of it, so the margin goes back to the card instead.
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = 16.dp,
                            end = 16.dp,
                            top = 16.dp,
                            bottom = if (WindowInsets.isImeVisible) 8.dp else 32.dp,
                        ),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (effectiveTyping) {
                        // Field + action share ONE row (~2/3 field, 1/3 button) — a
                        // guess is short, so the field needn't span the row. The
                        // keyboard stays open the WHOLE run: the field is never
                        // read-only (which dismisses the IME and caused the
                        // open/close churn), so after each Check it just stops
                        // accepting input while the bottom-right key advances the
                        // step (Check reading → Check meaning → Next).
                        val fieldValue = if (inMeaningPhase) meaningTyped else typed
                        fun submitTyped() {
                            when {
                                state.revealed -> onNext()
                                inMeaningPhase ->
                                    if (meaningTyped.isNotBlank()) {
                                        answerMeaning(MeaningMatch.matches(meaningTyped, card.meaning.orEmpty()))
                                    }
                                readingOk == null ->
                                    if (typed.isNotBlank()) answerReading(RomajiMatch.matches(typed, card.romaji))
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OutlinedTextField(
                                value = fieldValue,
                                // Locked after reveal: keystrokes are ignored so the
                                // answer can't change, but the field keeps focus so
                                // the keyboard stays up (no read-only dismissal).
                                onValueChange = {
                                    if (!state.revealed) {
                                        if (inMeaningPhase) meaningTyped = it else typed = it
                                    }
                                },
                                modifier = Modifier
                                    .weight(2f)
                                    .focusRequester(focusRequester),
                                label = { Text(if (inMeaningPhase) "Type the meaning" else "Type the romaji") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                keyboardActions = KeyboardActions(onDone = { submitTyped() }),
                            )
                            Button(
                                onClick = { submitTyped() },
                                enabled = state.revealed || fieldValue.isNotBlank(),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(56.dp),
                                // A third of a 360dp row minus the default 24dp
                                // padding cut "Check" to "Chec" at font 2.0.
                                contentPadding = PaddingValues(horizontal = 12.dp),
                            ) {
                                AutoShrinkText(
                                    text = if (state.revealed) "Next" else "Check",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                    minFontSize = 10.dp.toNonScalingSp(),
                                )
                            }
                        }
                    } else {
                        // Multiple choice: tap the reading, then (if testing meaning)
                        // tap the meaning, then Next advances. Two pills per row so
                        // each one has room for a larger label. Every row is a FIXED
                        // height so this bottom section is the same height whether it
                        // shows the answer grid or just Next — which keeps the CARD
                        // above a constant height, so the glyph never resizes/jumps on
                        // reveal (the card's fixed glyph/reveal split depends on this
                        // constant height). The reveal state reserves the spent option
                        // rows as blank space (not disabled pills — those read as
                        // broken buttons), where a miss names the option picked.
                        //
                        // ⚠️ Do NOT collapse the reveal state to Next-only: that
                        // shrinks the bottom, grows the card, and makes the glyph jump.
                        when {
                            state.revealed -> {
                                val slots = if (needMeaning) meaningOptions else readingOptions
                                MultipleChoiceNextButton(text = "Next", onClick = onNext)
                                SpentOptionRows(
                                    optionCount = slots.size,
                                    misses = listOfNotNull(
                                        pickedReading?.takeIf { readingOk == false }
                                            ?.let { MissedChoice(it, readingAnswer) },
                                        pickedMeaning?.takeIf { meaningOk == false }
                                            ?.let { MissedChoice(it, card.meaning.orEmpty()) },
                                    ),
                                )
                            }
                            inMeaningPhase -> MultipleChoiceOptionsGrid(
                                options = meaningOptions,
                                onSelect = { option ->
                                    pickedMeaning = option
                                    answerMeaning(option == card.meaning)
                                },
                            )
                            else -> MultipleChoiceOptionsGrid(
                                options = readingOptions,
                                onSelect = { option ->
                                    pickedReading = option
                                    answerReading(option == readingAnswer)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * The card's printed glyph, drawn with the native text renderer and centered on
 * its measured INK bounds. A Compose [Text] centers the font's LINE box
 * instead, and CJK line metrics sink the kana ink well below that box's
 * center — on device the card showed far more empty space above the character
 * than below it. Here the ink is fitted to the given box (width for longer
 * words, leftover height, and a size cap), the canvas wraps the ink exactly,
 * and the draw centers on the ink's own bounds — the same metric-driven
 * centering as the tracing ghost (drawGhostCharacter). The print-forms
 * typeface keeps さ/き/り in their connected printed forms; every other glyph
 * falls back to the system font at render time, exactly like [PrintFontFamily].
 * Deliberately fontScale-independent, matching the previous toNonScalingSp
 * sizing (the glyph is bounded by geometry, not text preferences).
 */
@Composable
internal fun FlashcardGlyph(
    glyph: String,
    boxWidth: Dp,
    boxHeight: Dp,
) {
    val context = LocalContext.current
    val inkColor = LocalContentColor.current
    val density = LocalDensity.current
    val paint = remember {
        Paint().apply {
            isAntiAlias = true
            typeface = ResourcesCompat.getFont(context, R.font.print_forms)
        }
    }
    // Probe the ink at a reference size, scale to fit the box (92% of each
    // side) and the cap, then re-measure at the final size so the centering
    // offsets are exact. Leaves paint.textSize set for the draw below.
    val bounds = remember(glyph, boxWidth, boxHeight) {
        val probe = 100f
        paint.textSize = probe
        val b = android.graphics.Rect()
        paint.getTextBounds(glyph, 0, glyph.length, b)
        if (!b.isEmpty) {
            with(density) {
                val scale = minOf(
                    boxWidth.toPx() * 0.92f / b.width(),
                    boxHeight.toPx() * 0.92f / b.height(),
                    120.dp.toPx() / probe,
                )
                paint.textSize = (probe * scale).coerceAtLeast(24.dp.toPx())
            }
            paint.getTextBounds(glyph, 0, glyph.length, b)
        }
        b
    }
    if (bounds.isEmpty) return
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(with(density) { bounds.height().toDp() })
            // The glyph itself, marked Japanese so a screen reader picks the
            // right voice. Never the romaji or meaning: those are the answer.
            .semantics {
                text = AnnotatedString(glyph, SpanStyle(localeList = LocaleList("ja")))
            },
    ) {
        paint.color = inkColor.toArgb()
        drawIntoCanvas { canvas ->
            canvas.nativeCanvas.drawText(
                glyph,
                size.width / 2f - bounds.exactCenterX(),
                size.height / 2f - bounds.exactCenterY(),
                paint,
            )
        }
    }
}

/** A small ✓/✗ marking one answered step right or wrong on the reveal. */
@Composable
private fun ResultMark(ok: Boolean) {
    Text(
        text = if (ok) "✓" else "✗",
        style = MaterialTheme.typography.titleMedium,
        color = if (ok) {
            correctColor(LocalKanaColors.current.isDark)
        } else {
            practiceMissColor(LocalKanaColors.current.isDark)
        },
    )
}

/**
 * Multiple-choice options for a flashcard reading: the correct reading plus up to
 * three distinct distractors drawn from the deck, in a fixed (seeded) order per
 * card so the layout doesn't reshuffle on recomposition. Mirrors the reading
 * quiz's option builder.
 */
private fun readingChoiceOptions(correct: String, pool: List<String>, seed: Int): List<String> {
    val distractors = pool.filter { it != correct }.distinct().shuffled(Random(seed.toLong())).take(3)
    return (distractors + correct).shuffled(Random(seed.toLong() + 1))
}
