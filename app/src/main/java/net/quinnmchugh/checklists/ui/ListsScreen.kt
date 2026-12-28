package net.quinnmchugh.checklists.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import net.quinnmchugh.checklists.R
import net.quinnmchugh.checklists.core.WatchContent

/** Shows all lists, or explains how to get the first one. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListsScreen(
    state: UiState,
    scroll: LazyListState,
    onChooseFolder: () -> Unit,
    onRefresh: () -> Unit,
    onOpenList: (String) -> Unit,
    onOpenWatchSetup: () -> Unit,
    onOpenOrder: () -> Unit = {},
    onNewList: () -> Unit = {},
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name), Modifier.semantics { heading() }) },
                actions = {
                    if (state.lists.size > 1) {
                        IconButton(onClick = onOpenOrder) {
                            Icon(painterResource(R.drawable.ic_sort), stringResource(R.string.list_order))
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            if (state.folder.isChosen) {
                ExtendedFloatingActionButton(
                    text = { Text(stringResource(R.string.new_list)) },
                    icon = { Icon(painterResource(R.drawable.ic_add), contentDescription = null) },
                    onClick = onNewList,
                )
            }
        },
    ) { padding ->
        if (!state.folder.isChosen) {
            Welcome(onChooseFolder, Modifier.padding(padding))
            return@Scaffold
        }
        Column(Modifier.padding(padding).readableWidth()) {
            ProblemBanner(state.problem)
            PullToRefreshBox(
                isRefreshing = state.folder.isLoading,
                onRefresh = onRefresh,
                modifier = Modifier.fillMaxSize(),
            ) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    state = scroll,
                    // The last row can scroll above the button
                    contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 88.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item { WatchCard(state.watch, onOpenWatchSetup) }
                    items(state.unreadableFiles) { WarningText(stringResource(R.string.unreadable_file, "$it.md")) }
                    items(state.lists, key = { it.name }) { ListCard(it, onOpen = { onOpenList(it.name) }) }
                    if (state.lists.isEmpty() && !state.folder.isLoading && state.problem == null) {
                        item { NoLists(onRefresh) }
                    }
                    item { FolderRow(state.folder.name, onChooseFolder) }
                }
            }
        }
    }
}

@Composable
private fun Welcome(onChooseFolder: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).readableWidth().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            stringResource(R.string.welcome_title),
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.headlineSmall,
        )
        Text(stringResource(R.string.welcome_text))
        Button(onClick = onChooseFolder) { Text(stringResource(R.string.choose_folder)) }
    }
}

@Composable
private fun WatchCard(watch: WatchUi, onOpenSetup: () -> Unit) {
    OutlinedCard(onClick = onOpenSetup, modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(R.drawable.ic_watch), contentDescription = null)
            Column(Modifier.weight(1f)) {
                Text(watchStatus(watch))
                if (watch.isOtherWaiting) {
                    WarningText(stringResource(R.string.other_watch))
                }
                if (watch.lastContact == null) {
                    Text(
                        stringResource(R.string.set_up_watch),
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
            Icon(painterResource(R.drawable.ic_forward), contentDescription = null)
        }
    }
}

@Composable
private fun ListCard(list: ListUi, onOpen: () -> Unit) {
    Card(onClick = onOpen, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(list.name, style = MaterialTheme.typography.titleMedium)
            if (list.items.isNotEmpty()) {
                LinearProgressIndicator(
                    progress = { list.checkedCount.toFloat() / list.items.size },
                    // The text below says the same
                    modifier = Modifier.fillMaxWidth().clearAndSetSemantics {},
                    trackColor = MaterialTheme.colorScheme.outlineVariant,
                    drawStopIndicator = {},
                )
            }
            ListProgress(list)
            list.reset?.let { Text(formatReset(it), style = MaterialTheme.typography.bodyMedium) }
            WatchPlace(list)
            ListWarnings(list)
        }
    }
}

/** Tells where a list is on the watch if that is not the usual place. */
@Composable
private fun WatchPlace(list: ListUi) {
    val text = when {
        !list.isOnWatch -> R.string.only_on_phone
        list.isShortcut -> R.string.opens_with_swipe
        else -> return
    }
    Text(stringResource(text), style = MaterialTheme.typography.bodyMedium)
}

/** Tells how many items are checked, with a check mark once all are. */
@Composable
fun ListProgress(list: ListUi, modifier: Modifier = Modifier) {
    Row(modifier, Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
        if (list.items.isNotEmpty() && list.checkedCount == list.items.size) {
            // The text says the same
            Icon(
                painterResource(R.drawable.ic_check),
                contentDescription = null,
                Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
        }
        Text(
            if (list.items.isEmpty()) stringResource(R.string.no_items) else progressText(list),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun progressText(list: ListUi): String =
    stringResource(R.string.progress, list.checkedCount, list.items.size)

/** Tells what is wrong with a list or missing on the watch. */
@Composable
fun ListWarnings(list: ListUi) {
    if (list.hasInvalidReset) WarningText(stringResource(R.string.invalid_reset))
    if (!list.fitsOnWatch) WarningText(stringResource(R.string.list_not_on_watch, WatchContent.MAX_LISTS))
    if (list.itemsNotOnWatch > 0) {
        val limit = WatchContent.MAX_ITEMS_PER_LIST
        val total = WatchContent.MAX_ITEMS
        val count = list.itemsNotOnWatch
        WarningText(pluralStringResource(R.plurals.items_not_on_watch, count, count, limit, total))
    }
    if (list.itemsCut > 0) {
        val limit = WatchContent.MAX_TEXT_LENGTH
        WarningText(pluralStringResource(R.plurals.items_cut, list.itemsCut, list.itemsCut, limit))
    }
}

@Composable
private fun NoLists(onRefresh: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            stringResource(R.string.no_lists_title),
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
        )
        Text(stringResource(R.string.no_lists_text))
        Text(stringResource(R.string.no_lists_example), fontFamily = FontFamily.Monospace)
        OutlinedButton(onClick = onRefresh) { Text(stringResource(R.string.check_again)) }
    }
}

@Composable
private fun FolderRow(name: String?, onChange: () -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            name?.let { stringResource(R.string.folder_name, it) }.orEmpty(),
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
        )
        // Moved by its own padding, so that the text ends where the cards end
        TextButton(onClick = onChange, Modifier.offset(x = 12.dp)) { Text(stringResource(R.string.change_folder)) }
    }
}
