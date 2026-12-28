package net.quinnmchugh.checklists.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import net.quinnmchugh.checklists.ChecklistApp
import net.quinnmchugh.checklists.R
import net.quinnmchugh.checklists.ui.BackTopBar
import net.quinnmchugh.checklists.ui.ChecklistTheme
import net.quinnmchugh.checklists.ui.readableWidth

/** Asks which list a widget shows. Android opens it when someone adds a widget or changes its settings. */
class WidgetSetupActivity : ComponentActivity() {
    private val app get() = ChecklistApp.of(this)
    private val widget by lazy {
        intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Without a choice, Android does not add the widget
        setResult(RESULT_CANCELED, resultIntent())
        if (widget == AppWidgetManager.INVALID_APPWIDGET_ID) return finish()

        enableEdgeToEdge()
        app.scope.launch { app.sync.refresh() }
        setContent {
            val overview by app.repository.overview.collectAsStateWithLifecycle()
            ChecklistTheme {
                ChooseListScreen(overview.lists.map { it.name }, overview.isLoaded, onBack = ::finish, onChoose = ::choose)
            }
        }
    }

    private fun choose(list: String) {
        lifecycleScope.launch {
            // Goes on even if the screen closes
            app.scope.async {
                app.sync.setWidgetList(widget, list)
                val id = GlanceAppWidgetManager(app).getGlanceIdBy(widget)
                ChecklistWidget().update(app, id)
            }.await()
            setResult(RESULT_OK, resultIntent())
            finish()
        }
    }

    private fun resultIntent() = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widget)
}

/**
 * Lets someone choose a list.
 *
 * Args:
 *   lists: The names of the lists.
 *   isLoaded: Whether the app has read the files.
 *   onBack: Leaves the screen without a choice.
 *   onChoose: Takes the chosen list.
 */
@Composable
fun ChooseListScreen(lists: List<String>, isLoaded: Boolean, onBack: () -> Unit, onChoose: (String) -> Unit) {
    Scaffold(topBar = { BackTopBar(stringResource(R.string.widget_choose), onBack) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).readableWidth()) {
            if (isLoaded && lists.isEmpty()) Text(stringResource(R.string.widget_no_lists), Modifier.padding(16.dp))
            LazyColumn {
                items(lists) { name ->
                    Text(
                        name,
                        Modifier
                            .fillMaxWidth()
                            .clickable(role = Role.Button) { onChoose(name) }
                            .heightIn(min = 56.dp)
                            .wrapContentHeight(Alignment.CenterVertically)
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            }
        }
    }
}
