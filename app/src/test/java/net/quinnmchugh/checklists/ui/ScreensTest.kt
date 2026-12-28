package net.quinnmchugh.checklists.ui

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import net.quinnmchugh.checklists.sync.SyncProblem
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Set SCREENSHOTS to a folder to save a picture of each screen. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = "w411dp-h850dp-xhdpi")
class ScreensTest {
    @get:Rule
    val compose = createComposeRule()

    private val watch = WatchUi(LocalDate.now().atTime(8, 5), hasCurrentLists = true)
    private val morning = list("Morning routine", LocalTime.of(4, 0), "Stretch" to true, "Water the plants" to false, "Pack lunch" to false)
    private val state = UiState(
        folder = FolderStatus(isChosen = true, name = "Checklists", isLoading = false),
        lists = listOf(
            morning,
            list("Groceries", null, "Oat milk" to true, "Tofu" to true),
            list("Trip", null, "Tent" to false).copy(hasInvalidReset = true, itemsCut = 2, itemsNotOnWatch = 1),
        ),
        watch = watch,
    )

    private fun list(name: String, reset: LocalTime?, vararg items: Pair<String, Boolean>) = ListUi(
        name,
        items.mapIndexed { index, (text, isChecked) -> ItemUi(ItemKey(name, index.toUInt()), text, isChecked) },
        reset,
    )

    private fun show(content: @Composable () -> Unit) = compose.setContent { ChecklistTheme(content) }

    private fun showLists(state: UiState, onChooseFolder: () -> Unit = {}, onOpenList: (String) -> Unit = {}) =
        show { ListsScreen(state, rememberLazyListState(), onChooseFolder, onRefresh = {}, onOpenList, onOpenWatchSetup = {}) }

    private fun screenshot(name: String) {
        val folder = System.getenv("SCREENSHOTS") ?: return
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        File(folder, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun `asks for a folder first`() {
        var isAsked = false
        showLists(UiState(FolderStatus(isLoading = false)), onChooseFolder = { isAsked = true })
        screenshot("welcome")
        compose.onNodeWithText("Choose folder").performClick()
        assertEquals(true, isAsked)
    }

    @Test
    fun `shows progress and opens a list`() {
        var opened = ""
        showLists(state, onOpenList = { opened = it })
        screenshot("lists")
        compose.onNodeWithText("1 of 3 done").assertExists()
        compose.onNodeWithText("Clears daily at 4:00 AM").assertExists()
        compose.onNodeWithText("Morning routine").performClick()
        assertEquals("Morning routine", opened)
    }

    @Test
    @Config(qualifiers = "+night")
    fun `shows lists in dark mode`() {
        showLists(state.copy(problem = SyncProblem.FOLDER_UNAVAILABLE))
        screenshot("lists-dark")
        compose.onNodeWithText("cannot use the folder", substring = true).assertExists()
    }

    @Test
    @Config(fontScale = 2f)
    fun `shows a list with large text`() {
        show { ListScreen(morning, null, {}, { _, _ -> }, {}) }
        screenshot("list-large-text")
        compose.onNodeWithText("Clear every day", substring = true).assertExists()
    }

    @Test
    fun `explains how to add a list`() {
        showLists(state.copy(lists = emptyList(), watch = WatchUi()))
        screenshot("empty")
        compose.onNodeWithText("No checklists here yet").assertExists()
        compose.onNodeWithText("Set up watch").assertExists()
    }

    @Test
    fun `checks items and changes daily clearing`() {
        val changes = mutableListOf<Any?>()
        show { ListScreen(morning, null, {}, { item, isChecked -> changes += item.id to isChecked }, { changes += it }) }
        screenshot("list")
        compose.onNodeWithText("Stretch").assertIsOn()
        compose.onNodeWithText("Pack lunch").assertIsOff().performClick()
        compose.onNodeWithText("Clear every day", substring = true).performClick()
        assertEquals(listOf<Any?>(2u to true, null), changes)
    }

    @Test
    fun `sets the time at which a list clears`() {
        var time: LocalTime? = null
        show { ListScreen(morning, null, {}, { _, _ -> }, { time = it }) }
        compose.onNodeWithText("Clear at", substring = true).performClick()
        compose.onNodeWithText("Set time").performClick()
        assertEquals(LocalTime.of(4, 0), time)
    }

    @Test
    fun `tells in a list that changes are not saved`() {
        var problem by mutableStateOf<SyncProblem?>(null)
        show { ListScreen(morning, problem, {}, { _, _ -> }, {}) }
        compose.onNodeWithText("not saved", substring = true).assertDoesNotExist()
        problem = SyncProblem.HISTORY_ENCODING
        screenshot("list-problem")
        compose.onNodeWithText("not saved", substring = true)
            .assertIsDisplayed()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Assertive))
    }

    @Test
    @Config(qualifiers = "+w640dp-h320dp-land", fontScale = 2f)
    fun `the first button can be reached with large text`() {
        var isAsked = false
        showLists(UiState(FolderStatus(isLoading = false)), onChooseFolder = { isAsked = true })
        compose.onNodeWithText("Choose folder").performScrollTo().assertIsDisplayed().performClick()
        assertEquals(true, isAsked)
    }

    @Test
    fun `offers to switch to another watch`() {
        var isSwitched = false
        show { WatchSetupScreen(watch.copy(isOtherWaiting = true), null, { isSwitched = true }, {}) }
        screenshot("other-watch")
        compose.onNodeWithText("Switch to the other watch").performClick()
        assertEquals(true, isSwitched)
    }

    @Test
    fun `explains the watch setup`() {
        show { WatchSetupScreen(watch, gadgetbridge = null, onUseOtherWatch = {}, onBack = {}) }
        screenshot("watch")
        compose.onNodeWithContentDescription("Copy package").assertExists()
        compose.onNodeWithText("net.quinnmchugh.checklists").assertExists()
    }
}
