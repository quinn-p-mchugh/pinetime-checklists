package net.quinnmchugh.checklists.ui

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import net.quinnmchugh.checklists.core.DoneCount
import net.quinnmchugh.checklists.core.ItemHistory
import net.quinnmchugh.checklists.core.ListDraft
import net.quinnmchugh.checklists.core.ListName
import net.quinnmchugh.checklists.core.ListOrder
import net.quinnmchugh.checklists.core.ResetSchedule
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
        reset?.let(::ResetSchedule),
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
                onResetChange = { changes += it },
                onWatchChange = { changes += "watch $it" },
                onShortcutChange = { changes += "shortcut $it" },
            )
        }
        screenshot("settings")
        compose.onNodeWithText("Clear automatically", substring = true).performClick()
        compose.onNodeWithText("Show on the watch").performClick()
        compose.onNodeWithText("Open from the watch face").performClick()
        assertEquals(listOf<Any?>(null, "watch false", "shortcut true"), changes)
        compose.onNodeWithText("Clear at", substring = true).performClick()
        compose.onNodeWithText("Set time").performClick()
        assertEquals(ResetSchedule(LocalTime.of(4, 0)), changes.last())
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
        assertEquals(listOf("Tent", "Stove", "Rope"), draft.items.map { it.text })
        compose.onNodeWithText("Deleted: Map").assertExists()
        compose.onNodeWithText("Undo").performClick()
        compose.waitForIdle()
        assertEquals(listOf("Tent", "Stove", "Map", "Rope"), draft.items.map { it.text })
        compose.onNodeWithContentDescription("Delete Map").performClick()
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
    fun `shows headings, nesting, and what is hidden`() {
        fun item(id: Int, text: String, isChecked: Boolean, depth: Int = 0, heading: String? = null) =
            ItemUi(ItemKey("Trip", id.toUInt()), text, isChecked, depth, heading)
        var trip by mutableStateOf(
            ListUi(
                "A weekend trip to the lake with everyone from the climbing group",
                listOf(
                    item(0, "**Tent** for *four*", true),
                    item(1, "Pegs", false, depth = 1),
                    item(2, "Poles", true, depth = 1),
                    item(3, "Tofu", true, heading = "Food"),
                    item(4, "Map", true, heading = "Papers"),
                    item(5, "Tickets", false),
                ),
            ),
        )
        val unchecked = mutableListOf<ItemKey>()
        val actions = ListActions(
            onHidesCheckedChange = { trip = trip.copy(hidesChecked = it) },
            onCheckedChange = { key, isChecked -> if (!isChecked) unchecked += key },
        )
        show { ListScreen(trip, emptyList(), null, actions) }
        screenshot("list-nested")
        compose.onNodeWithText("Food").assertExists()
        compose.onNodeWithText("Uncategorized").assertExists()
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Hide checked items").performClick()
        compose.waitForIdle()
        screenshot("list-hidden")
        // Tent stays, because Pegs is still open. Food has nothing left.
        listOf("Tent for four", "Pegs", "Papers", "Tickets").forEach { compose.onNodeWithText(it).assertExists() }
        listOf("Poles", "Food", "Tofu", "Map").forEach { compose.onNodeWithText(it).assertDoesNotExist() }
        compose.onNodeWithText("3 checked items are hidden").assertExists()
        compose.onNodeWithText("Pegs").performClick()
        compose.onNodeWithText("Undo").performClick()
        compose.waitForIdle()
        assertEquals(listOf(ItemKey("Trip", 1u)), unchecked)
        compose.onNodeWithText("Show").performClick()
        compose.onNodeWithText("Food").assertExists()
    }

    @Test
    fun `chooses the days on which a list clears`() {
        var list by mutableStateOf(morning)
        show { ListSettingsScreen(list, null, null, onBack = {}, onResetChange = { list = list.copy(reset = it) }) }
        compose.onNodeWithText("Clear on").performClick()
        compose.waitForIdle()
        listOf("Saturday", "Sunday").forEach { compose.onNodeWithText(it).performScrollTo().assertIsOn().performClick() }
        compose.onNodeWithText("Set days").performClick()
        compose.waitForIdle()
        screenshot("settings-days")
        assertEquals(0b1100000, list.reset?.skippedDays)
        compose.onNodeWithText("Mon, Tue, Wed, Thu, Fri").assertExists()
    }

    @Test
    fun `a list must clear on at least one day`() {
        val list = morning.copy(reset = ResetSchedule(LocalTime.of(4, 0), setOf(DayOfWeek.MONDAY)))
        show { ListSettingsScreen(list, null, null, onBack = {}) }
        compose.onNodeWithText("Clear on").performClick()
        // The dialog and the row behind it both show the day
        compose.onNode(hasText("Monday") and isToggleable()).performClick()
        compose.onNodeWithText("Set days").assertIsNotEnabled()
    }

    @Test
    fun `asks before it discards changes`() {
        var draft by mutableStateOf(ListDraft.of("Trip", "- [ ] Tent\n# Food\n- [ ] Tofu\n  - [ ] Smoked"))
        var isDiscarded = false
        show { EditItemsScreen(draft, SaveStatus(), { draft = it }, onDiscard = { isDiscarded = true }) {} }
        compose.onNodeWithContentDescription("More options").assertDoesNotExist()
        compose.onNodeWithText("Food").assertExists()
        compose.onNodeWithText("Tent").performTextInput("Big ")
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Discard changes").performClick()
        assertEquals(false, isDiscarded)
        compose.onNodeWithText("Discard").performClick()
        assertEquals(true, isDiscarded)
    }

    @Test
    fun `styles only the marked parts`() {
        val styled = styledText("🪴 **Water** the *🌵 cactus*")
        assertEquals("🪴 Water the 🌵 cactus", styled.text)
        assertEquals(listOf("Water", "🌵 cactus"), styled.spanStyles.map { styled.text.substring(it.start, it.end) })
        assertEquals(FontWeight.Bold, styled.spanStyles.first().item.fontWeight)
        assertEquals(FontStyle.Italic, styled.spanStyles.last().item.fontStyle)
    }

    @Test
    fun `the toolbar writes markdown`() {
        val source = "## Morning\n- [ ] Water ^a1"
        var draft by mutableStateOf(TextDraft("Dailies", source, source))
        var saved: String? = null
        show { EditTextScreen(draft, SaveStatus(), onChange = { draft = it }) { saved = draft.text } }
        val field = compose.onNode(hasSetTextAction())
        fun tap(tool: String) = compose.onNodeWithContentDescription(tool).performClick()
        // Without a cursor, a button would change a line that nobody chose
        compose.onNodeWithContentDescription("Bold").assertDoesNotExist()
        field.performClick()
        compose.onNodeWithContentDescription("Undo").assertIsNotEnabled()
        field.performTextInputSelection(TextRange(source.indexOf(" ^a1")))
        screenshot("edit-text")
        compose.onNodeWithContentDescription("Checkbox").assertIsOn()
        compose.onNodeWithContentDescription("Checkbox").assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
        compose.onNodeWithContentDescription("Heading").assertIsOff()
        compose.onNodeWithContentDescription("Bold").assertIsOff()
        tap("Bold")
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Bold").assertIsOn()
        screenshot("edit-text-bold")
        assertEquals("## Morning\n- [ ] **Water** ^a1", draft.text)
        field.performTextInput("\n")
        field.performTextInput("Run")
        compose.waitForIdle()
        assertEquals("## Morning\n- [ ] **Water** ^a1\n- [ ] Run", draft.text)
        tap("Indent")
        compose.waitForIdle()
        assertEquals("## Morning\n- [ ] **Water** ^a1\n  - [ ] Run", draft.text)
        tap("Undo")
        tap("Undo")
        tap("Undo")
        tap("Undo")
        compose.waitForIdle()
        assertEquals(source, draft.text)
        tap("Redo")
        compose.waitForIdle()
        assertEquals("## Morning\n- [ ] **Water** ^a1", draft.text)
        compose.onNodeWithText("Done").performClick()
        assertEquals("## Morning\n- [ ] **Water** ^a1", saved)
    }

    @Test
    @Config(qualifiers = "+night", fontScale = 2f)
    fun `the toolbar fits large text and the dark`() {
        val source = "## Morning\n- [ ] Water the plants on the balcony and in the kitchen\n- [ ] Run"
        show { EditTextScreen(TextDraft("Dailies", source, source), SaveStatus(), {}) {} }
        compose.onNode(hasSetTextAction()).performClick()
        screenshot("edit-text-large-dark")
        compose.onNodeWithContentDescription("Italic").performScrollTo().assertIsEnabled()
    }

    @Test
    fun `items move to other sections`() {
        val source = "## Morning\n- [ ] Run\n- [ ] Water\n\n## Day\n\n## Evening\n- [ ] Anki"
        var draft by mutableStateOf(ListDraft.of("Dailies", source))
        fun sections() = draft.items.map { "${it.text} ${draft.sections[it.section].heading}" }
        show { EditItemsScreen(draft, SaveStatus(), onChange = { draft = it }) {} }
        screenshot("edit-sections")
        compose.onNodeWithContentDescription("Move Water").performTouchInput { down(center) }
        repeat(9) {
            compose.onNodeWithContentDescription("Move Water").performTouchInput { moveBy(Offset(0f, 8.dp.toPx())) }
            compose.waitForIdle()
        }
        compose.onNodeWithContentDescription("Move Water").performTouchInput { up() }
        compose.waitForIdle()
        assertEquals(listOf("Run Morning", "Water Day", "Anki Evening"), sections())
        compose.onNodeWithContentDescription("Move Run").performClick()
        compose.onNodeWithText("Move to section…").performClick()
        screenshot("edit-section-dialog")
        compose.onNode(hasText("Evening") and hasClickAction()).performClick()
        compose.waitForIdle()
        assertEquals(listOf("Water Day", "Anki Evening", "Run Evening"), sections())
        compose.onNodeWithText("Add item").assertDoesNotExist()
        compose.onNodeWithContentDescription("Add item to Day").performClick()
        compose.waitForIdle()
        assertEquals(listOf("Water Day", " Day", "Anki Evening", "Run Evening"), sections())
        compose.onNode(isFocused()).performTextInput("**Read**")
        compose.onNodeWithContentDescription("Add item to Uncategorized").performClick()
        compose.waitForIdle()
        assertEquals(" null", sections().first())
        compose.onNodeWithContentDescription("Delete Read").performClick()
        compose.onNodeWithText("Deleted: Read").assertExists()
    }

    @Test
    fun `dragging moves an item with what is nested in it`() {
        var draft by mutableStateOf(ListDraft.of("Trip", "- [ ] Tent\n  - [ ] Pegs\n  - [ ] Poles\n- [ ] Map\n- [ ] Rope"))
        show { EditItemsScreen(draft, SaveStatus(), onChange = { draft = it }) {} }
        compose.onNodeWithContentDescription("Move Tent").performTouchInput { down(center) }
        repeat(12) {
            compose.onNodeWithContentDescription("Move Tent").performTouchInput { moveBy(Offset(0f, 8.dp.toPx())) }
            compose.waitForIdle()
        }
        screenshot("edit-dragging")
        compose.onNodeWithText("Pegs").assertDoesNotExist()
        compose.onNodeWithContentDescription("Move Tent").performTouchInput { up() }
        compose.waitForIdle()
        assertEquals(listOf("Map", "Tent", "Pegs", "Poles", "Rope"), draft.items.map { it.text })
        compose.onNodeWithText("Pegs").assertExists()
    }

    @Test
    fun `shows how often items were done`() {
        val items = listOf(
            ItemHistory(0u, "Stretch", DoneCount(5, 7), DoneCount(21, 30)),
            ItemHistory(1u, "Water the plants", DoneCount(7, 7), DoneCount(26, 30)),
            ItemHistory(2u, "Floss", DoneCount(0, 0), DoneCount(0, 0)),
        )
        show { HistoryScreen("Morning routine", items, null, onBack = {}) }
        screenshot("history")
        compose.onNodeWithText("21 of 30").assertExists()
        compose.onNodeWithText("Floss").assert(hasText("No days yet"))
    }

    @Test
    fun `tells which lists are not where one would expect`() {
        val lists = listOf(morning.copy(isShortcut = true), state.lists[1].copy(isOnWatch = false))
        showLists(state.copy(lists = lists))
        screenshot("lists-watch")
        compose.onNodeWithText("Opens with a swipe on the watch face").assertExists()
        compose.onNodeWithText("Only on the phone").assertExists()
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
        screenshot("watch-synced")
        compose.onNodeWithContentDescription("Copy package").assertDoesNotExist()
        compose.onNodeWithText("Setup steps").performClick()
        screenshot("watch")
        compose.onNodeWithContentDescription("Copy package").assertExists()
        compose.onNodeWithText("net.quinnmchugh.checklists").assertExists()
    }

    @Test
    fun `shows the setup steps until the watch has synced`() {
        show { WatchSetupScreen(WatchUi(), gadgetbridge = null, onUseOtherWatch = {}, onBack = {}) }
        compose.onNodeWithContentDescription("Copy package").assertExists()
    }
}
