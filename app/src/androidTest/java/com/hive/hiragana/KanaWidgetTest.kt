package com.hive.hiragana

import android.content.Intent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.hive.hiragana.domain.model.AppMode
import com.hive.hiragana.domain.model.Script
import com.hive.hiragana.presentation.viewmodels.*
import com.hive.hiragana.presentation.widget.KanaWidget
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Tapping the home screen widget, from the intent it sends to the kana on screen. */
class KanaWidgetTest {
    @get:Rule val ui = createEmptyComposeRule()
    private val app = ApplicationProvider.getApplicationContext<HiraganaApplication>()
    private lateinit var scenario: ActivityScenario<MainActivity>
    private lateinit var vm: PracticeViewModel

    private fun launch(intent: Intent) {
        app.container.settingsRepository.run {
            setActiveScript(Script.HIRAGANA)
            setDiacriticsIncluded(false)
        }
        scenario = ActivityScenario.launch(intent)
        scenario.onActivity { vm = ViewModelProvider(it)[PracticeViewModel::class.java] }
        ui.waitUntil(30_000) { !vm.uiState.value.isLoading }
    }

    private fun tapWidget(kana: String) {
        scenario.onActivity { it.startActivity(KanaWidget.openIntent(it, kana)) }
        ui.waitUntil(5_000) { vm.uiState.value.kanaRequest != null || shownKana() == kana }
    }

    private fun shownKana() = vm.uiState.value.let { state ->
        state.currentCharacter?.character.takeIf {
            state.appMode == AppMode.WRITING && state.quiz == null && !state.isLibraryOpen
        }
    }

    @After fun close() = scenario.close()

    @Test
    fun coldStartOpensTheKanaOnceOnly() {
        launch(KanaWidget.openIntent(app, "き"))
        ui.waitUntil(5_000) { shownKana() == "き" }
        ui.onNodeWithText("Skip").performClick()
        ui.runOnIdle { assertEquals("く", shownKana()) }
        scenario.recreate()
        ui.runOnIdle { assertEquals("く", shownKana()) }
        // The launcher icon lands on the same screen, not on a second copy.
        scenario.onActivity { it.startActivity(app.packageManager.getLaunchIntentForPackage(app.packageName)) }
        ui.runOnIdle { assertEquals("く", shownKana()) }
    }

    @Test
    fun reopenedFromRecentsIgnoresTheOldTap() {
        launch(KanaWidget.openIntent(app, "き").addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY))
        ui.onNodeWithText("Writing").assertIsDisplayed()
        assertNull(vm.uiState.value.appMode)
    }

    @Test
    fun aRunningQuizAsksFirst() {
        launch(Intent(app, MainActivity::class.java))
        for (style in listOf(null, ReadingAnswerStyle.CHOICE, ReadingAnswerStyle.MATCH)) {
            ui.runOnIdle {
                vm.setAppMode(if (style == null) AppMode.WRITING else AppMode.READING)
                vm.openQuiz(kind = if (style == null) QuizKind.WRITING else QuizKind.READING)
                style?.let(vm::setReadingAnswerStyle)
                vm.startQuiz()
            }
            val runId = vm.uiState.value.quiz!!.runId
            tapWidget("き")
            ui.onNodeWithText("Exit quiz?").assertIsDisplayed()
            ui.onNodeWithText("Cancel").performClick()
            ui.onNodeWithText("Exit quiz?").assertDoesNotExist()
            ui.runOnIdle { assertEquals(runId, vm.uiState.value.quiz?.runId) }

            tapWidget("き")
            ui.onNode(hasText("Exit") and hasAnyAncestor(isDialog())).performClick()
            ui.onNodeWithText("Exit quiz?").assertDoesNotExist()
            ui.runOnIdle { assertEquals("き", shownKana()) }
        }
    }

    @Test
    fun anUnsavedSetSelectionAsksFirst() {
        launch(Intent(app, MainActivity::class.java))
        ui.runOnIdle {
            vm.setAppMode(AppMode.READING)
            vm.setLibraryGridView(false)
        }
        ui.onNodeWithText("Sets", substring = true).performClick()
        ui.onNodeWithText("Add new set").performClick()
        ui.onNodeWithText("Character set").performClick()

        ui.onNodeWithText("あ").performClick()
        tapWidget("き")
        ui.onNodeWithText("Discard selection?").assertIsDisplayed()
        scenario.recreate()
        ui.onNodeWithText("Discard selection?").assertIsDisplayed()
        ui.onNodeWithText("Keep editing").performClick()
        ui.onNodeWithText("Discard selection?").assertDoesNotExist()
        ui.onNodeWithText("あ").assertIsDisplayed()

        tapWidget("き")
        ui.onNodeWithText("Discard").performClick()
        ui.waitUntil(5_000) { shownKana() == "き" }
        // The Library is back to browsing sets; nothing of the selection is left.
        ui.runOnIdle { vm.openLibrary() }
        ui.onNodeWithText("Add new set").assertIsDisplayed()
        ui.onNodeWithText("Discard selection?").assertDoesNotExist()
    }

    @Test
    fun theLibraryClosesWithoutAsking() {
        launch(Intent(app, MainActivity::class.java))
        ui.runOnIdle { vm.setAppMode(AppMode.READING) }
        ui.onNodeWithContentDescription("Options").performClick()
        ui.onNodeWithText("Appearance").assertExists()
        tapWidget("き")
        ui.waitUntil(5_000) { shownKana() == "き" }
        ui.onNodeWithText("Appearance").assertDoesNotExist()
    }

    /** Every kana draws something, uncut, and the two-letter ones get more width. */
    @Test
    fun everyKanaHasAPicture() = runBlocking {
        launch(Intent(app, MainActivity::class.java))
        for (kana in app.container.characterRepository.getCharacters()) {
            val picture = KanaWidget.glyphBitmap(app, kana.character)
            val pixels = IntArray(picture.width * picture.height)
            picture.getPixels(pixels, 0, picture.width, 0, 0, picture.width, picture.height)
            assertTrue(kana.character, pixels.any { it != 0 })
            fun clear(x: Int, y: Int) = pixels[y * picture.width + x] == 0
            val right = picture.width - 1
            val bottom = picture.height - 1
            assertTrue(
                "${kana.character} is cut off",
                (0..right).all { clear(it, 0) && clear(it, bottom) } &&
                    (0..bottom).all { clear(0, it) && clear(right, it) },
            )
            if (kana.character.length == 2) assertTrue(kana.character, picture.width > picture.height)
        }
    }
}
