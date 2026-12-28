package net.quinnmchugh.checklists.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import net.quinnmchugh.checklists.R
import net.quinnmchugh.checklists.core.DoneCount
import net.quinnmchugh.checklists.core.ItemHistory
import net.quinnmchugh.checklists.sync.SyncProblem

/**
 * Shows how often the items of a list were done.
 *
 * Args:
 *   list: The name of the list.
 *   items: The counts of each item, or null while the app reads them.
 *   problem: What keeps the app from reading them, or null.
 *   onBack: Leaves the screen.
 */
@Composable
fun HistoryScreen(list: String, items: List<ItemHistory>?, problem: SyncProblem?, onBack: () -> Unit) {
    Scaffold(topBar = { BackTopBar(stringResource(R.string.history_of, list), onBack) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).readableWidth()) {
            ProblemBanner(problem)
            if (items == null) return@Column
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                val hasDays = items.any { it.month.days > 0 }
                item { Text(stringResource(if (hasDays) R.string.history_explanation else R.string.history_empty)) }
                if (hasDays) items(items, key = { it.id.toInt() }) { HistoryRow(it) }
            }
        }
    }
}

@Composable
private fun HistoryRow(item: ItemHistory) {
    // Screen readers read an item with its numbers in one go
    Column(Modifier.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(8.dp)) {
        Text(remember(item.text) { styledText(item.text) }, style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Count(R.string.last_week, item.week, Modifier.weight(1f))
            Count(R.string.last_month, item.month, Modifier.weight(1f))
        }
    }
}

@Composable
private fun Count(@StringRes label: Int, count: DoneCount, modifier: Modifier = Modifier) {
    Column(modifier, Arrangement.spacedBy(4.dp)) {
        Text(stringResource(label), style = MaterialTheme.typography.bodyMedium)
        Text(
            if (count.days == 0) stringResource(R.string.no_days) else stringResource(R.string.done_days, count.done, count.days),
            style = MaterialTheme.typography.bodyLarge,
        )
        if (count.days > 0) {
            LinearProgressIndicator(
                progress = { count.done.toFloat() / count.days },
                // The text above says the same
                modifier = Modifier.fillMaxWidth().clearAndSetSemantics {},
                trackColor = MaterialTheme.colorScheme.outlineVariant,
                drawStopIndicator = {},
            )
        }
    }
}
