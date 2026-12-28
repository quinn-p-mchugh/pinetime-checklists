package net.quinnmchugh.checklists.ui

import android.os.Build
import android.text.format.DateFormat
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import net.quinnmchugh.checklists.R
import net.quinnmchugh.checklists.core.History
import net.quinnmchugh.checklists.sync.SyncProblem

/** Uses the phone's colors where Android offers them, and follows its light or dark mode. */
@Composable
fun ChecklistTheme(content: @Composable () -> Unit) {
    val isDark = isSystemInDarkTheme()
    val context = LocalContext.current
    val colors = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && isDark -> dynamicDarkColorScheme(context)
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> dynamicLightColorScheme(context)
        isDark -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = colors, content = content)
}

/** A title bar with a button that goes back, and other buttons on the right. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackTopBar(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    TopAppBar(
        title = {
            Text(title, Modifier.semantics { heading() }, maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(painterResource(R.drawable.ic_back), contentDescription = stringResource(R.string.back))
            }
        },
        actions = actions,
    )
}

/** A line that tells about a problem, with a warning sign so that color is not the only signal. */
@Composable
fun WarningText(text: String, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(
            painterResource(R.drawable.ic_warning),
            contentDescription = stringResource(R.string.problem),
            tint = MaterialTheme.colorScheme.error,
        )
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

/**
 * Tells about a problem that keeps changes from being saved, above everything that scrolls.
 *
 * The outer box is always there, because screen readers announce changes inside a live region, not a new one.
 */
@Composable
fun ProblemBanner(problem: SyncProblem?) {
    Box(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Assertive }) {
        if (problem != null) {
            WarningText(problemText(problem), Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        }
    }
}

@Composable
private fun problemText(problem: SyncProblem): String = when (problem) {
    SyncProblem.FOLDER_UNAVAILABLE -> stringResource(R.string.folder_unavailable)
    SyncProblem.HISTORY_COLUMNS -> stringResource(R.string.history_columns, History.FILE_NAME, History.COLUMNS)
    SyncProblem.HISTORY_ENCODING -> stringResource(R.string.history_encoding, History.FILE_NAME)
}

/** Formats a time of day the way the phone does. */
@Composable
fun formatTime(time: LocalTime): String {
    val pattern = if (DateFormat.is24HourFormat(LocalContext.current)) "HH:mm" else "h:mm a"
    return time.format(DateTimeFormatter.ofPattern(pattern))
}

/** Formats a moment as a time, with the date unless it is today. */
@Composable
fun formatMoment(moment: LocalDateTime): String {
    val time = formatTime(moment.toLocalTime())
    if (moment.toLocalDate() == LocalDate.now()) return time
    return moment.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)) + ", " + time
}

/** Describes when the watch last synced. */
@Composable
fun watchStatus(watch: WatchUi): String {
    val lastContact = watch.lastContact ?: return stringResource(R.string.watch_never)
    val message = if (watch.hasCurrentLists) R.string.watch_synced else R.string.watch_waiting
    return stringResource(message, formatMoment(lastContact))
}
