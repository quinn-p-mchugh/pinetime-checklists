package net.quinnmchugh.checklists.core

/**
 * An item in the editor.
 *
 * @property index The place of the item in the file before the changes, or null if it is new.
 * @property text Its text. It is one line and not empty.
 */
data class EditedItem(val index: Int?, val text: String)

/**
 * Applies the changes of the item editor to a file.
 *
 * Only the lines of items change. Headings, notes, and everything else stay where they are.
 */
class ItemEditor(private val document: ChecklistDocument) {
    /** A line of the file. [item] is the place of its item, or null if it has none. */
    private class Line(var text: String, val lineBreak: String, val item: Int?) {
        val indent: String get() = text.takeWhile { it == ' ' || it == '\t' }
        val isBlank: Boolean get() = text.isBlank()

        fun isInside(other: Line): Boolean = !isBlank && indent.length > other.indent.length
    }

    private val lineBreak = if (document.source.contains("\r\n")) "\r\n" else "\n"
    private val lines = readLines()

    /**
     * The group of each item, in the order of the file. Items can only move within their group.
     *
     * A group is a run of items without anything between them. An item with notes or other items below it is a group of
     * its own. This way, items cannot end up under another heading or lose what belongs to them.
     */
    val groups: List<Int> = findGroups()

    /** How deep each item is nested, starting from 0. */
    val depths: List<Int> = findDepths()

    /**
     * Changes the items.
     *
     * Args:
     *   edited: The items in their new order. Items that are missing are deleted.
     *
     * Returns:
     *   The changed document.
     */
    fun apply(edited: List<EditedItem>): ChecklistDocument {
        val result = lines.toMutableList()
        deleteItems(result, kept = edited.mapNotNull { it.index }.toSet())
        val lineOf = moveItems(result, edited)
        renameItems(lineOf, edited)
        addItems(result, lineOf, edited)
        return ChecklistDocument(join(result))
    }

    private fun readLines(): List<Line> {
        val source = document.source
        val itemAt = document.items.withIndex().associate { (index, item) -> item.markPosition to index }
        val result = mutableListOf<Line>()
        var start = 0
        while (start < source.length) {
            val end = source.indexOf('\n', start).let { if (it < 0) source.length else it + 1 }
            val text = source.substring(start, end).removeSuffix("\n").removeSuffix("\r")
            val item = (start until start + text.length).firstNotNullOfOrNull { itemAt[it] }
            result += Line(text, source.substring(start + text.length, end), item)
            start = end
        }
        return result
    }

    private fun findGroups(): List<Int> {
        var group = -1
        var previous: Line? = null
        val result = mutableListOf<Int>()
        lines.forEachIndexed { index, line ->
            if (line.item != null) {
                val hasContent = hasContent(lines, index)
                val continues = previous?.let { it.indent == line.indent } == true && !hasContent
                if (!continues) group++
                result += group
                previous = line.takeUnless { hasContent }
            } else if (!line.isBlank) {
                previous = null
            }
        }
        return result
    }

    /** Whether something is nested below a line. */
    private fun hasContent(all: List<Line>, index: Int): Boolean =
        all.drop(index + 1).firstOrNull { !it.isBlank }?.isInside(all[index]) == true

    private fun findDepths(): List<Int> {
        val open = ArrayDeque<Int>()
        return lines.mapNotNull { line ->
            if (line.isBlank) return@mapNotNull null
            while (open.isNotEmpty() && open.last() >= line.indent.length) open.removeLast()
            if (line.item == null) return@mapNotNull null
            open.size.also { open += line.indent.length }
        }
    }

    /** Deletes items. What was nested below them moves out by one level, so that nothing else is lost. */
    private fun deleteItems(result: MutableList<Line>, kept: Set<Int>) {
        result.filter { it.item != null && it.item !in kept }.forEach { line ->
            val index = result.indexOf(line)
            val content = result.subList(index + 1, contentEnd(result, index)).filterNot { it.isBlank }
            val extraIndent = (content.minOfOrNull { it.indent.length } ?: 0) - line.indent.length
            content.forEach { it.text = line.indent + it.text.drop(line.indent.length + extraIndent) }
            result.removeAt(index)
        }
    }

    /** Finds the end of what is nested below a line. Blank lines after it do not count. */
    private fun contentEnd(all: List<Line>, index: Int): Int {
        val next = (index + 1 until all.size).firstOrNull { !all[it].isBlank && !all[it].isInside(all[index]) } ?: all.size
        return (next downTo index + 2).firstOrNull { !all[it - 1].isBlank } ?: (index + 1)
    }

    /**
     * Puts the items of each group in their new order. The bullets stay where they are, so numbers keep counting up.
     *
     * Returns:
     *   The line that now holds each item.
     */
    private fun moveItems(result: List<Line>, edited: List<EditedItem>): Map<Int, Line> {
        val lineOf = result.filter { it.item != null }.associateBy { checkNotNull(it.item) }
        val newOrder = edited.mapNotNull { it.index }.groupBy(groups::get)
        val moved = newOrder.values.flatMap { order -> order.zip(order.sorted().map(lineOf::getValue)) }.toMap()
        val contents = lineOf.mapValues { (_, line) -> line.text.drop(bulletOf(line.text).length) }
        moved.forEach { (item, line) -> line.text = bulletOf(line.text) + contents.getValue(item) }
        return moved
    }

    private fun renameItems(lineOf: Map<Int, Line>, edited: List<EditedItem>) {
        edited.filter { it.index != null }.forEach { (index, text) ->
            val oldText = document.items[checkNotNull(index)].text
            val line = lineOf.getValue(index)
            if (text != oldText) line.text = line.text.replaceTextAfterBox(oldText, text)
        }
    }

    private fun String.replaceTextAfterBox(old: String, new: String): String {
        val start = indexOf(old, bulletOf(this).length + BOX_LENGTH)
        return replaceRange(start, start + old.length, new)
    }

    /** Adds each new item after the one before it, or before the first one that was there. */
    private fun addItems(result: MutableList<Line>, lineOf: Map<Int, Line>, edited: List<EditedItem>) {
        var previous: Line? = null
        edited.forEachIndexed { position, item ->
            previous = if (item.index != null) {
                lineOf.getValue(item.index)
            } else {
                val next = edited.drop(position + 1).firstNotNullOfOrNull { it.index }?.let(lineOf::getValue)
                addItem(result, item.text, previous, next)
            }
        }
    }

    private fun addItem(result: MutableList<Line>, text: String, previous: Line?, next: Line?): Line {
        // Above a nested item, the new one belongs to the same level. Otherwise it would take the nested ones over.
        val isNested = previous != null && next?.isInside(previous) == true
        val model = if (previous == null || isNested) next else previous
        val bullet = model?.let { if (it === previous) nextBullet(it.text) else bulletOf(it.text) } ?: "- "
        val line = Line("$bullet[ ] $text", lineBreak, item = null)
        val position = when {
            previous == null && next == null -> result.size
            model === next -> result.indexOf(next)
            else -> contentEnd(result, result.indexOf(previous))
        }
        result.add(position, line)
        return line
    }

    /** Adds the line breaks between lines. The last line has one only if the file ended with one before. */
    private fun join(result: List<Line>): String {
        val endsWithBreak = lines.isEmpty() || lines.last().lineBreak.isNotEmpty()
        return result.withIndex().joinToString("") { (index, line) ->
            val isLast = index == result.lastIndex
            line.text + if (isLast) lineBreak.takeIf { endsWithBreak }.orEmpty() else line.lineBreak.ifEmpty { lineBreak }
        }
    }

    private companion object {
        /** The length of "[ ]". */
        const val BOX_LENGTH = 3
        val BULLET = Regex("""^\s*(?:[-*+]|\d{1,9}[.)])\s+""")
        val NUMBER = Regex("""\d+""")

        /** Returns everything before the checkbox. */
        fun bulletOf(line: String): String = BULLET.find(line)?.value.orEmpty()

        /** Returns the bullet for the line after this one. Numbers go up by one. */
        fun nextBullet(line: String): String =
            NUMBER.replace(bulletOf(line)) { number -> (number.value.toLong() + 1).toString() }
    }
}
