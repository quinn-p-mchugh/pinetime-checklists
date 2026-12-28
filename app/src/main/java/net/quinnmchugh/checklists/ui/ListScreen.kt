package net.quinnmchugh.checklists.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import java.time.LocalTime
import net.quinnmchugh.checklists.R
import net.quinnmchugh.checklists.core.History
import net.quinnmchugh.checklists.sync.SyncProblem

/** Early morning, so that a late evening still counts for the day before. */
private val DEFAULT_RESET_TIME = LocalTime.of(4, 0)

/** Shows the items of one list, and when it clears. */
@Composable
fun ListScreen(
    list: ListUi,
    problem: SyncProblem?,
    onBack: () -> Unit,
    onCheckedChange: (ItemKey, Boolean) -> Unit,
    onResetTimeChange: (LocalTime?) -> Unit,
) {
    Scaffold(topBar = { BackTopBar(list.name, onBack) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            ProblemBanner(problem)
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
                item { ListProgress(list, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
                items(list.items, key = { it.key.id.toInt() }) { item ->
                    ItemRow(item, onCheckedChange = { onCheckedChange(item.key, it) })
                }
                item {
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    ResetSettings(list.resetTime, onResetTimeChange)
                    if (list.hasWarning) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            ListWarnings(list)
                        }
                    }
                }
            }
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

@Composable
private fun ResetSettings(time: LocalTime?, onChange: (LocalTime?) -> Unit) {
    var isPickerOpen by rememberSaveable { mutableStateOf(false) }

    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(time != null, role = Role.Switch) { onChange(if (it) DEFAULT_RESET_TIME else null) }
            .padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.clear_daily), style = MaterialTheme.typography.bodyLarge)
            val explanation = when (time) {
                null -> stringResource(R.string.clear_daily_off)
                else -> stringResource(R.string.clear_daily_on, History.FILE_NAME)
            }
            Text(explanation, style = MaterialTheme.typography.bodyMedium)
        }
        Switch(time != null, onCheckedChange = null)
    }
    if (time == null) return

    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button) { isPickerOpen = true }
            .heightIn(min = 56.dp)
            .padding(16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(stringResource(R.string.clear_time), style = MaterialTheme.typography.bodyLarge)
        Text(formatTime(time), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyLarge)
    }
    if (isPickerOpen) {
        TimeDialog(
            time,
            onCancel = { isPickerOpen = false },
            onSet = {
                isPickerOpen = false
                onChange(it)
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeDialog(time: LocalTime, onCancel: () -> Unit, onSet: (LocalTime) -> Unit) {
    val picker = rememberTimePickerState(time.hour, time.minute)
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.clear_time)) },
        text = { TimePicker(picker, Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = {
            TextButton(onClick = { onSet(LocalTime.of(picker.hour, picker.minute)) }) {
                Text(stringResource(R.string.set_time))
            }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) } },
    )
}
