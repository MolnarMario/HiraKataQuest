package com.hive.hiragana

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import com.hive.hiragana.domain.matching.MatchSide
import com.hive.hiragana.domain.matching.MatchTileState
import com.hive.hiragana.domain.model.AppMode
import com.hive.hiragana.domain.model.AppearanceMode
import com.hive.hiragana.domain.model.PracticeSetType
import com.hive.hiragana.domain.model.Script
import com.hive.hiragana.domain.scoring.ScoringMode
import com.hive.hiragana.presentation.components.matchTileTag
import com.hive.hiragana.presentation.viewmodels.*
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class PracticeSmokeTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private lateinit var vm: PracticeViewModel

    @Before
    fun load() {
        ui.runOnIdle {
            vm = ViewModelProvider(ui.activity, PracticeViewModel.Factory)[PracticeViewModel::class.java]
        }
        ui.waitUntil(30_000) { !vm.uiState.value.isLoading }
        assertNull(vm.uiState.value.errorMessage)
    }

    @Test
    fun reverseQuestionAndDeckPromptUniqueness() {
        val state = vm.uiState.value
        for (script in Script.entries) {
            val deck = state.characters.filter { it.script == script }
            val prompts = deck.map { CharQuizItem(it).recallPrompt }
            assertEquals(deck.size, prompts.distinct().size)
            assertFalse(prompts.contains("ー"))
        }
        ui.runOnIdle {
            vm.setAppMode(AppMode.READING)
            vm.setActiveScript(Script.KATAKANA)
            vm.savePracticeSet("Recall", PracticeSetType.CHARACTERS, Script.KATAKANA, listOf("ヰ", "ウィ"))
        }
        ui.waitUntil(10_000) { vm.uiState.value.practiceSets.any { it.name == "Recall" } }
        ui.runOnIdle {
            vm.openQuiz(vm.uiState.value.practiceSets.first { it.name == "Recall" }.id, QuizKind.READING)
            vm.setReadingDirection(ReadingDirection.ROMAJI_TO_KANA)
            vm.setShowHints(false)
            vm.startQuiz()
        }
        val item = vm.uiState.value.quiz!!.current!!
        ui.onNodeWithText(item.recallPrompt).assertIsDisplayed()
        ui.onNodeWithText(item.answer).performClick()
        ui.runOnIdle { assertEquals(100, vm.uiState.value.quiz!!.results[item.key]) }
    }

    @Test
    fun tappingTheTitleSwitchesScript() {
        ui.runOnIdle {
            vm.goToOpening()
            vm.setActiveScript(Script.HIRAGANA)
        }
        // Fractions of the title's width: Hira/ひら, Kata/カタ, then Quest.
        for (title in listOf("ひらカタ・クエスト", "HiraKataQuest")) {
            fun tap(x: Float) = ui.onNodeWithText(title).performTouchInput { click(Offset(width * x, height * 0.4f)) }
            tap(0.36f)
            ui.runOnIdle { assertEquals(Script.KATAKANA, vm.uiState.value.activeScript) }
            tap(0.85f)
            ui.runOnIdle { assertEquals(Script.KATAKANA, vm.uiState.value.activeScript) }
            tap(0.1f)
            ui.runOnIdle {
                assertEquals(Script.HIRAGANA, vm.uiState.value.activeScript)
                assertNull(vm.uiState.value.appMode)
            }
        }
    }

    @Test
    fun countdownFromTheSetupCardSurvivesRecreationAndEndsTheQuiz() {
        ui.runOnIdle {
            vm.setAppMode(AppMode.READING)
            vm.openQuiz(kind = QuizKind.READING)
        }
        ui.onNodeWithContentDescription("Fewer items").performScrollTo().performClick()
        ui.onNodeWithText("Countdown").performScrollTo().performClick()
        // 4 items x 5 seconds, rounded up; then one step down.
        ui.onNodeWithText("0:30").performScrollTo().assertIsDisplayed()
        ui.onNodeWithContentDescription("Less time").performScrollTo().performClick()
        ui.onNodeWithText("0:15").assertExists()
        ui.onNodeWithText("Start quiz").performClick()
        ui.runOnIdle { vm.readingResult(true) }
        ui.activityRule.scenario.recreate()
        ui.runOnIdle {
            val quiz = vm.uiState.value.quiz!!
            assertEquals(QuizStage.RUNNING, quiz.stage)
            assertNotNull(quiz.countdownSince)
        }
        ui.waitUntil(20_000) { vm.uiState.value.quiz!!.timedOut }
        ui.onNodeWithText("Time's up").assertIsDisplayed()
        ui.onNodeWithText("1 correct · 0 wrong · 3 not reached").assertIsDisplayed()
        ui.onNodeWithText("Time limit 0:15").assertIsDisplayed()
    }

    @Test
    fun matchingQuizFromTheSetupCardToItsSummary() {
        val words = listOf("あか", "ねこ", "よろしくおねがいします")
            .associateWith { kana -> vm.uiState.value.allWords.first { it.kana == kana }.meaning }
        ui.runOnIdle {
            vm.setAppMode(AppMode.READING)
            vm.setActiveScript(Script.HIRAGANA)
            vm.savePracticeSet("Match words", PracticeSetType.WORDS, Script.HIRAGANA, words.keys.toList())
        }
        ui.waitUntil(10_000) { vm.uiState.value.practiceSets.any { it.name == "Match words" } }
        ui.runOnIdle {
            vm.openQuiz(vm.uiState.value.practiceSets.first { it.name == "Match words" }.id, QuizKind.READING)
        }
        ui.onNodeWithText("Match").performScrollTo().performClick()
        ui.onNodeWithText("Hints during the quiz").assertDoesNotExist()
        ui.onNodeWithText("Also test meaning").performScrollTo().performClick()
        ui.onNodeWithText("Start quiz").performClick()
        ui.onNodeWithText("Match 0/6").assertIsDisplayed()

        fun board() = vm.uiState.value.quiz!!.match!!.board
        fun tap(side: MatchSide, text: String) = ui
            .onNodeWithTag(matchTileTag(side, board().tiles(side).indexOfFirst { it.text == text }))
            .performClick()
        val readings = vm.uiState.value.quiz!!.items.associate { it.answer to it.prompt }

        ui.onNodeWithText("Match each word to its reading").assertIsDisplayed()
        tap(MatchSide.LEFT, "あか")
        tap(MatchSide.RIGHT, readings.getValue("ねこ"))
        ui.onNodeWithText("Not a match, try again").assertIsDisplayed()
        // The mark goes away by itself, also across a recreated Activity.
        ui.activityRule.scenario.recreate()
        ui.waitUntil(5_000) { board().left.none { it.state == MatchTileState.WRONG } }
        for ((kana, reading) in readings) {
            tap(MatchSide.RIGHT, reading)
            tap(MatchSide.LEFT, kana)
        }
        ui.waitUntil(5_000) { vm.uiState.value.quiz!!.match!!.roundIndex == 1 }
        ui.onNodeWithText("Match each word to its meaning").assertIsDisplayed()
        for ((kana, meaning) in words) {
            tap(MatchSide.LEFT, kana)
            tap(MatchSide.RIGHT, meaning)
        }
        ui.waitUntil(5_000) { vm.uiState.value.quiz!!.stage == QuizStage.SUMMARY }
        ui.onNodeWithText("Quiz complete").assertIsDisplayed()
        ui.onNodeWithText("2 correct · 1 wrong").assertIsDisplayed()
        ui.onNodeWithText("Retake missed (1)").performScrollTo().performClick()
        ui.onNodeWithText("Match 0/2").assertIsDisplayed()
    }

    @Test
    fun matchingPracticeGoesRoundAndReturnsToTheCard() {
        ui.runOnIdle {
            vm.setAppMode(AppMode.READING)
            vm.setActiveScript(Script.HIRAGANA)
            vm.setReadingMeaningPractice(false)
            vm.savePracticeSet("Match cards", PracticeSetType.WORDS, Script.HIRAGANA, listOf("あか", "ねこ", "みせ"))
        }
        ui.waitUntil(10_000) { vm.uiState.value.practiceSets.any { it.name == "Match cards" } }
        val before = vm.uiState.value.readingStats
        ui.runOnIdle {
            vm.openReadingFlashcardsForSet(vm.uiState.value.practiceSets.first { it.name == "Match cards" }.id)
        }
        ui.onNodeWithText("Choose").assertIsSelected()
        ui.onNodeWithText("Match").performClick()
        ui.onNodeWithText("Match 0 of 3").assertIsDisplayed()
        ui.onNodeWithText("Match each word to its reading").assertIsDisplayed()

        fun board() = vm.uiState.value.readingFlashcard!!.match!!.board
        fun tap(side: MatchSide, text: String) = ui
            .onNodeWithTag(matchTileTag(side, board().tiles(side).indexOfFirst { it.text == text }))
            .performClick()
        val readings = vm.uiState.value.readingFlashcard!!.cards.associate { it.glyph to it.romaji }
        tap(MatchSide.LEFT, "ねこ")
        tap(MatchSide.RIGHT, readings.getValue("あか"))
        ui.onNodeWithText("Not a match, try again").assertIsDisplayed()
        ui.waitUntil(5_000) { board().left.none { it.state == MatchTileState.WRONG } }
        for ((kana, reading) in readings) {
            tap(MatchSide.LEFT, kana)
            tap(MatchSide.RIGHT, reading)
        }
        // The next pass begins by itself.
        ui.waitUntil(5_000) { board().matchedCount == 0 }
        ui.onNodeWithText("Match 0 of 3").assertIsDisplayed()
        tap(MatchSide.LEFT, "あか")
        ui.activityRule.scenario.recreate()
        ui.runOnIdle { assertEquals(1, board().left.count { it.state == MatchTileState.SELECTED }) }
        ui.onNode(hasClickAction() and isToggleable()).performClick()
        ui.onNodeWithText("Match 0 of 6").assertIsDisplayed()

        ui.onNodeWithText("Choose").performClick()
        ui.onNodeWithText("Card ", substring = true).assertIsDisplayed()
        ui.runOnIdle {
            assertNull(vm.uiState.value.readingFlashcard!!.match)
            assertEquals(before, vm.uiState.value.readingStats)
            vm.setReadingMeaningPractice(false)
        }
    }

    @Test
    fun todaysTenRunsFromTheLibraryAndBackToItsTab() {
        ui.runOnIdle {
            vm.setActiveScript(Script.HIRAGANA)
            vm.setAppMode(AppMode.READING)
            vm.setLibrarySection(0)
        }
        for (words in listOf(false, true)) {
            if (words) ui.onNodeWithText("Words", substring = true).performClick()
            ui.onNodeWithText(if (words) "words" else "kana", substring = true, useUnmergedTree = true).assertExists()
            ui.onNodeWithText("Today's 10").performClick()
            ui.waitUntil(5_000) { vm.uiState.value.quiz?.stage == QuizStage.RUNNING }
            val first = vm.uiState.value.quiz!!.items.map { it.answer }
            assertEquals(10, first.size)
            ui.onNodeWithText("Read 1/10").assertIsDisplayed()
            ui.runOnIdle { repeat(10) { vm.readingResult(true); vm.quizAdvance() } }
            ui.onNodeWithText("Today's 10 complete").assertIsDisplayed()
            // A lazy list: on a short screen the button below ten rows doesn't exist yet.
            ui.onNode(hasScrollAction()).performScrollToNode(hasText("Quiz again"))
            ui.onNodeWithText("Quiz again").performClick()
            ui.waitUntil(5_000) { vm.uiState.value.quiz?.stage == QuizStage.RUNNING }
            assertTrue(vm.uiState.value.quiz!!.items.none { it.answer in first })
            ui.runOnIdle { vm.closeQuiz() }
            ui.onNodeWithText(if (words) "Words" else "Characters", substring = true).assertIsSelected()
        }
        ui.onNodeWithContentDescription("Search").performClick()
        ui.onNodeWithText("Today's 10").assertDoesNotExist()
    }

    @Test
    fun matchingWithoutATimerSetsABestTime() {
        ui.runOnIdle {
            vm.setAppMode(AppMode.READING)
            vm.setActiveScript(Script.HIRAGANA)
            // A new set every time, so there is no best from an earlier test run.
            vm.savePracticeSet("Best ${System.nanoTime()}", PracticeSetType.CHARACTERS, Script.HIRAGANA, listOf("あ", "い"))
        }
        ui.waitUntil(10_000) { vm.uiState.value.practiceSets.any { it.name.startsWith("Best ") } }
        val set = vm.uiState.value.practiceSets.filter { it.name.startsWith("Best ") }.maxBy { it.id }
        fun matchAll() {
            for (key in vm.uiState.value.quiz!!.items.map { it.key }) ui.runOnIdle {
                for (side in MatchSide.entries) {
                    vm.matchTap(side, vm.uiState.value.quiz!!.match!!.board.tiles(side).indexOfFirst { it.key == key })
                }
            }
            ui.waitUntil(5_000) { vm.uiState.value.quiz!!.stage == QuizStage.SUMMARY }
        }
        ui.runOnIdle { vm.openQuiz(set.id, QuizKind.READING) }
        ui.onNodeWithText("Match").performScrollTo().performClick()
        ui.onNodeWithText("Start quiz").performClick()
        matchAll()
        ui.waitUntil(5_000) { vm.uiState.value.quiz!!.bestResult != null }
        ui.onNodeWithText("New best: ", substring = true).assertIsDisplayed()
        ui.onNodeWithText("Your first time for this quiz").assertIsDisplayed()
        ui.runOnIdle { vm.closeQuiz(); vm.openQuiz(set.id, QuizKind.READING) }
        ui.onNodeWithText("Best 0:", substring = true).assertDoesNotExist()
        ui.onNodeWithText("Match").performScrollTo().performClick()
        ui.onNodeWithText("Best 0:", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun submitLocksInkAndShowsSummary() {
        ui.runOnIdle {
            vm.setAppMode(AppMode.WRITING)
            vm.openQuiz()
            vm.setQuizCount(1)
            vm.startQuiz()
        }
        val area = ui.onNodeWithTag("writing-area")
        area.performTouchInput { swipe(center, center + Offset(40f, 60f)) }
        ui.onNodeWithText("Submit").performClick()
        ui.waitForIdle()
        val key = vm.uiState.value.quiz!!.current!!.key
        ui.waitUntil(5_000) { vm.uiState.value.quiz!!.results[key] != null }
        area.performTouchInput { swipe(center, center - Offset(60f, 40f)) }
        ui.onNodeWithText("Finish").performClick()
        ui.onNodeWithText("Quiz complete").assertIsDisplayed()
        ui.waitUntil(5_000) { vm.uiState.value.quiz!!.pending.isEmpty() }
        ui.onNodeWithText(vm.uiState.value.quiz!!.results.getValue(key).toString()).assertExists()
    }

    @Test
    fun replayEndsWithNextAndIsGoneAfterRecreation() {
        ui.runOnIdle {
            vm.setAppMode(AppMode.WRITING)
            vm.setActiveScript(Script.HIRAGANA)
            vm.practiceCharacter(vm.uiState.value.characters.first { it.character == "い" })
        }
        fun writeAndSubmit() {
            ui.onNodeWithTag("writing-area").performTouchInput { swipe(center, center + Offset(40f, 60f)) }
            ui.onNodeWithText("Replay").assertDoesNotExist()
            ui.onNodeWithText("Submit").performClick()
            ui.waitUntil(5_000) { vm.uiState.value.lastScore != null }
        }
        writeAndSubmit()
        ui.onNodeWithText("Drifted").assertDoesNotExist()
        // Played to its end, the picture and its legend stay.
        ui.onNodeWithContentDescription("Replay my writing").performClick()
        ui.waitForIdle()
        for (label in listOf("Correct", "Yours", "Drifted")) ui.onNodeWithText(label).assertIsDisplayed()
        ui.activityRule.scenario.recreate()
        ui.onNodeWithText("Drifted").assertDoesNotExist()
        ui.onNodeWithText("Again").assertIsDisplayed()

        ui.mainClock.autoAdvance = false
        ui.onNodeWithText("Replay").performClick()
        ui.mainClock.advanceTimeBy(900)
        ui.onNodeWithText("Drifted").assertIsDisplayed()
        ui.onNodeWithText("Next").performClick()
        ui.mainClock.autoAdvance = true
        ui.waitUntil(5_000) { !vm.uiState.value.freeSubmitted }
        ui.onNodeWithText("Drifted").assertDoesNotExist()
        ui.onNodeWithText("Skip").assertIsDisplayed()
    }

    @Test
    fun replayInTheWritingQuizWorksWithScoringOff() {
        val mode = vm.uiState.value.scoringMode
        ui.runOnIdle {
            vm.setAppMode(AppMode.WRITING)
            vm.setScoringMode(ScoringMode.OFF)
            vm.openQuiz()
            vm.setQuizCount(2)
            vm.startQuiz()
        }
        val area = ui.onNodeWithTag("writing-area")
        val before = area.fetchSemanticsNode().boundsInRoot
        area.performTouchInput { swipe(center, center + Offset(40f, 60f)) }
        ui.onNodeWithText("Undo").assertIsDisplayed()
        ui.onNodeWithText("Submit").performClick()
        ui.onNodeWithText("Undo").assertDoesNotExist()
        ui.mainClock.autoAdvance = false
        ui.onNodeWithText("Replay").performClick()
        ui.mainClock.advanceTimeBy(900)
        ui.onNodeWithText("Drifted").assertIsDisplayed()
        assertEquals(before, area.fetchSemanticsNode().boundsInRoot)
        ui.onNodeWithText("Next").performClick()
        ui.mainClock.autoAdvance = true
        ui.waitUntil(5_000) { vm.uiState.value.quiz!!.index == 1 }
        ui.onNodeWithText("Drifted").assertDoesNotExist()
        ui.onNodeWithText("Undo").assertIsDisplayed()
        ui.runOnIdle {
            vm.closeQuiz()
            vm.setScoringMode(mode)
        }
    }

    @Test
    fun editSetAndKeepDiscardPromptAcrossRecreation() {
        ui.runOnIdle {
            vm.setAppMode(AppMode.WRITING)
            vm.setLibrarySection(2)
        }
        ui.waitUntil(15_000) { vm.uiState.value.practiceSets.isNotEmpty() }
        ui.onAllNodesWithText("Edit").onFirst().performClick()
        ui.onNodeWithText("None").performClick()
        ui.activityRule.scenario.recreate()
        ui.onNodeWithContentDescription("Cancel selection").performClick()
        ui.onNodeWithText("Discard selection?").assertIsDisplayed()
        ui.onNodeWithText("Keep editing").performClick()
        ui.onNodeWithText("0 selected").assertExists()
    }

    @Test
    fun longWordFeedbackAndUndoInBothThemes() {
        val word = vm.uiState.value.allWords.first { it.kana == "よろしくおねがいします" }
        for (theme in listOf(AppearanceMode.LIGHT, AppearanceMode.DARK)) {
            ui.runOnIdle {
                vm.setAppMode(AppMode.WRITING)
                vm.setActiveScript(Script.HIRAGANA)
                vm.setAppearance(theme)
                vm.practiceWord(word)
            }
            val area = ui.onNodeWithTag("writing-area")
            area.assertIsDisplayed()
            // The first row is flush with the score strip. Sweep across the
            // middle of its first cell without relying on a particular density.
            fun stroke() = area.performTouchInput {
                swipe(Offset(width * 0.13f, width * 0.07f), Offset(width * 0.16f, width * 0.12f))
            }
            stroke()
            ui.onNodeWithText("Undo").performClick()
            stroke()
            ui.onNodeWithText("Submit").performClick()
            ui.waitUntil(5_000) { vm.uiState.value.incompleteWord && vm.uiState.value.lastWordScores != null }
            ui.onNodeWithText("Incomplete", substring = true).assertIsDisplayed()
            ui.runOnIdle { assertEquals(1, vm.uiState.value.lastWordScores!!.size) }
        }
    }
}
