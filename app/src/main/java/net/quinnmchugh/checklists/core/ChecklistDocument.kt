package net.quinnmchugh.checklists.core

import java.time.DayOfWeek
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * One checkbox line in a markdown file.
 *
 * @property text The text after the checkbox, as written in the file, without the marker.
 * @property isChecked Whether the box is checked.
 * @property markPosition Where the character between the brackets is in the file's text.
 * @property marker What identifies the item, or null. In the file it follows the text, like `^0k3f9a2`.
 *   [Obsidian](https://obsidian.md/help/links) uses the same form.
 * @property textRange Where the text is in the file's text.
 * @property contentEnd Where the marker ends in the file's text, or the text if there is no marker.
 * @property depth How many items this one is nested in.
 * @property section Counts the headings before the item. Items with the same number are under the same heading.
 * @property heading The heading of the section, or null if there is none.
 */
data class DocumentItem(
    val text: String,
    val isChecked: Boolean,
    val markPosition: Int,
    val marker: String?,
    val textRange: IntRange,
    val contentEnd: Int,
    val depth: Int,
    val section: Int,
    val heading: String?,
)

/**
 * A part of a markdown file that starts with a heading.
 *
 * @property number Counts the headings from 1. The part before the first heading is 0.
 * @property heading The text of the heading. It is empty if the heading has no text, and null for the part before the
 *   first heading.
 * @property level How many "#" the heading has.
 * @property start Where the line of the heading starts in the file's text.
 */
data class DocumentSection(val number: Int, val heading: String?, val level: Int, val start: Int)

/**
 * A markdown file with checkboxes.
 *
 * Changes replace only the characters they must, so everything else in the file stays exactly as it was.
 *
 * @property source The complete text of the file.
 */
class ChecklistDocument(val source: String) {
    private val lines = splitLines(source)
    private val frontMatter = findFrontMatter(lines)

    /** The headings, in the order of the file. */
    val headings: List<DocumentSection>

    /** The checkbox lines, in the order of the file. */
    val items: List<DocumentItem>

    init {
        val outline = Outline()
        items = findItems(outline)
        headings = outline.headings
    }

    /** Where the text after the front matter starts. */
    val bodyStart: Int get() = frontMatter?.endOfClosingLine ?: 0

    /**
     * The number of the section for items without a category. It is the part before the first heading, or the part below
     * the title if the file starts with one.
     */
    val homeSection: Int
        get() {
            val hasTitle = headings.firstOrNull()?.level == 1 && headings.count { it.level == 1 } == 1
            return if (hasTitle && items.none { it.section == 0 }) 1 else 0
        }

    /** The sections that can hold items, in the order of the file. */
    val sections: List<DocumentSection>
        get() {
            val start = DocumentSection(number = 0, heading = null, level = 0, start = bodyStart)
            return if (homeSection == 0) listOf(start) + headings else headings
        }

    /** When the list clears, or null if it never clears. */
    val reset: ResetSchedule? = readReset()

    /** Whether the file has a `reset` or `reset_days` line that the app does not understand. */
    val hasInvalidReset: Boolean = reset == null && findProperty(RESET_KEY) != null

    /**
     * Checks and unchecks items.
     *
     * Args:
     *   checked: The new state of each item, in the order of [items].
     *
     * Returns:
     *   The changed document.
     */
    fun withChecked(checked: List<Boolean>): ChecklistDocument {
        require(checked.size == items.size) { "Expected ${items.size} states but got ${checked.size}" }
        val text = StringBuilder(source)
        items.zip(checked)
            .filter { (item, isChecked) -> item.isChecked != isChecked }
            .forEach { (item, isChecked) -> text.setCharAt(item.markPosition, if (isChecked) 'x' else ' ') }
        return ChecklistDocument(text.toString())
    }

    /**
     * Gives items their markers.
     *
     * Args:
     *   markers: The new marker of each item, in the order of [items], or null to leave the item as it is.
     *
     * Returns:
     *   The changed document.
     */
    fun withMarkers(markers: List<String?>): ChecklistDocument {
        require(markers.size == items.size) { "Expected ${items.size} markers but got ${markers.size}" }
        val text = StringBuilder(source)
        // From the end, so that the earlier positions stay correct
        items.zip(markers).asReversed()
            .filter { (item, marker) -> marker != null && marker != item.marker }
            .forEach { (item, marker) -> text.replace(item.textRange.last + 1, item.contentEnd, " ^$marker") }
        return ChecklistDocument(text.toString())
    }

    /** The ID of each item, if this is the file of the list with this name. */
    fun itemIds(list: String): List<UInt> = ItemId.forItems(list, items.map { it.text }, items.map { it.marker })

    /** The text without anything that the app itself changes in the background: marks and markers. */
    fun withoutAppChanges(): String {
        val text = StringBuilder(source)
        items.asReversed().forEach { item ->
            text.delete(item.textRange.last + 1, item.contentEnd)
            text.setCharAt(item.markPosition, ' ')
        }
        return text.toString()
    }

    /**
     * Changes when the list clears.
     *
     * Args:
     *   schedule: The time and days, or null to never clear the list.
     *
     * Returns:
     *   The changed document.
     */
    fun withReset(schedule: ResetSchedule?): ChecklistDocument {
        val days = schedule?.days?.takeIf { it != ResetSchedule.EVERY_DAY }
        val dayNames = days?.sorted()?.joinToString(", ", "[", "]") { nameOf(it) }
        return withProperty(RESET_KEY, schedule?.let { "\"${it.time.format(TIME_FORMAT)}\"" }).withProperty(DAYS_KEY, dayNames)
    }

    /** Changes a value in the front matter. Removes it if the value is null. */
    private fun withProperty(key: String, value: String?): ChecklistDocument {
        val existing = findProperty(key)
        val newLine = value?.let { "$key: $it" }
        val lineBreak = if (source.contains("\r\n")) "\r\n" else "\n"
        val byteOrderMark = if (source.startsWith(BYTE_ORDER_MARK)) BYTE_ORDER_MARK else ""
        val changed = when {
            existing != null && newLine != null ->
                source.replaceRange(existing.first().start, existing.last().end, newLine)
            existing != null -> withoutLines(existing)
            newLine == null -> source
            frontMatter != null -> source.replaceRange(frontMatter.end, frontMatter.end, newLine + lineBreak)
            else -> byteOrderMark + listOf(DELIMITER, newLine, DELIMITER, "").joinToString(lineBreak) +
                source.removePrefix(byteOrderMark)
        }
        return ChecklistDocument(changed)
    }

    /** Removes front matter lines, and the whole front matter if nothing else is in it. */
    private fun withoutLines(removed: List<Line>): String {
        val block = checkNotNull(frontMatter)
        val isAll = block.lines.all { it in removed || it.text.isBlank() }
        return if (isAll) {
            source.removeRange(block.start, block.endOfClosingLine)
        } else {
            source.removeRange(removed.first().start, removed.last().endWithBreak)
        }
    }

    /** Finds the line of a front matter value, and the lines of a list below it like "  - mon". */
    private fun findProperty(key: String): List<Line>? {
        val all = frontMatter?.lines ?: return null
        val line = Regex("""$key\s*:.*""")
        val index = all.indexOfFirst { line.matches(it.text) }
        if (index < 0) return null
        val hasList = valueOf(all[index].text).isEmpty()
        return listOf(all[index]) + if (hasList) all.drop(index + 1).takeWhile { LIST_ENTRY.matches(it.text) } else emptyList()
    }

    private fun readReset(): ResetSchedule? {
        val time = findProperty(RESET_KEY)?.let { parseTime(valueOf(it.first().text)) } ?: return null
        val lines = findProperty(DAYS_KEY) ?: return ResetSchedule(time)
        val names = valueOf(lines.first().text).trim('[', ']').split(',') +
            lines.drop(1).map { it.text.trim().removePrefix("-") }
        val filled = names.map { it.trim().trim('"', '\'') }.filter { it.isNotEmpty() }
        if (filled.isEmpty()) return ResetSchedule(time)
        val days = filled.map { name -> DayOfWeek.entries.firstOrNull { name.lowercase().startsWith(nameOf(it)) } }
        return if (null in days) null else ResetSchedule(time, days.filterNotNull().toSet())
    }

    private fun findItems(outline: Outline): List<DocumentItem> {
        var openFence: String? = null
        return lines.filter { it.start >= bodyStart }.mapNotNull { line ->
            val fence = FENCE.find(line.text)?.groupValues?.get(1)
            val currentFence = openFence
            when {
                currentFence != null -> {
                    if (isClosingFence(line.text, currentFence)) openFence = null
                    null
                }
                fence != null -> {
                    openFence = fence
                    null
                }
                else -> parseItem(line, outline)
            }
        }
    }

    /** Keeps track of the heading and the items around the current line. */
    private class Outline {
        private val indents = ArrayDeque<Int>()
        val headings = mutableListOf<DocumentSection>()
        val section: Int get() = headings.size
        val heading: String? get() = headings.lastOrNull()?.heading?.ifEmpty { null }

        /** Takes a line into account that is not an item. */
        fun addText(line: Line) {
            if (line.text.isBlank()) return
            leave(line.text)
            // A heading inside an item belongs to the item
            if (indents.isNotEmpty()) return
            val (marks, title) = HEADING.matchEntire(line.text)?.destructured ?: return
            headings += DocumentSection(section + 1, title, marks.length, line.start)
        }

        /** Takes an item into account. Returns how deep it is nested. */
        fun addItem(line: String): Int {
            leave(line)
            return indents.size.also { indents += indentOf(line) }
        }

        private fun leave(line: String) {
            while (indents.isNotEmpty() && indents.last() >= indentOf(line)) indents.removeLast()
        }

        private fun indentOf(line: String): Int = line.indexOfFirst { it != ' ' && it != '\t' }
    }

    private fun parseItem(line: Line, outline: Outline): DocumentItem? {
        val match = ITEM.matchEntire(line.text)
        val content = match?.groups?.get(2)
        val trimmed = content?.value?.trim().orEmpty()
        if (match == null || content == null || trimmed.isEmpty()) {
            outline.addText(line)
            return null
        }
        val mark = checkNotNull(match.groups[1])
        val markerMatch = MARKER.find(trimmed)
        val text = trimmed.substring(0, markerMatch?.range?.first ?: trimmed.length)
        val textStart = line.start + content.range.first + content.value.indexOf(trimmed)
        return DocumentItem(
            text = text,
            isChecked = mark.value != " ",
            markPosition = line.start + mark.range.first,
            marker = markerMatch?.groupValues?.get(1),
            textRange = textStart until textStart + text.length,
            contentEnd = textStart + trimmed.length,
            depth = outline.addItem(line.text),
            section = outline.section,
            heading = outline.heading,
        )
    }

    /** A line without its line break. Positions count characters from the start of the file. */
    private class Line(val text: String, val start: Int, val endWithBreak: Int) {
        val end = start + text.length
    }

    /** The lines between the two delimiters. [end] is where the closing delimiter starts. */
    private class FrontMatter(val lines: List<Line>, val start: Int, val end: Int, val endOfClosingLine: Int)

    companion object {
        private const val RESET_KEY = "reset"
        private const val DAYS_KEY = "reset_days"
        private const val DELIMITER = "---"
        private const val BYTE_ORDER_MARK = "\uFEFF"
        private val TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm")
        private val ITEM = Regex("""\s*(?:[-*+]|\d{1,9}[.)])\s+\[([ xX])]\s+(.*)""")

        /** The ID at the end of an item, with the space before it. */
        internal val MARKER = Regex("""(?<=\S)\s+\^([A-Za-z0-9-]+)$""")
        private val FENCE = Regex("""^\s*(`{3,}|~{3,})""")
        private val HEADING = Regex("""\s{0,3}(#{1,6})(?:\s+(.*?))?(?:\s+#+)?\s*""")
        private val LIST_ENTRY = Regex("""\s*-\s+.*""")
        private val TIME = Regex("""(\d{1,2}):(\d{2})""")

        private fun splitLines(source: String): List<Line> {
            val lines = mutableListOf<Line>()
            var start = 0
            while (start < source.length) {
                val lineBreak = source.indexOf('\n', start)
                val endWithBreak = if (lineBreak < 0) source.length else lineBreak + 1
                val text = source.substring(start, endWithBreak).removeSuffix("\n").removeSuffix("\r")
                lines += Line(text, start, endWithBreak)
                start = endWithBreak
            }
            return lines
        }

        private fun findFrontMatter(lines: List<Line>): FrontMatter? {
            val first = lines.firstOrNull() ?: return null
            if (first.text.removePrefix(BYTE_ORDER_MARK).trimEnd() != DELIMITER) return null
            val closing = lines.drop(1).firstOrNull { it.text.trimEnd() == DELIMITER } ?: return null
            val start = if (first.text.startsWith(BYTE_ORDER_MARK)) 1 else 0
            val content = lines.filter { it.start > first.start && it.start < closing.start }
            return FrontMatter(content, start, closing.start, closing.endWithBreak)
        }

        private fun isClosingFence(text: String, openFence: String): Boolean {
            val trimmed = text.trim()
            return trimmed.length >= openFence.length && trimmed.all { it == openFence.first() }
        }

        private fun valueOf(line: String): String =
            line.substringAfter(':').substringBefore(" #").trim().trim('"', '\'').trim()

        /** Returns the short name that the file uses for a day, like "mon". */
        private fun nameOf(day: DayOfWeek): String = day.name.take(3).lowercase()

        private fun parseTime(value: String): LocalTime? {
            val (hour, minute) = TIME.matchEntire(value)?.destructured ?: return null
            return if (hour.toInt() < 24 && minute.toInt() < 60) LocalTime.of(hour.toInt(), minute.toInt()) else null
        }
    }
}
