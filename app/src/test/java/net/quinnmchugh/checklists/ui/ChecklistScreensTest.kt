package net.quinnmchugh.checklists.ui

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.glance.GlanceId
import androidx.glance.action.actionParametersOf
import java.io.File
import kotlinx.coroutines.runBlocking
import net.quinnmchugh.checklists.ChecklistApp
import net.quinnmchugh.checklists.data.FolderProvider
import net.quinnmchugh.checklists.widget.CheckAction
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

/** Uses the whole app with real files, but without a watch. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = "w411dp-h850dp-xhdpi")
class ChecklistScreensTest {
    @get:Rule
    val compose = createComposeRule()

    @get:Rule
    val temporary = TemporaryFolder()

    private lateinit var app: ChecklistApp

    private val restoration by lazy { StateRestorationTester(compose) }

    private fun file(name: String) = File(temporary.root, name)

    private fun waitForText(text: String) = compose.waitUntil(5000) {
        compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
    }

    @Before
    fun openApp() {
        // Without onCreate, which needs a part of Android that tests do not have
        app = ChecklistApp()
        val context = ReflectionHelpers.ClassParameter.from(Context::class.java, RuntimeEnvironment.getApplication())
        ReflectionHelpers.callInstanceMethod<Unit>(app, "attachBaseContext", context)
        app.settings.setFolder(FolderProvider.offer(temporary.root))
        file("Trip.md").writeText("- [ ] Tent\n- [ ] Map\n")
        val viewModel = ChecklistViewModel(app)
        restoration.setContent { ChecklistTheme { ChecklistScreens(viewModel) } }
        waitForText("Trip")
        compose.onNodeWithText("Trip").performClick()
        waitForText("Tent")
    }

    @Test
    fun `an edit survives a restart and is saved by going back`() {
        compose.onNodeWithContentDescription("Edit items").performClick()
        waitForText("Done")
        compose.onNodeWithText("Tent").performImeAction()
        compose.onNode(hasSetTextAction() and isFocused()).performTextInput("Stove")
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("Stove").assertExists()
        assertEquals("- [ ] Tent\n- [ ] Map\n", file("Trip.md").readText())
        compose.onNodeWithContentDescription("Back").performClick()
        waitForText("0 of 3 done")
        assertEquals("- [ ] Tent\n- [ ] Stove\n- [ ] Map\n", file("Trip.md").readText())
    }

    @Test
    fun `discarding changes leaves the file alone`() {
        compose.onNodeWithContentDescription("Edit items").performClick()
        waitForText("Done")
        compose.onNodeWithContentDescription("Delete Tent").performClick()
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Discard changes").performClick()
        compose.onNodeWithText("Discard").performClick()
        waitForText("0 of 2 done")
        assertEquals("- [ ] Tent\n- [ ] Map\n", file("Trip.md").readText())
    }

    @Test
    fun `a widget checks an item`() {
        val context = object : ContextWrapper(app) {
            override fun getApplicationContext() = app
        }
        val list = checkNotNull(ListUi.of(app.repository.overview.value, "Trip"))
        val parameters = actionParametersOf(
            CheckAction.LIST to "Trip",
            CheckAction.ITEM to list.items[1].key.id.toLong(),
            CheckAction.IS_CHECKED to true,
        )
        runBlocking { CheckAction().onAction(context, object : GlanceId {}, parameters) }
        waitForText("1 of 2 done")
        assertEquals("- [ ] Tent\n- [x] Map\n", file("Trip.md").readText())
    }

    @Test
    fun `clears a list on chosen days and shows its history`() {
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("History").assertDoesNotExist()
        compose.onNodeWithText("List settings").performClick()
        compose.onNodeWithText("Clear automatically").performClick()
        waitForText("Clear on")
        compose.onNodeWithText("Clear on").performClick()
        compose.onNodeWithText("Sunday").performScrollTo().performClick()
        compose.onNodeWithText("Set days").performClick()
        compose.waitUntil(5000) { "reset_days: [mon, tue, wed, thu, fri, sat]" in file("Trip.md").readText() }
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("History").performClick()
        waitForText("Nothing here yet. The first day appears after the list clears.")
    }

    @Test
    fun `asks which version to keep`() {
        compose.onNodeWithContentDescription("Edit items").performClick()
        waitForText("Done")
        compose.onNode(hasSetTextAction() and hasText("Tent")).performTextInput("Big ")
        file("Trip.md").writeText("- [ ] Other")
        compose.onNodeWithText("Done").performClick()
        waitForText("\"Trip\" has changed")
        assertEquals("- [ ] Other", file("Trip.md").readText())
        compose.onNodeWithText("Keep my version").performClick()
        waitForText("0 of 2 done")
        assertEquals(2, file("Trip.md").readLines().size)
    }

    @Test
    fun `adds an item and deletes the list`() {
        compose.onNodeWithText("Add item").performTextInput("Rope")
        compose.onNodeWithText("Rope").performImeAction()
        waitForText("0 of 3 done")
        assertEquals("- [ ] Tent\n- [ ] Map\n- [ ] Rope\n", file("Trip.md").readText())
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Delete list").performClick()
        compose.onNodeWithText("Delete").performClick()
        waitForText("No checklists here yet")
        assertEquals(false, file("Trip.md").exists())
    }
}
