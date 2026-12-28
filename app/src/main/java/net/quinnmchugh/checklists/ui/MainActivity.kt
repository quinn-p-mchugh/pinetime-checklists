package net.quinnmchugh.checklists.ui

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import net.quinnmchugh.checklists.ChecklistApp

/** The only window of the app. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val factory = viewModelFactory { initializer { ChecklistViewModel(ChecklistApp.of(this@MainActivity)) } }
        setContent {
            ChecklistTheme { ChecklistScreens(viewModel(factory = factory)) }
        }
    }
}

/** Shows the watch setup, the open list, or all lists. */
@Composable
private fun ChecklistScreens(viewModel: ChecklistViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var openList by rememberSaveable { mutableStateOf<String?>(null) }
    // Kept here, so that going back from a list returns to the same place
    val listsScroll = rememberLazyListState()
    var isWatchSetupOpen by rememberSaveable { mutableStateOf(false) }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        uri?.let(viewModel::chooseFolder)
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refresh() }

    val list = state.lists.firstOrNull { it.name == openList }
    BackHandler(enabled = isWatchSetupOpen || list != null) {
        if (isWatchSetupOpen) isWatchSetupOpen = false else openList = null
    }
    when {
        isWatchSetupOpen -> WatchSetupScreen(
            watch = state.watch,
            gadgetbridge = viewModel.gadgetbridgeIntent(),
            onUseOtherWatch = viewModel::useOtherWatch,
            onBack = { isWatchSetupOpen = false },
        )
        list != null -> ListScreen(
            list = list,
            problem = state.problem,
            onBack = { openList = null },
            onCheckedChange = viewModel::setChecked,
            onResetTimeChange = { viewModel.setResetTime(list.name, it) },
        )
        else -> ListsScreen(
            state = state,
            scroll = listsScroll,
            onChooseFolder = { folderPicker.launch(null) },
            onRefresh = viewModel::refresh,
            onOpenList = { openList = it },
            onOpenWatchSetup = { isWatchSetupOpen = true },
        )
    }
}
