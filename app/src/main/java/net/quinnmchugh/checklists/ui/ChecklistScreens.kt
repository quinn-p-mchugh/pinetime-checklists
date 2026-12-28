package net.quinnmchugh.checklists.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import net.quinnmchugh.checklists.R
import net.quinnmchugh.checklists.core.ItemHistory
import net.quinnmchugh.checklists.core.ListDraft
import net.quinnmchugh.checklists.core.SaveResult
import net.quinnmchugh.checklists.sync.SyncProblem

private enum class Page { LISTS, ORDER, WATCH_SETUP, LIST, LIST_SETTINGS, HISTORY }

/** The pages that open from a list. */
private val PAGES_OF_LIST = setOf(Page.LIST_SETTINGS, Page.HISTORY)

/**
 * Shows the page that is open. Unsaved changes survive when Android closes the app in the background.
 *
 * Args:
 *   viewModel: Connects the screens to the rest of the app.
 *   requestedList: A list to open because someone tapped a widget, or null.
 *   onListOpened: Is called once that list is open.
 */
@Composable
fun ChecklistScreens(viewModel: ChecklistViewModel, requestedList: String? = null, onListOpened: () -> Unit = {}) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var page by rememberSaveable { mutableStateOf(Page.LISTS) }
    var openList by rememberSaveable { mutableStateOf<String?>(null) }
    var isNaming by rememberSaveable { mutableStateOf(false) }
    val itemsDraft = rememberDraft(ListDraft.serializer())
    val textDraft = rememberDraft(TextDraft.serializer())
    // Kept here, so that going back from a list returns to the same place
    val listsScroll = rememberLazyListState()
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        uri?.let(viewModel::chooseFolder)
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refresh() }

    fun open(list: String) {
        openList = list
        page = Page.LIST
    }

    LaunchedEffect(requestedList) {
        requestedList?.let(::open)
        onListOpened()
    }

    val list = state.lists.firstOrNull { it.name == openList }
    // A list can disappear while it is open, because someone deleted its file
    val shownPage = if (list == null && (page == Page.LIST || page in PAGES_OF_LIST)) Page.LISTS else page
    BackHandler(enabled = shownPage != Page.LISTS) { page = if (page in PAGES_OF_LIST) Page.LIST else Page.LISTS }

    when {
        itemsDraft.value != null -> ItemsEditor(viewModel, itemsDraft, state.problem)
        textDraft.value != null -> TextEditor(viewModel, textDraft, state.problem)
        shownPage == Page.WATCH_SETUP -> WatchSetupScreen(
            watch = state.watch,
            gadgetbridge = viewModel.gadgetbridgeIntent(),
            onUseOtherWatch = viewModel::useOtherWatch,
            onBack = { page = Page.LISTS },
        )
        shownPage == Page.ORDER -> OrderScreen(
            lists = state.lists.map { it.name },
            order = state.order,
            onChange = viewModel::setOrder,
            onBack = { page = Page.LISTS },
        )
        list != null && shownPage == Page.LIST_SETTINGS -> ListSettingsScreen(
            list = list,
            shortcutList = state.lists.firstOrNull { it.isShortcut }?.name,
            problem = state.problem,
            onBack = { page = Page.LIST },
            onResetChange = { viewModel.setReset(list.name, it) },
            onWatchChange = { viewModel.setOnWatch(list.name, it) },
            onShortcutChange = { viewModel.setShortcut(if (it) list.name else null) },
        )
        list != null && shownPage == Page.HISTORY -> {
            var history by remember { mutableStateOf<List<ItemHistory>?>(null) }
            LaunchedEffect(list.name) { history = viewModel.historyOf(list.name) }
            HistoryScreen(list.name, history, state.problem, onBack = { page = Page.LIST })
        }
        list != null && shownPage == Page.LIST -> ListScreen(
            list = list,
            fileNames = state.fileNames,
            problem = state.problem,
            actions = ListActions(
                onBack = { page = Page.LISTS },
                onCheckedChange = viewModel::setChecked,
                onHidesCheckedChange = { viewModel.setHidesChecked(list.name, it) },
                onOpenHistory = { page = Page.HISTORY },
                onAdd = { viewModel.addItem(list.name, it) },
                onUncheckAll = { viewModel.uncheckAll(list.name) },
                onCheckAgain = { viewModel.checkAgain(list.name, it) },
                onEdit = {
                    scope.launch { viewModel.textOf(list.name)?.let { itemsDraft.value = ListDraft.of(list.name, it) } }
                },
                onEditText = {
                    scope.launch { viewModel.textOf(list.name)?.let { textDraft.value = TextDraft(list.name, it, it) } }
                },
                onOpenSettings = { page = Page.LIST_SETTINGS },
                // These run in the scope of this function, because the screen of a list closes once its name is gone
                onRename = { name ->
                    scope.async { viewModel.renameList(list.name, name)?.also(::open) != null }.await()
                },
                onDelete = {
                    scope.async { viewModel.deleteList(list.name).also { if (it) page = Page.LISTS } }.await()
                },
            ),
        )
        else -> ListsScreen(
            state = state,
            scroll = listsScroll,
            onChooseFolder = { folderPicker.launch(null) },
            onRefresh = viewModel::refresh,
            onOpenList = ::open,
            onOpenWatchSetup = { page = Page.WATCH_SETUP },
            onOpenOrder = { page = Page.ORDER },
            onNewList = { isNaming = true },
        )
    }

    if (isNaming) {
        NameDialog(
            texts = NameDialogTexts(stringResource(R.string.new_list), stringResource(R.string.create)),
            initial = "",
            taken = state.fileNames,
            onCancel = { isNaming = false },
            onConfirm = { name ->
                val created = viewModel.createList(name)
                if (created != null) {
                    isNaming = false
                    open(created)
                    itemsDraft.value = ListDraft.of(created, "").withNewItem().first
                }
                created != null
            },
        )
    }
}

@Composable
private fun ItemsEditor(viewModel: ChecklistViewModel, state: MutableState<ListDraft?>, problem: SyncProblem?) {
    val draft = state.value ?: return
    Saving(draft.list, problem, save = { viewModel.saveItems(draft, it) }, onClose = { state.value = null }) { status, save ->
        EditItemsScreen(draft, status, onChange = { state.value = it }, onDiscard = { state.value = null }) {
            if (draft.isUnchanged) state.value = null else save()
        }
    }
}

@Composable
private fun TextEditor(viewModel: ChecklistViewModel, state: MutableState<TextDraft?>, problem: SyncProblem?) {
    val draft = state.value ?: return
    // These read the state again, because the last key press can be newer than the screen
    Saving(
        draft.list,
        problem,
        save = { viewModel.saveText(state.value ?: draft, it) },
        onClose = { state.value = null },
    ) { status, save ->
        EditTextScreen(
            draft,
            status,
            // A late change must not open the editor again
            onChange = { if (state.value != null) state.value = it },
            onDiscard = { state.value = null },
        ) {
            if (state.value?.let { it.text == it.source } != false) state.value = null else save()
        }
    }
}

/**
 * Saves an edited list, and asks what to do if another app changed the file in the meantime.
 *
 * Args:
 *   list: The name of the list.
 *   problem: What keeps changes from being saved, or null.
 *   save: Saves the changes. The argument tells whether to replace the changes of others.
 *   onClose: Closes the editor.
 *   content: The editor. It gets the result of the last attempt, and a function that saves.
 */
@Composable
private fun Saving(
    list: String,
    problem: SyncProblem?,
    save: suspend (replacesOthers: Boolean) -> SaveResult?,
    onClose: () -> Unit,
    content: @Composable (status: SaveStatus, save: () -> Unit) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var isSaving by remember { mutableStateOf(false) }
    var hasFailed by remember { mutableStateOf(false) }
    var hasConflict by rememberSaveable { mutableStateOf(false) }

    fun start(replacesOthers: Boolean) {
        if (isSaving) return
        isSaving = true
        hasConflict = false
        scope.launch {
            val result = save(replacesOthers)
            isSaving = false
            hasFailed = result == null
            hasConflict = result == SaveResult.CONFLICT
            if (result == SaveResult.SAVED) onClose()
        }
    }

    content(SaveStatus(problem, hasFailed)) { start(replacesOthers = false) }
    if (hasConflict) {
        ConflictDialog(
            list,
            onKeepMine = { start(replacesOthers = true) },
            onKeepOther = onClose,
            onCancel = { hasConflict = false },
        )
    }
}

/** Remembers what someone is editing, or null while the editor is closed. */
@Composable
private fun <T : Any> rememberDraft(serializer: KSerializer<T>): MutableState<T?> = rememberSaveable(
    stateSaver = Saver(
        save = { draft -> draft?.let { Json.encodeToString(serializer, it) } },
        restore = { Json.decodeFromString(serializer, it) },
    ),
) { mutableStateOf(null) }
