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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.format.TextStyle
import net.quinnmchugh.checklists.R
import net.quinnmchugh.checklists.core.History
import net.quinnmchugh.checklists.core.ResetSchedule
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
 *   onResetChange: Takes when the list clears, or null if it never does.
 *   onWatchChange: Puts the list on the watch or takes it off.
 *   onShortcutChange: Turns the swipe on the watch face on or off for this list.
 */
@Composable
fun ListSettingsScreen(
    list: ListUi,
    shortcutList: String?,
    problem: SyncProblem?,
    onBack: () -> Unit,
    onResetChange: (ResetSchedule?) -> Unit = {},
    onWatchChange: (Boolean) -> Unit = {},
    onShortcutChange: (Boolean) -> Unit = {},
) {
    Scaffold(topBar = { BackTopBar(stringResource(R.string.settings_of, list.name), onBack) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            ProblemBanner(problem)
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).readableWidth()) {
                if (list.hasWarning) {
                    Column(Modifier.padding(16.dp), Arrangement.spacedBy(12.dp)) { ListWarnings(list) }
                }
                ResetSettings(list.reset, onResetChange)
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

private enum class ResetDialog { TIME, DAYS }

@Composable
private fun ResetSettings(reset: ResetSchedule?, onChange: (ResetSchedule?) -> Unit) {
    var dialog by rememberSaveable { mutableStateOf<ResetDialog?>(null) }

    val explanation = when (reset) {
        null -> stringResource(R.string.clear_off)
        else -> stringResource(R.string.clear_on, History.FILE_NAME)
    }
    SwitchRow(stringResource(R.string.clear), explanation, reset != null) {
        onChange(if (it) ResetSchedule(DEFAULT_RESET_TIME) else null)
    }
    if (reset == null) return

    ChoiceRow(stringResource(R.string.clear_time), formatTime(reset.time)) { dialog = ResetDialog.TIME }
    ChoiceRow(stringResource(R.string.clear_days), formatDays(reset.days)) { dialog = ResetDialog.DAYS }

    fun set(schedule: ResetSchedule) {
        dialog = null
        onChange(schedule)
    }
    when (dialog) {
        ResetDialog.TIME -> TimeDialog(reset.time, onCancel = { dialog = null }) { set(reset.copy(time = it)) }
        ResetDialog.DAYS -> DaysDialog(reset.days, onCancel = { dialog = null }) { set(reset.copy(days = it)) }
        null -> Unit
    }
}

/** A setting with its current value. Tapping it opens a dialog. */
@Composable
private fun ChoiceRow(label: String, value: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 56.dp).padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        Text(
            value,
            Modifier.weight(1f),
            color = MaterialTheme.colorScheme.primary,
            textAlign = TextAlign.End,
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

/** Asks on which days a list clears. */
@Composable
private fun DaysDialog(days: Set<DayOfWeek>, onCancel: () -> Unit, onSet: (Set<DayOfWeek>) -> Unit) {
    // A list, because Android can only keep that while the screen turns
    var chosen by rememberSaveable { mutableStateOf(days.toList()) }
    val locale = LocalConfiguration.current.locales[0]
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.clear_days)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.clear_days_explanation), Modifier.padding(bottom = 8.dp))
                weekOf(locale).forEach { day ->
                    DayRow(day.getDisplayName(TextStyle.FULL_STANDALONE, locale), day in chosen) { isChosen ->
                        chosen = if (isChosen) chosen + day else chosen - day
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSet(chosen.toSet()) }, enabled = chosen.isNotEmpty()) {
                Text(stringResource(R.string.set_days))
            }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun DayRow(name: String, isChosen: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(isChosen, role = Role.Checkbox, onValueChange = onChange).heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The whole row reacts to touch
        Checkbox(isChosen, onCheckedChange = null)
        Text(name, style = MaterialTheme.typography.bodyLarge)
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
