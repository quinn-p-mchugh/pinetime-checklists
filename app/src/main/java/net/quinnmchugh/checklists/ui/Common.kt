package net.quinnmchugh.checklists.ui

import android.content.res.Resources
import android.os.Build
import android.text.format.DateFormat
import androidx.annotation.StringRes
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.time.temporal.WeekFields
import java.util.Locale
import net.quinnmchugh.checklists.R
import net.quinnmchugh.checklists.core.History
import net.quinnmchugh.checklists.core.InlineMarkdown
import net.quinnmchugh.checklists.core.ResetSchedule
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

/** The widest that text and rows get, so that they stay easy to read on tablets and phones held sideways. */
private val MAX_CONTENT_WIDTH = 640.dp

/** Fills the width up to a limit and stays in the middle. */
fun Modifier.readableWidth(): Modifier =
    fillMaxWidth().wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = MAX_CONTENT_WIDTH).fillMaxWidth()

/** A title bar with a button that goes back, and other buttons on the right. It grows if the title needs two lines. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackTopBar(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    var lines by remember { mutableIntStateOf(1) }
    val lineHeight = with(LocalDensity.current) { MaterialTheme.typography.titleLarge.lineHeight.toDp() }
    TopAppBar(
        title = {
            Text(
                title,
                Modifier.semantics { heading() },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                onTextLayout = { lines = it.lineCount },
            )
        },
        expandedHeight = maxOf(TopAppBarDefaults.TopAppBarExpandedHeight, lineHeight * lines + 8.dp),
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(painterResource(R.drawable.ic_back), contentDescription = stringResource(R.string.back))
            }
        },
        actions = actions,
    )
}

/** A button with three dots that opens a menu. Each entry has a label and an action. */
@Composable
fun OverflowMenu(entries: List<Pair<Int, () -> Unit>>) {
    var isOpen by remember { mutableStateOf(false) }
    // Without a box, the menu would open at the edge of the whole bar
    Box {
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
}

/** Returns the name of a section. See [ListRow.Heading.text]. */
fun sectionName(resources: Resources, heading: String?): String = when {
    heading == null -> resources.getString(R.string.uncategorized)
    heading.isEmpty() -> resources.getString(R.string.section_without_name)
    else -> InlineMarkdown(heading).plain
}

/** Returns a text from a list with its bold and italic parts, without the "*" and "_" around them. */
fun styledText(text: String): AnnotatedString {
    val markdown = InlineMarkdown(text)
    return buildAnnotatedString {
        append(markdown.plain)
        // Where a character is once the marks in front of it are gone
        fun shown(index: Int) = index - (0 until index).count(markdown::isMark)
        markdown.spans.forEach {
            val isBold = it.width == InlineMarkdown.BOLD
            val style = if (isBold) SpanStyle(fontWeight = FontWeight.Bold) else SpanStyle(fontStyle = FontStyle.Italic)
            addStyle(style, shown(it.start), shown(it.end))
        }
    }
}

/** The title of a section inside a list. */
@Composable
fun SectionHeading(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier.fillMaxWidth().padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 4.dp).semantics { heading() },
        color = MaterialTheme.colorScheme.primary,
        style = MaterialTheme.typography.titleSmall,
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

/** Describes when a list clears. */
@Composable
fun formatReset(reset: ResetSchedule): String {
    val time = formatTime(reset.time)
    if (reset.days == ResetSchedule.EVERY_DAY) return stringResource(R.string.clears_daily, time)
    return stringResource(R.string.clears_on, time, formatDays(reset.days))
}

/** Names days of the week, starting with the one that starts the week here. */
@Composable
fun formatDays(days: Set<DayOfWeek>): String {
    if (days == ResetSchedule.EVERY_DAY) return stringResource(R.string.every_day)
    val locale = LocalConfiguration.current.locales[0]
    val ordered = weekOf(locale).filter { it in days }
    // A single day has room for its full name
    val style = if (ordered.size == 1) TextStyle.FULL_STANDALONE else TextStyle.SHORT_STANDALONE
    return ordered.joinToString(", ") { it.getDisplayName(style, locale) }
}

/** Returns the days of the week in the order that is common in a region. */
fun weekOf(locale: Locale): List<DayOfWeek> {
    val first = WeekFields.of(locale).firstDayOfWeek
    return List(DayOfWeek.entries.size) { first.plus(it.toLong()) }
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

/** Returns how far to indent a nested item. Very deep ones stop at some point, so that their text keeps enough room. */
fun indentOf(depth: Int): Dp = (INDENT * minOf(depth, MAX_INDENTS)).dp

private const val INDENT = 24
private const val MAX_INDENTS = 4
