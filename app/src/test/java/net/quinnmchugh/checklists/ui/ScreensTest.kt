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
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.input.TextFieldValue
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import net.quinnmchugh.checklists.core.ListDraft
import net.quinnmchugh.checklists.core.ListName
import net.quinnmchugh.checklists.core.ListOrder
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
        show { ListScreen(morning, emptyList(), null, ListActions()) }
        screenshot("list-large-text")
        compose.onNodeWithText("Stretch").assertIsDisplayed()
    }

    @Test
    fun `explains how to add a list`() {
        showLists(state.copy(lists = emptyList(), watch = WatchUi()))
        screenshot("empty")
        compose.onNodeWithText("No checklists here yet").assertExists()
        compose.onNodeWithText("Set up watch").assertExists()
    }

    @Test
    fun `checks and adds items`() {
        val changes = mutableListOf<Any?>()
        val actions = ListActions(
            onCheckedChange = { item, isChecked -> changes += item.id to isChecked },
            onAdd = { changes.add(it) },
            onBack = { changes += "back" },
        )
        show { ListScreen(morning, emptyList(), null, actions) }
        screenshot("list")
        compose.onNodeWithText("Stretch").assertIsOn()
        compose.onNodeWithText("Pack lunch").assertIsOff().performClick()
        compose.onNodeWithText("Add item").performTextInput("Floss")
        compose.onNodeWithText("Floss").performImeAction()
        compose.onNodeWithText("Add item").performTextInput("Read")
        compose.onNodeWithContentDescription("Back").performClick()
        compose.waitForIdle()
        assertEquals(listOf<Any?>(2u to true, "Floss", "Read", "back"), changes)
    }

    @Test
    fun `unchecks all items and undoes it`() {
        var restored: Map<UInt, Long>? = null
        val checked = mapOf(0u to 5L)
        show { ListScreen(morning, emptyList(), null, ListActions(onUncheckAll = { checked }, onCheckAgain = { restored = it })) }
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Uncheck all").performClick()
        compose.onNodeWithText("Undo").performClick()
        compose.waitForIdle()
        assertEquals(checked, restored)
    }

    @Test
    fun `asks before it deletes a list`() {
        var isDeleted = false
        show { ListScreen(morning, emptyList(), null, ListActions(onDelete = { true.also { isDeleted = true } })) }
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Delete list").performClick()
        compose.onNodeWithText("Morning routine.md", substring = true).assertExists()
        assertEquals(false, isDeleted)
        compose.onNodeWithText("Delete").performClick()
        compose.waitForIdle()
        assertEquals(true, isDeleted)
    }

    @Test
    fun `explains why a name does not work`() {
        var field by mutableStateOf(TextFieldValue())
        var isDone = false
        show {
            val problem = ListName.problem(ListName.clean(field.text), listOf("Trip"))
            NameField(field, problem, hasFailed = false, note = "A note", onChange = { field = it }, onDone = { isDone = true })
        }
        compose.onNodeWithText("A note").assertExists()
        compose.onNode(hasSetTextAction()).performTextInput("trip")
        compose.onNodeWithText("already a file", substring = true).assertExists()
        compose.onNode(hasSetTextAction()).performTextInput(" with a name that is very long")
        compose.onNodeWithText("The watch shows", substring = true).assertExists()
        compose.onNode(hasSetTextAction()).performImeAction()
        assertEquals(true, isDone)
    }

    @Test
    fun `changes the settings of a list`() {
        val changes = mutableListOf<Any?>()
        show {
            ListSettingsScreen(
                morning,
                shortcutList = "Trip",
                problem = null,
                onBack = {},
                onResetTimeChange = { changes += it },
                onWatchChange = { changes += "watch $it" },
                onShortcutChange = { changes += "shortcut $it" },
            )
        }
        screenshot("settings")
        compose.onNodeWithText("Clear every day", substring = true).performClick()
        compose.onNodeWithText("Show on the watch").performClick()
        compose.onNodeWithText("Open from the watch face").performClick()
        assertEquals(listOf<Any?>(null, "watch false", "shortcut true"), changes)
        compose.onNodeWithText("Clear at", substring = true).performClick()
        compose.onNodeWithText("Set time").performClick()
        assertEquals(LocalTime.of(4, 0), changes.last())
    }

    @Test
    fun `edits items`() {
        var draft by mutableStateOf(ListDraft.of("Trip", "- [ ] Tent\n- [x] Map\n- [ ] Rope"))
        var saves = 0
        show { EditItemsScreen(draft, SaveStatus(), onChange = { draft = it }) { saves++ } }
        screenshot("edit")
        compose.onNodeWithText("Tent").performImeAction()
        compose.waitForIdle()
        assertEquals(listOf("Tent", "", "Map", "Rope"), draft.items.map { it.text })
        compose.onNode(hasSetTextAction() and isFocused()).performTextInput("Stove")
        compose.onNodeWithContentDescription("Delete Map").performClick()
        assertEquals("Asks first", 4, draft.items.size)
        compose.onNodeWithText("Delete").performClick()
        compose.onNodeWithContentDescription("Move Rope").performClick()
        compose.onNodeWithText("Move up").performClick()
        assertEquals(listOf("Tent", "Rope", "Stove"), draft.items.map { it.text })
        compose.onNodeWithText("Tent").performTextClearance()
        compose.onNodeWithText("Done").performClick()
        compose.onNodeWithText("Delete the item without text?").assertExists()
        assertEquals(0, saves)
        compose.onNodeWithText("Delete").performClick()
        assertEquals(1, saves)
    }

    @Test
    fun `a new list is ready for typing`() {
        var draft by mutableStateOf(ListDraft.of("Trip", "").withNewItem().first)
        show { EditItemsScreen(draft, SaveStatus(hasFailed = true), onChange = { draft = it }) {} }
        compose.onNode(hasSetTextAction() and isFocused()).performTextInput("- Tent\n- Map")
        compose.waitForIdle()
        screenshot("edit-new")
        compose.onNode(hasSetTextAction() and isFocused()).performTextInput(" 2")
        assertEquals(listOf("Tent", "Map 2"), draft.items.map { it.text })
        compose.onNodeWithText("could not be saved", substring = true).assertExists()
    }

    @Test
    fun `sorts lists without dragging`() {
        var order by mutableStateOf(ListOrder(isManual = true, listOf("Dailies", "A Project")))
        show { OrderScreen(order.sort(listOf("A Project", "Dailies", "Trip")), order, { order = it }, {}) }
        screenshot("order")
        compose.onNodeWithContentDescription("Move Trip").performClick()
        compose.onNodeWithText("Move to top").performClick()
        assertEquals(listOf("Trip", "Dailies", "A Project"), order.names)
        compose.onNodeWithText("A to Z").performClick()
        assertEquals(false, order.isManual)
    }

    @Test
    fun `tells in a list that changes are not saved`() {
        var problem by mutableStateOf<SyncProblem?>(null)
        show { ListScreen(morning, emptyList(), problem, ListActions()) }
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
