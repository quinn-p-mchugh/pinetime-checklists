package net.quinnmchugh.checklists.widget

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.appwidget.AppWidgetHostView
import android.widget.ListView
import android.widget.TextView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.ExperimentalGlanceRemoteViewsApi
import androidx.glance.appwidget.GlanceRemoteViews
import java.io.File
import kotlinx.coroutines.test.runTest
import net.quinnmchugh.checklists.ui.ItemKey
import net.quinnmchugh.checklists.ui.ItemUi
import net.quinnmchugh.checklists.ui.ListUi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/** Set SCREENSHOTS to a folder to save a picture of each widget. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = "w411dp-h850dp-xhdpi")
class ChecklistWidgetTest {
    @get:Rule
    val compose = createComposeRule()

    private val dailies = ListUi(
        "Dailies",
        listOf(
            ItemUi(ItemKey("Dailies", 1u), "Stretch", isChecked = true),
            ItemUi(ItemKey("Dailies", 2u), "Water the plants on the balcony and in the kitchen", isChecked = false),
            ItemUi(ItemKey("Dailies", UInt.MAX_VALUE), "Fertilizer", isChecked = false, depth = 1),
            ItemUi(ItemKey("Dailies", 4u), "Floss", isChecked = false, heading = "Evening"),
        ),
    )

    /** Draws the widget the way a launcher does. */
    @OptIn(ExperimentalGlanceRemoteViewsApi::class)
    private suspend fun show(list: ListUi?, screenshot: String): View {
        val context = RuntimeEnvironment.getApplication()
        val size = DpSize(280.dp, 320.dp)
        val views = GlanceRemoteViews().compose(context, size) { WidgetContent(list) }.remoteViews
        // Android fills lists only inside this view
        val parent = AppWidgetHostView(context)
        parent.addView(views.apply(context, parent))
        val density = context.resources.displayMetrics.density
        val width = (size.width.value * density).toInt()
        val height = (size.height.value * density).toInt()
        repeat(2) {
            parent.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
            )
            parent.layout(0, 0, width, height)
            ShadowLooper.idleMainLooper()
        }
        // Skips the animation of the check marks
        parent.jumpDrawablesToCurrentState()
        System.getenv("SCREENSHOTS")?.let { folder ->
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            parent.draw(Canvas(bitmap))
            File(folder, "$screenshot.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        return parent
    }

    private fun View.all(): List<View> =
        listOf(this) + if (this is ViewGroup) (0 until childCount).flatMap { getChildAt(it).all() } else emptyList()

    private fun View.texts() = all().filterIsInstance<TextView>().map { it.text.toString() }.filter { it.isNotEmpty() }

    @Test
    fun `shows the items of a list`() = runTest {
        val view = show(dailies, "widget")
        assertEquals(
            listOf("Dailies", "Uncategorized", "Stretch", "Water the plants on the balcony and in the kitchen", "Fertilizer", "Evening", "Floss"),
            view.texts(),
        )
        val boxes = view.all().filterIsInstance<CheckBox>()
        assertEquals(listOf(true, false, false, false), boxes.map { it.isChecked })
        assertEquals(1, view.all().filterIsInstance<ListView>().size)
    }

    @Test
    @Config(qualifiers = "+night", fontScale = 2f)
    fun `shows large text in dark mode`() = runTest {
        assertTrue("Stretch" in show(dailies, "widget-dark-large").texts())
    }

    @Test
    fun `explains why it shows no items`() = runTest {
        assertTrue(show(null, "widget-gone").texts().any { it.startsWith("This list is not there anymore") })
        val done = dailies.copy(items = dailies.items.map { it.copy(isChecked = true) }, hidesChecked = true)
        assertTrue("All done" in show(done, "widget-done").texts())
    }

    @Test
    fun `asks which list to show`() {
        var chosen = ""
        compose.setContent { ChooseListScreen(listOf("Dailies", "Trip"), isLoaded = true, onBack = {}) { chosen = it } }
        compose.onNodeWithText("Which list should the widget show?").assertIsDisplayed()
        compose.onNodeWithText("Trip").performClick()
        assertEquals("Trip", chosen)
    }
}
