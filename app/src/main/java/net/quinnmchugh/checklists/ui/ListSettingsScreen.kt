package net.quinnmchugh.checklists.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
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

/**
 * Shows the settings of one list, and what is wrong with it.
 *
 * Args:
 *   list: The list.
 *   shortcutList: The list that opens with a swipe on the watch face now, or null.
 *   problem: What keeps changes from being saved, or null.
 *   onBack: Leaves the screen.
 *   onResetTimeChange: Takes the time at which the list clears, or null if it never does.
 *   onWatchChange: Puts the list on the watch or takes it off.
 *   onShortcutChange: Turns the swipe on the watch face on or off for this list.
 */
@Composable
fun ListSettingsScreen(
    list: ListUi,
    shortcutList: String?,
    problem: SyncProblem?,
    onBack: () -> Unit,
    onResetTimeChange: (LocalTime?) -> Unit = {},
    onWatchChange: (Boolean) -> Unit = {},
    onShortcutChange: (Boolean) -> Unit = {},
) {
    Scaffold(topBar = { BackTopBar(stringResource(R.string.settings_of, list.name), onBack) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            ProblemBanner(problem)
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (list.hasWarning) {
                    Column(Modifier.padding(16.dp), Arrangement.spacedBy(12.dp)) { ListWarnings(list) }
                }
                ResetSettings(list.resetTime, onResetTimeChange)
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                SwitchRow(
                    stringResource(R.string.show_on_watch),
                    stringResource(if (list.isOnWatch) R.string.show_on_watch_on else R.string.show_on_watch_off),
                    list.isOnWatch,
                    onChange = onWatchChange,
                )
                if (list.isOnWatch) {
                    val other = shortcutList?.takeIf { !list.isShortcut }
                    val explanation = listOfNotNull(
                        stringResource(R.string.shortcut_explanation),
                        other?.let { stringResource(R.string.shortcut_other, it) },
                    ).joinToString(" ")
                    SwitchRow(stringResource(R.string.shortcut), explanation, list.isShortcut, onShortcutChange)
                }
            }
        }
    }
}

/** A setting that is on or off. The whole row reacts to touch. */
@Composable
private fun SwitchRow(label: String, explanation: String, isOn: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(isOn, role = Role.Switch, onValueChange = onChange).padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            Text(explanation, style = MaterialTheme.typography.bodyMedium)
        }
        Switch(isOn, onCheckedChange = null)
    }
}

@Composable
private fun ResetSettings(time: LocalTime?, onChange: (LocalTime?) -> Unit) {
    var isPickerOpen by rememberSaveable { mutableStateOf(false) }

    val explanation = when (time) {
        null -> stringResource(R.string.clear_daily_off)
        else -> stringResource(R.string.clear_daily_on, History.FILE_NAME)
    }
    SwitchRow(stringResource(R.string.clear_daily), explanation, time != null) {
        onChange(if (it) DEFAULT_RESET_TIME else null)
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
