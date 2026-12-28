package net.quinnmchugh.checklists.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import net.quinnmchugh.checklists.R
import net.quinnmchugh.checklists.core.History
import net.quinnmchugh.checklists.sync.SyncProblem

/**
 * What the person can do with an open list.
 *
 * @property onCheckedChange Checks or unchecks an item.
 * @property onAdd Adds an item. Returns whether that worked.
 * @property onUncheckAll Unchecks all items. Returns what [onCheckAgain] needs to undo this.
 * @property onRename Renames the list. Returns whether that worked.
 * @property onDelete Deletes the list. Returns whether that worked.
 */
class ListActions(
    val onBack: () -> Unit = {},
    val onCheckedChange: (ItemKey, Boolean) -> Unit = { _, _ -> },
    val onAdd: suspend (String) -> Boolean = { true },
    val onUncheckAll: suspend () -> Map<UInt, Long> = { emptyMap() },
    val onCheckAgain: (Map<UInt, Long>) -> Unit = {},
    val onEdit: () -> Unit = {},
    val onEditText: () -> Unit = {},
    val onOpenSettings: () -> Unit = {},
    val onRename: suspend (String) -> Boolean = { true },
    val onDelete: suspend () -> Boolean = { true },
)

private enum class ListDialog { RENAME, DELETE }

/**
 * Shows the items of one list.
 *
 * Args:
 *   list: The list.
 *   fileNames: The names of all files, which the list cannot take.
 *   problem: What keeps changes from being saved, or null.
 *   actions: What the person can do.
 */
@Composable
fun ListScreen(list: ListUi, fileNames: List<String>, problem: SyncProblem?, actions: ListActions) {
    val scope = rememberCoroutineScope()
    val scroll = rememberLazyListState()
    val snackbar = remember { SnackbarHostState() }
    var dialog by rememberSaveable { mutableStateOf<ListDialog?>(null) }
    var newItem by rememberSaveable { mutableStateOf("") }
    var addedItems by remember { mutableIntStateOf(0) }
    val notSaved = stringResource(R.string.not_saved)
    val unchecked = stringResource(R.string.unchecked_all)
    val undo = stringResource(R.string.undo)

    fun add(text: String, onAdded: () -> Unit = {}) {
        newItem = ""
        if (text.isBlank()) return onAdded()
        scope.launch {
            if (actions.onAdd(text)) {
                addedItems++
                onAdded()
            } else {
                // The text comes back, unless there is a newer one
                newItem = newItem.ifEmpty { text }
                snackbar.showSnackbar(notSaved)
            }
        }
    }

    fun uncheckAll() {
        scope.launch {
            val checked = actions.onUncheckAll()
            if (checked.isEmpty()) return@launch
            val result = snackbar.showSnackbar(unchecked, undo, duration = SnackbarDuration.Long)
            if (result == SnackbarResult.ActionPerformed) actions.onCheckAgain(checked)
        }
    }

    fun delete() {
        dialog = null
        scope.launch { if (!actions.onDelete()) snackbar.showSnackbar(notSaved) }
    }

    // An item that was typed but not added yet is not lost
    fun leave() = add(newItem, actions.onBack)

    BackHandler(onBack = ::leave)
    LaunchedEffect(addedItems) { if (addedItems > 0) scroll.animateScrollToItem(list.items.size) }
    Scaffold(
        topBar = {
            BackTopBar(list.name, ::leave) {
                IconButton(onClick = { add(newItem, actions.onEdit) }) {
                    Icon(painterResource(R.drawable.ic_edit), contentDescription = stringResource(R.string.edit_items))
                }
                ListMenu(
                    listOfNotNull(
                        (R.string.uncheck_all to ::uncheckAll).takeIf { list.checkedCount > 0 },
                        R.string.list_settings to actions.onOpenSettings,
                        R.string.rename to { dialog = ListDialog.RENAME },
                        R.string.edit_as_text to { add(newItem, actions.onEditText) },
                        R.string.delete_list to { dialog = ListDialog.DELETE },
                    ),
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
            ProblemBanner(problem)
            LazyColumn(Modifier.weight(1f), scroll, PaddingValues(vertical = 8.dp)) {
                item { ListProgress(list, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
                items(list.items, key = { it.key.id.toInt() }) { item ->
                    ItemRow(item, onCheckedChange = { actions.onCheckedChange(item.key, it) })
                }
            }
            NewItemField(newItem, onChange = { newItem = it }, onAdd = ::add)
        }
    }

    when (dialog) {
        ListDialog.RENAME -> NameDialog(
            texts = NameDialogTexts(
                title = stringResource(R.string.rename_title),
                confirm = stringResource(R.string.rename),
                note = stringResource(R.string.rename_note, History.FILE_NAME).takeIf { list.resetTime != null },
            ),
            initial = list.name,
            taken = fileNames - list.name,
            onCancel = { dialog = null },
            onConfirm = { name -> (name == list.name || actions.onRename(name)).also { if (it) dialog = null } },
        )
        ListDialog.DELETE -> DeleteDialog(
            title = stringResource(R.string.delete_title, list.name),
            text = stringResource(R.string.delete_list_text, "${list.name}.md", History.FILE_NAME),
            onCancel = { dialog = null },
            onDelete = ::delete,
        )
        null -> Unit
    }
}

@Composable
private fun ListMenu(entries: List<Pair<Int, () -> Unit>>) {
    var isOpen by remember { mutableStateOf(false) }
    IconButton(onClick = { isOpen = true }) {
        Icon(painterResource(R.drawable.ic_more), contentDescription = stringResource(R.string.more))
    }
    DropdownMenu(isOpen, onDismissRequest = { isOpen = false }) {
        entries.forEach { (@StringRes label, action) ->
            DropdownMenuItem(
                text = { Text(stringResource(label)) },
                onClick = {
                    isOpen = false
                    action()
                },
            )
        }
    }
}

/** Adds items without opening the editor. It stays below the items, so that it is always in reach. */
@Composable
private fun NewItemField(text: String, onChange: (String) -> Unit, onAdd: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextField(
            value = text,
            // A line break comes from the Enter key or a pasted list
            onValueChange = { if ('\n' in it) onAdd(it.trim()) else onChange(it) },
            modifier = Modifier.weight(1f),
            // A label stays visible while someone types, unlike a placeholder
            label = { Text(stringResource(R.string.add_item)) },
            leadingIcon = { Icon(painterResource(R.drawable.ic_add), contentDescription = null) },
            keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onAdd(text) }),
            maxLines = 4,
        )
        if (text.isNotBlank()) {
            TextButton(onClick = { onAdd(text) }, Modifier.padding(start = 8.dp)) { Text(stringResource(R.string.add)) }
        }
    }
}

@Composable
private fun ItemRow(item: ItemUi, onCheckedChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(item.isChecked, role = Role.Checkbox, onValueChange = onCheckedChange)
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The whole row reacts to touch
        Checkbox(item.isChecked, onCheckedChange = null)
        // Checked items step back, so that the others stand out
        val color = if (item.isChecked) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
        Text(item.text, color = color, style = MaterialTheme.typography.bodyLarge)
    }
}
