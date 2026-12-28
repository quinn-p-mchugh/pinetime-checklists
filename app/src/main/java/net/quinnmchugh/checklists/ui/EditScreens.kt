package net.quinnmchugh.checklists.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import kotlinx.serialization.Serializable
import net.quinnmchugh.checklists.R
import net.quinnmchugh.checklists.core.DraftItem
import net.quinnmchugh.checklists.core.ListDraft
import net.quinnmchugh.checklists.core.WatchContent
import net.quinnmchugh.checklists.core.WatchText
import net.quinnmchugh.checklists.sync.SyncProblem
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/**
 * The whole text of a list while someone edits it.
 *
 * @property source The text of the file when the editing started.
 */
@Serializable
data class TextDraft(val list: String, val source: String, val text: String)

/**
 * What happened when the changes were last saved.
 *
 * @property problem A problem that keeps the app from saving anything.
 * @property hasFailed Whether the changes are not saved for another reason.
 */
data class SaveStatus(val problem: SyncProblem? = null, val hasFailed: Boolean = false)

/**
 * Edits the items of a list.
 *
 * Args:
 *   draft: The items.
 *   status: Why the changes could not be saved, if so.
 *   onChange: Takes the changed items.
 *   onDiscard: Leaves the screen without saving.
 *   onSave: Saves them and leaves the screen. Going back does the same.
 */
@Composable
fun EditItemsScreen(
    draft: ListDraft,
    status: SaveStatus,
    onChange: (ListDraft) -> Unit,
    onDiscard: () -> Unit = {},
    onSave: () -> Unit,
) {
    val scroll = rememberLazyListState()
    // A new list starts with an empty item, ready for typing
    var focusKey by rememberSaveable { mutableStateOf(draft.items.singleOrNull()?.takeIf { it.text.isEmpty() }?.key) }
    val snackbar = remember { SnackbarHostState() }
    var beforeDeletion by remember { mutableStateOf<ListDraft?>(null) }
    // While an item is dragged, those nested in it are hidden, because they move with it
    var draggedKey by remember { mutableStateOf<Int?>(null) }
    val currentDraft by rememberUpdatedState(draft)
    var isAskingAboutEmptied by rememberSaveable { mutableStateOf(false) }

    fun change(result: Pair<ListDraft, Int>, oldKey: Int?) {
        onChange(result.first)
        if (result.second != oldKey) focusKey = result.second
    }

    fun leave() {
        if (draft.emptiedItems.isEmpty()) onSave() else isAskingAboutEmptied = true
    }

    fun delete(item: DraftItem) {
        // Nothing is lost with a new item that has no text yet
        if (item.index != null || item.text.isNotBlank()) beforeDeletion = draft
        onChange(draft.without(item.key))
    }

    OfferUndo(draft, beforeDeletion, snackbar, onUndo = { onChange(currentDraft.withItemsOf(it)) }) { beforeDeletion = null }
    ScrollToNewItem(draft, focusKey, scroll)
    EditorScaffold(draft.list, status, !draft.isUnchanged, snackbar, onDiscard, onDone = ::leave) {
        val reorder = rememberReorderableLazyListState(scroll) { from, to ->
            val key = from.key as? Int ?: return@rememberReorderableLazyListState
            val target = to.key as? Int ?: return@rememberReorderableLazyListState
            onChange(currentDraft.dragged(key, target))
        }
        val nested = draggedKey?.let(draft::nestedIn).orEmpty()
        val rows = draft.items.filter { it.key !in nested }
        LazyColumn(Modifier.weight(1f), scroll, PaddingValues(vertical = 8.dp)) {
            rows.forEachIndexed { index, item ->
                if (item.section != (rows.getOrNull(index - 1)?.section ?: 0) && item.heading != null) {
                    item(key = "heading ${item.section}") { SectionHeading(item.heading) }
                }
                item(key = item.key) { ReorderableItem(reorder, key = item.key) { isDragging ->
                    Surface(shadowElevation = if (isDragging) 4.dp else 0.dp) {
                        EditRow(
                            item = item,
                            handle = { name ->
                                val moves = movesOf(draft, item.key, onChange)
                                if (moves.isEmpty()) {
                                    Spacer(Modifier.size(48.dp))
                                } else {
                                    MoveHandle(
                                        name,
                                        moves,
                                        Modifier.draggableHandle(
                                            onDragStarted = { draggedKey = item.key },
                                            onDragStopped = { draggedKey = null },
                                        ),
                                    )
                                }
                            },
                            needsFocus = focusKey == item.key,
                            onFocused = { focusKey = null },
                            onTextChange = { change(draft.withText(item.key, it), item.key) },
                            onNext = { change(draft.withNewItem(item.key), item.key) },
                            onDelete = { delete(item) },
                        )
                    }
                } }
            }
            item {
                TextButton(onClick = { change(draft.withNewItem(), null) }, Modifier.padding(horizontal = 4.dp)) {
                    Icon(painterResource(R.drawable.ic_add), contentDescription = null)
                    Text(stringResource(R.string.add_item), Modifier.padding(start = 8.dp))
                }
            }
        }
    }

    if (isAskingAboutEmptied) {
        val count = draft.emptiedItems.size
        DeleteDialog(
            title = pluralStringResource(R.plurals.delete_emptied_title, count, count),
            text = draft.emptiedItems.joinToString("\n") { draft.originalText(it) },
            onCancel = { isAskingAboutEmptied = false },
        ) {
            isAskingAboutEmptied = false
            onSave()
        }
    }
}

/**
 * Offers to bring a deleted item back until someone deletes, adds, or moves another one.
 *
 * Args:
 *   draft: The items now.
 *   beforeDeletion: The items before the last deletion, or null if there is nothing to undo.
 *   snackbar: Shows the offer.
 *   onUndo: Takes the earlier items.
 *   onEnd: Forgets the deletion.
 */
@Composable
private fun OfferUndo(
    draft: ListDraft,
    beforeDeletion: ListDraft?,
    snackbar: SnackbarHostState,
    onUndo: (ListDraft) -> Unit,
    onEnd: () -> Unit,
) {
    val undo = stringResource(R.string.undo)
    val resources = LocalResources.current
    val keys = draft.items.map { it.key }
    LaunchedEffect(keys) {
        val earlier = beforeDeletion ?: return@LaunchedEffect
        onEnd()
        val deleted = earlier.items.first { it.key !in keys }
        val message = resources.getString(R.string.deleted_name, deleted.text.ifBlank { earlier.originalText(deleted) })
        val result = snackbar.showSnackbar(message, undo, duration = SnackbarDuration.Long)
        if (result == SnackbarResult.ActionPerformed) onUndo(earlier)
    }
}

/** Brings the item that gets the focus onto the screen, because a row outside of it cannot have the focus. */
@Composable
private fun ScrollToNewItem(draft: ListDraft, focusKey: Int?, scroll: LazyListState) {
    LaunchedEffect(focusKey) {
        val index = draft.items.indexOfFirst { it.key == focusKey }
        val isVisible = scroll.layoutInfo.visibleItemsInfo.any { it.key == focusKey }
        // Headings are rows too
        val headings = draft.items.take(index + 1).filter { it.heading != null }.distinctBy { it.section }.size
        if (index > 0 && !isVisible) scroll.scrollToItem(index + headings - 1)
    }
}

private fun movesOf(draft: ListDraft, key: Int, onChange: (ListDraft) -> Unit): List<Pair<Int, () -> Unit>> =
    listOf(R.string.move_up to draft.movedUp(key), R.string.move_down to draft.movedDown(key))
        .mapNotNull { (label, moved) -> moved?.let { label to { onChange(it) } } }

@Composable
private fun EditRow(
    item: DraftItem,
    handle: @Composable (name: String) -> Unit,
    needsFocus: Boolean,
    onFocused: () -> Unit,
    onTextChange: (String) -> Unit,
    onNext: () -> Unit,
    onDelete: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    // The cursor starts after the text, so that typing goes on there after a list is pasted
    var field by remember { mutableStateOf(TextFieldValue(item.text, TextRange(item.text.length))) }
    if (field.text != item.text) field = TextFieldValue(item.text, TextRange(item.text.length))
    LaunchedEffect(needsFocus) {
        if (needsFocus) {
            focus.requestFocus()
            onFocused()
        }
    }
    val name = item.text.ifBlank { stringResource(R.string.empty_item) }
    val isCut = WatchText.convert(item.text, Int.MAX_VALUE).length > WatchContent.MAX_TEXT_LENGTH
    Row(
        Modifier.fillMaxWidth().padding(start = indentOf(item.depth)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        handle(name)
        TextField(
            value = field,
            onValueChange = {
                val isTyping = it.text != field.text
                field = it
                if (isTyping) onTextChange(it.text)
            },
            modifier = Modifier.weight(1f).focusRequester(focus),
            placeholder = { Text(stringResource(R.string.item)) },
            supportingText = if (isCut) {
                { Text(stringResource(R.string.item_cut, WatchContent.MAX_TEXT_LENGTH)) }
            } else {
                null
            },
            keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
            keyboardActions = KeyboardActions(onNext = { onNext() }),
            colors = plainFieldColors(),
        )
        IconButton(onClick = onDelete) {
            Icon(painterResource(R.drawable.ic_delete), contentDescription = stringResource(R.string.delete_name, name))
        }
    }
}

/** Edits the whole text of a list. The parameters are like those of [EditItemsScreen]. */
@Composable
fun EditTextScreen(
    draft: TextDraft,
    status: SaveStatus,
    onChange: (TextDraft) -> Unit,
    onDiscard: () -> Unit = {},
    onSave: () -> Unit,
) {
    val snackbar = remember { SnackbarHostState() }
    EditorScaffold(draft.list, status, draft.text != draft.source, snackbar, onDiscard, onDone = onSave) {
        TextField(
            value = draft.text,
            onValueChange = { onChange(draft.copy(text = it)) },
            modifier = Modifier.fillMaxWidth().weight(1f),
            textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace),
            label = { Text(stringResource(R.string.markdown_text)) },
            colors = plainFieldColors(),
        )
    }
}

/** Colors for a text field without a background. The line below still shows which one has the focus. */
@Composable
fun plainFieldColors() = TextFieldDefaults.colors(
    focusedContainerColor = Color.Transparent,
    unfocusedContainerColor = Color.Transparent,
)

/**
 * The frame around an editor.
 *
 * Args:
 *   title: The name of the list.
 *   status: Why the changes could not be saved, if so.
 *   hasChanges: Whether there is something to discard.
 *   snackbar: Shows short messages.
 *   onDiscard: Leaves without saving, after the person has confirmed it.
 *   onDone: Saves and leaves.
 *   content: The editor.
 */
@Composable
private fun EditorScaffold(
    title: String,
    status: SaveStatus,
    hasChanges: Boolean,
    snackbar: SnackbarHostState,
    onDiscard: () -> Unit,
    onDone: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    var isAskingToDiscard by rememberSaveable { mutableStateOf(false) }
    BackHandler(onBack = onDone)
    Scaffold(
        topBar = {
            BackTopBar(title, onDone) {
                TextButton(onClick = onDone) { Text(stringResource(R.string.done)) }
                if (hasChanges) OverflowMenu(listOf(R.string.discard_changes to { isAskingToDiscard = true }))
            }
        },
        snackbarHost = { SnackbarHost(snackbar, Modifier.imePadding()) },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding().readableWidth(),
            Arrangement.Top,
        ) {
            ProblemBanner(status.problem)
            if (status.hasFailed && status.problem == null) {
                WarningText(stringResource(R.string.not_saved), Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            }
            content()
        }
    }
    if (isAskingToDiscard) {
        ConfirmDialog(
            title = stringResource(R.string.discard_title),
            text = stringResource(R.string.discard_text),
            confirm = stringResource(R.string.discard),
            onCancel = { isAskingToDiscard = false },
            onConfirm = onDiscard,
        )
    }
}
