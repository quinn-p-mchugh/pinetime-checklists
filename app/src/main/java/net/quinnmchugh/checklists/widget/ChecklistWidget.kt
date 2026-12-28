package net.quinnmchugh.checklists.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.CheckBox
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.components.Scaffold
import androidx.glance.appwidget.components.TitleBar
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import net.quinnmchugh.checklists.ChecklistApp
import net.quinnmchugh.checklists.R
import net.quinnmchugh.checklists.core.InlineMarkdown
import net.quinnmchugh.checklists.ui.ItemUi
import net.quinnmchugh.checklists.ui.ListRow
import net.quinnmchugh.checklists.ui.ListUi
import net.quinnmchugh.checklists.ui.MainActivity
import net.quinnmchugh.checklists.ui.indentOf
import net.quinnmchugh.checklists.ui.sectionName

/** Shows one list on the home screen, where its items can be checked. */
class ChecklistWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val app = ChecklistApp.of(context)
        val widget = GlanceAppWidgetManager(context).getAppWidgetId(id)
        // Android may have started the app only for this
        if (!app.repository.overview.value.isLoaded) app.sync.refresh()
        provideContent {
            val overview by app.repository.overview.collectAsState()
            WidgetContent(ListUi.of(overview, overview.widgetLists[widget]))
        }
    }

    override suspend fun onDelete(context: Context, glanceId: GlanceId) {
        val widget = GlanceAppWidgetManager(context).getAppWidgetId(glanceId)
        ChecklistApp.of(context).sync.forgetWidgets(setOf(widget))
    }
}

/** Receives Android's requests to update widgets. */
class ChecklistWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ChecklistWidget()
}

/** Checks or unchecks an item from a widget. */
class CheckAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val list = parameters[LIST] ?: return
        val item = parameters[ITEM]?.toUInt() ?: return
        val isChecked = parameters[IS_CHECKED] ?: return
        ChecklistApp.of(context).sync.setChecked(list, item, isChecked)
    }

    companion object {
        val LIST = ActionParameters.Key<String>("list")
        val ITEM = ActionParameters.Key<Long>("item")
        val IS_CHECKED = ActionParameters.Key<Boolean>("isChecked")
    }
}

/**
 * The content of a widget.
 *
 * Args:
 *   list: The list, or null if it does not exist anymore.
 */
@Composable
fun WidgetContent(list: ListUi?) = GlanceTheme {
    val context = LocalContext.current
    val open = actionStartActivity(MainActivity.intent(context, list?.name))
    Scaffold(
        titleBar = {
            TitleBar(
                startIcon = ImageProvider(R.drawable.ic_check),
                title = list?.name ?: context.getString(R.string.app_name),
                modifier = GlanceModifier.clickable(open),
            )
        },
    ) {
        when {
            list == null -> Message(context.getString(R.string.widget_gone), GlanceModifier.clickable(open))
            list.items.isEmpty() -> Message(context.getString(R.string.no_items), GlanceModifier.clickable(open))
            list.shownItems.isEmpty() -> Message(context.getString(R.string.widget_all_done), GlanceModifier.clickable(open))
            else -> LazyColumn {
                items(list.rows, itemId = ::idOf) { row ->
                    when (row) {
                        is ListRow.Heading -> Heading(sectionName(context.resources, row.text))
                        is ListRow.Item -> Item(row.item)
                    }
                }
            }
        }
    }
}

/** Returns what identifies a row while the list changes. */
private fun idOf(row: ListRow): Long = when (row) {
    // Behind all item IDs, which have 32 bits
    is ListRow.Heading -> (1L shl 32) + row.first.id.toLong()
    is ListRow.Item -> row.item.key.id.toLong()
}

@Composable
private fun Message(text: String, modifier: GlanceModifier = GlanceModifier) {
    Text(
        text,
        modifier.fillMaxWidth().padding(vertical = 8.dp),
        TextStyle(GlanceTheme.colors.onSurface, 16.sp),
    )
}

@Composable
private fun Heading(text: String) {
    Text(
        text,
        GlanceModifier.fillMaxWidth().padding(top = 12.dp),
        TextStyle(GlanceTheme.colors.primary, 14.sp, FontWeight.Medium),
    )
}

@Composable
private fun Item(item: ItemUi) {
    val parameters = actionParametersOf(
        CheckAction.LIST to item.key.list,
        CheckAction.ITEM to item.key.id.toLong(),
        CheckAction.IS_CHECKED to !item.isChecked,
    )
    val color = if (item.isChecked) GlanceTheme.colors.onSurfaceVariant else GlanceTheme.colors.onSurface
    CheckBox(
        checked = item.isChecked,
        onCheckedChange = actionRunCallback<CheckAction>(parameters),
        // Tall enough to tap without hitting the next one
        modifier = GlanceModifier.fillMaxWidth().padding(start = indentOf(item.depth), top = 12.dp, bottom = 12.dp),
        // Widgets cannot style a part of a text
        text = InlineMarkdown(item.text).plain,
        style = TextStyle(color, 16.sp),
        maxLines = 3,
    )
}
