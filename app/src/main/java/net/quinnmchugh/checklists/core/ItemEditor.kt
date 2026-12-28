package net.quinnmchugh.checklists.core

/**
 * An item in the editor.
 *
 * @property index The place of the item in the file before the changes, or null if it is new.
 * @property text Its text. It is one line and not empty.
 * @property depth How deep it is nested. It matters only for new items and to find their neighbors.
 * @property section The number of the section it should be in. See [DocumentSection.number].
 * @property group Items on the top level with the same number stay together. See [ItemEditor.groups].
 * @property isMoved Whether the item leaves its group. It is on the top level then.
 */
data class EditedItem(
    val index: Int?,
    val text: String,
    val depth: Int = 0,
    val section: Int = 0,
    val group: Int = 0,
    val isMoved: Boolean = false,
)

/**
 * Applies the changes of the item editor to a file.
 *
 * An item moves together with everything that is nested below it. Headings and other text stay where they are.
 * Create a new editor for each change.
 */
class ItemEditor(private val document: ChecklistDocument) {
    /** A line of the file. [item] is the place of its item and [section] the number of its heading, if it has one. */
    private class Line(var text: String, val lineBreak: String, val item: Int? = null, val section: Int? = null) {
        val indent: String get() = text.takeWhile { it == ' ' || it == '\t' }
        val isBlank: Boolean get() = text.isBlank()

        fun isInside(other: Line): Boolean = !isBlank && indent.length > other.indent.length
    }

    private val lineBreak = if (document.source.contains("\r\n")) "\r\n" else "\n"
    private val lines = readLines()
    private val lineOf = lines.filter { it.item != null }.associateBy { checkNotNull(it.item) }

    /** How many lines come before the first section. */
    private val frontLines = document.source.take(document.bodyStart).count { it == '\n' }

    /**
     * The group of each item, in the order of the file.
     *
     * A group is a run of items on the same level, with nothing between them except what is nested below them.
     */
    val groups: List<Int> = findGroups()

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
        val moved = edited.indexOfFirst { it.isMoved }
        if (moved >= 0) {
            val (document, items) = moveToGroup(edited, moved)
            return ItemEditor(document).apply(items)
        }
        val result = lines.toMutableList()
        val order = edited.mapNotNull { it.index }
        moveItems(result, order)
        deleteItems(result, kept = order.toSet())
        renameItems(edited)
        addItems(result, edited)
        return ChecklistDocument(join(result))
    }

    /**
     * Moves an item to the end of the group of its new neighbor, or to the end of its new section if that has no items.
     *
     * Args:
     *   edited: The items in their new order.
     *   position: The place of the item in this order.
     *
     * Returns:
     *   The changed document, and the items with their places in it. The order within the group may still be wrong.
     */
    private fun moveToGroup(edited: List<EditedItem>, position: Int): Pair<ChecklistDocument, List<EditedItem>> {
        val line = lineOf.getValue(checkNotNull(edited[position].index))
        val neighbor = findNeighbor(edited, position)?.let { index ->
            groups.indices.last { groups[it] == groups[index] && lineOf[it] !== line }.let(lineOf::getValue)
        }
        val result = lines.toMutableList()
        val block = cut(result, line)
        val bullet = neighbor?.let { nextBullet(it.text) } ?: NUMBER.replace(bulletOf(line.text).trimStart(), "1")
        withBullet(block, bullet)
        if (neighbor != null) {
            result.addAll(contentEnd(result, result.indexOf(neighbor)), block)
        } else {
            addToSection(result, block, edited[position].section)
        }
        val newIndexOf = result.mapNotNull { it.item }.withIndex().associate { (new, old) -> old to new }
        val items = edited.mapIndexed { place, item ->
            item.copy(index = item.index?.let(newIndexOf::getValue), isMoved = item.isMoved && place != position)
        }
        return ChecklistDocument(join(result)) to items
    }

    /** Finds an item that is already in the section that an item moves to. It is in the same group if possible. */
    private fun findNeighbor(edited: List<EditedItem>, position: Int): Int? {
        val item = edited[position]
        val candidates = (edited.take(position).asReversed() + edited.drop(position + 1))
            .filter { it.index != null && !it.isMoved && it.depth == 0 && it.section == item.section }
        return (candidates.firstOrNull { it.group == item.group } ?: candidates.firstOrNull())?.index
    }

    /** Takes a line out, with what is nested below it. Of two blank lines around it, one stays. */
    private fun cut(result: MutableList<Line>, line: Line): List<Line> {
        val start = result.indexOf(line)
        val block = result.subList(start, contentEnd(result, start)).toList()
        repeat(block.size) { result.removeAt(start) }
        val isAfterBlank = start > frontLines && result[start - 1].isBlank
        if (isAfterBlank && result.getOrNull(start)?.isBlank != false) result.removeAt(start - 1)
        return block
    }

    /** Adds lines at the end of a section, with a blank line before the next heading. */
    private fun addToSection(result: MutableList<Line>, added: List<Line>, section: Int) {
        val start = if (section == 0) frontLines else result.indexOfFirst { it.section == section } + 1
        val end = (start until result.size).firstOrNull { result[it].section != null }
        val position = when (end) {
            null -> result.size
            else -> (end downTo start + 1).firstOrNull { !result[it - 1].isBlank } ?: start
        }
        val gap = if (position == end) listOf(Line("", lineBreak)) else emptyList()
        result.addAll(position, added + gap)
    }

    private fun readLines(): List<Line> {
        val source = document.source
        val itemAt = document.items.withIndex().associate { (index, item) -> item.markPosition to index }
        val sectionAt = document.headings.associate { it.start to it.number }
        val result = mutableListOf<Line>()
        var start = 0
        while (start < source.length) {
            val end = source.indexOf('\n', start).let { if (it < 0) source.length else it + 1 }
            val text = source.substring(start, end).removeSuffix("\n").removeSuffix("\r")
            val item = (start until start + text.length).firstNotNullOfOrNull { itemAt[it] }
            result += Line(text, source.substring(start + text.length, end), item, sectionAt[start])
            start = end
        }
        return result
    }

    private fun findGroups(): List<Int> {
        /** The items above the current line that can still get a sibling, as their indent and group. */
        val open = ArrayDeque<Pair<Int, Int>>()
        var last = -1
        return lines.filterNot { it.isBlank }.mapNotNull { line ->
            while (open.isNotEmpty() && open.last().first > line.indent.length) open.removeLast()
            val sibling = open.lastOrNull()?.takeIf { it.first == line.indent.length }
            when {
                // Other text on the same level ends the group
                line.item == null -> null.also { if (sibling != null) open.removeLast() }
                sibling != null -> sibling.second
                else -> (++last).also { open += line.indent.length to it }
            }
        }
    }

    /** Deletes items. What was nested below them moves out by one level, so that nothing else is lost. */
    private fun deleteItems(result: MutableList<Line>, kept: Set<Int>) {
        result.filter { it.item != null && it.item !in kept }.forEach { line ->
            val index = result.indexOf(line)
            val content = result.subList(index + 1, contentEnd(result, index)).filterNot { it.isBlank }
            // Each direct child gets the indent of the deleted item, even if they were indented differently
            var childIndent = Int.MAX_VALUE
            content.forEach {
                childIndent = minOf(childIndent, it.indent.length)
                it.text = line.indent + it.text.drop(childIndent)
            }
            result.removeAt(index)
        }
    }

    /** Finds the end of what is nested below a line. Blank lines after it do not count. */
    private fun contentEnd(all: List<Line>, index: Int): Int {
        val next = (index + 1 until all.size).firstOrNull { !all[it].isBlank && !all[it].isInside(all[index]) } ?: all.size
        return (next downTo index + 2).firstOrNull { !all[it - 1].isBlank } ?: (index + 1)
    }

    /** Puts the items of each group in their new order. The bullets stay where they are, so numbers keep counting up. */
    private fun moveItems(result: MutableList<Line>, order: List<Int>) {
        groups.indices.groupBy(groups::get).values.forEach { group ->
            val newOrder = orderOf(group, order)
            if (newOrder != group) reorder(result, group.map(lineOf::getValue), newOrder.map(lineOf::getValue))
        }
    }

    /**
     * Finds the new order of a group. Items that will be deleted stay in front of what was nested below them, or else
     * behind the item that was before them.
     */
    private fun orderOf(group: List<Int>, order: List<Int>): List<Int> {
        val placeOf = order.withIndex().associate { (place, item) -> item to place }
        val firstPlaceOf = group.associateWith { item -> subtree(item).mapNotNull(placeOf::get).minOrNull() }
        val result = group.filter { firstPlaceOf[it] != null }.sortedBy { firstPlaceOf[it] }.toMutableList()
        group.forEachIndexed { index, item ->
            if (firstPlaceOf[item] == null) result.add(result.indexOf(group.getOrNull(index - 1)) + 1, item)
        }
        return result
    }

    /** Returns an item and those nested below it. */
    private fun subtree(item: Int): List<Int> {
        val depths = document.items.map { it.depth }
        return listOf(item) + (item + 1..depths.lastIndex).takeWhile { depths[it] > depths[item] }
    }

    /** Swaps the blocks of items that are next to each other. Blank lines between them stay where they are. */
    private fun reorder(result: MutableList<Line>, old: List<Line>, new: List<Line>) {
        val blocks = old.associateWith { line ->
            val start = result.indexOf(line)
            result.subList(start, contentEnd(result, start)).toList()
        }
        val start = result.indexOf(old.first())
        val bullets = old.map { bulletOf(it.text) }
        val gaps = old.zipWithNext { line, next ->
            result.subList(result.indexOf(line) + blocks.getValue(line).size, result.indexOf(next)).toList()
        }
        repeat(blocks.values.sumOf { it.size } + gaps.sumOf { it.size }) { result.removeAt(start) }
        val moved = new.flatMapIndexed { place, line ->
            withBullet(blocks.getValue(line), bullets[place]) + gaps.getOrElse(place) { emptyList() }
        }
        result.addAll(start, moved)
    }

    /** Changes the bullet of an item. If the new one is wider or narrower, what is nested below moves with it. */
    private fun withBullet(block: List<Line>, bullet: String): List<Line> {
        val line = block.first()
        val oldBullet = bulletOf(line.text)
        line.text = bullet + line.text.drop(oldBullet.length)
        val nested = block.drop(1).filterNot { it.isBlank }
        val room = (nested.minOfOrNull { it.indent.length } ?: 0) - line.indent.length - 1
        val change = (bullet.length - oldBullet.length).coerceAtLeast(-room)
        nested.forEach { it.text = if (change > 0) " ".repeat(change) + it.text else it.text.drop(-change) }
        return block
    }

    private fun renameItems(edited: List<EditedItem>) {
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

    /** Adds each new item next to the closest one on its level in the same section. */
    private fun addItems(result: MutableList<Line>, edited: List<EditedItem>) {
        val added = mutableListOf<Line>()
        edited.forEachIndexed { position, item ->
            added += if (item.index != null) {
                lineOf.getValue(item.index)
            } else {
                val above = (position - 1 downTo 0).firstOrNull {
                    edited[it].section == item.section && edited[it].depth <= item.depth
                }
                val below = edited.drop(position + 1).firstOrNull {
                    it.index != null && it.section == item.section && it.depth <= item.depth
                }
                addItem(
                    result,
                    item,
                    previous = above?.takeIf { edited[it].depth == item.depth }?.let(added::get),
                    next = below?.takeIf { it.depth == item.depth }?.let { lineOf[it.index] },
                    parent = above?.let(added::get),
                )
            }
        }
    }

    private fun addItem(result: MutableList<Line>, item: EditedItem, previous: Line?, next: Line?, parent: Line?): Line {
        val bullet = when {
            previous != null -> nextBullet(previous.text)
            next != null -> bulletOf(next.text)
            parent != null -> parent.indent + " ".repeat(bulletOf(parent.text).length - parent.indent.length) + "- "
            else -> "- "
        }
        val position = when {
            previous != null -> contentEnd(result, result.indexOf(previous))
            next != null -> result.indexOf(next)
            parent != null -> contentEnd(result, result.indexOf(parent))
            else -> null
        }
        val line = Line("$bullet[ ] ${item.text}", lineBreak)
        if (position != null) result.add(position, line) else addToSection(result, listOf(line), item.section)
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
