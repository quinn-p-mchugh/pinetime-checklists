package net.quinnmchugh.checklists.core

import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * One checkbox line in a markdown file.
 *
 * @property text The text after the checkbox, as written in the file.
 * @property isChecked Whether the box is checked.
 * @property markPosition Where the character between the brackets is in the file's text.
 */
data class DocumentItem(val text: String, val isChecked: Boolean, val markPosition: Int)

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

    /** The checkbox lines, in the order of the file. */
    val items: List<DocumentItem> = findItems()

    /** When the list clears every day, or null if it never clears. */
    val resetTime: LocalTime? = findResetLine()?.let { parseTime(resetValue(it.text)) }

    /** Whether the file has a `reset` line that is not a time. */
    val hasInvalidReset: Boolean = findResetLine() != null && resetTime == null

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
     * Changes when the list clears.
     *
     * Args:
     *   time: The time of day, or null to never clear the list.
     *
     * Returns:
     *   The changed document.
     */
    fun withResetTime(time: LocalTime?): ChecklistDocument {
        val existing = findResetLine()
        val newLine = time?.let { "$RESET_KEY: \"${it.format(TIME_FORMAT)}\"" }
        val lineBreak = if (source.contains("\r\n")) "\r\n" else "\n"
        val byteOrderMark = if (source.startsWith(BYTE_ORDER_MARK)) BYTE_ORDER_MARK else ""
        val changed = when {
            existing != null && newLine != null -> source.replaceRange(existing.start, existing.end, newLine)
            existing != null -> withoutLine(existing)
            newLine == null -> source
            frontMatter != null -> source.replaceRange(frontMatter.end, frontMatter.end, newLine + lineBreak)
            else -> byteOrderMark + listOf(DELIMITER, newLine, DELIMITER, "").joinToString(lineBreak) +
                source.removePrefix(byteOrderMark)
        }
        return ChecklistDocument(changed)
    }

    /** Removes a front matter line, and the whole front matter if nothing else is in it. */
    private fun withoutLine(line: Line): String {
        val block = checkNotNull(frontMatter)
        val isOnlyLine = block.lines.all { it === line || it.text.isBlank() }
        return if (isOnlyLine) {
            source.removeRange(block.start, block.endOfClosingLine)
        } else {
            source.removeRange(line.start, line.endWithBreak)
        }
    }

    private fun findResetLine(): Line? = frontMatter?.lines?.firstOrNull { RESET_LINE.matches(it.text) }

    private fun findItems(): List<DocumentItem> {
        val bodyStart = frontMatter?.endOfClosingLine ?: 0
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
                else -> parseItem(line)
            }
        }
    }

    private fun parseItem(line: Line): DocumentItem? {
        val match = ITEM.matchEntire(line.text) ?: return null
        val mark = checkNotNull(match.groups[1])
        val text = checkNotNull(match.groups[2]).value.trim()
        if (text.isEmpty()) return null
        return DocumentItem(text, isChecked = mark.value != " ", markPosition = line.start + mark.range.first)
    }

    /** A line without its line break. Positions count characters from the start of the file. */
    private class Line(val text: String, val start: Int, val endWithBreak: Int) {
        val end = start + text.length
    }

    /** The lines between the two delimiters. [end] is where the closing delimiter starts. */
    private class FrontMatter(val lines: List<Line>, val start: Int, val end: Int, val endOfClosingLine: Int)

    companion object {
        private const val RESET_KEY = "reset"
        private const val DELIMITER = "---"
        private const val BYTE_ORDER_MARK = "\uFEFF"
        private val TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm")
        private val ITEM = Regex("""\s*(?:[-*+]|\d{1,9}[.)])\s+\[([ xX])]\s+(.*)""")
        private val FENCE = Regex("""^\s*(`{3,}|~{3,})""")
        private val RESET_LINE = Regex("""$RESET_KEY\s*:.*""")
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

        private fun resetValue(line: String): String =
            line.substringAfter(':').substringBefore(" #").trim().trim('"', '\'').trim()

        private fun parseTime(value: String): LocalTime? {
            val (hour, minute) = TIME.matchEntire(value)?.destructured ?: return null
            return if (hour.toInt() < 24 && minute.toInt() < 60) LocalTime.of(hour.toInt(), minute.toInt()) else null
        }
    }
}
