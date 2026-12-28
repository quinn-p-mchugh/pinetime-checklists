package net.quinnmchugh.checklists.core

import kotlinx.serialization.Serializable

/**
 * An item while someone edits the list.
 *
 * @property key Identifies the row on the screen.
 * @property index The place of the item in the file, or null if it is new.
 * @property group Items can only move within their group. See [ItemEditor.groups].
 * @property depth How deep the item is nested.
 * @property section Counts the headings above the item. See [DocumentItem.section].
 * @property heading The heading of the section, or null if there is none.
 */
@Serializable
data class DraftItem(
    val key: Int,
    val index: Int?,
    val text: String,
    val group: Int,
    val depth: Int,
    val section: Int = 0,
    val heading: String? = null,
)

/**
 * The items of a list while someone edits them. Every change returns a new draft.
 *
 * @property list The name of the list.
 * @property source The text of the file when the editing started.
 * @property items The items in their current order.
 */
@Serializable
data class ListDraft(val list: String, val source: String, val items: List<DraftItem>) {
    private val nextKey: Int get() = (items.maxOfOrNull { it.key } ?: -1) + 1

    /** Whether saving would change nothing. */
    val isUnchanged: Boolean get() = this.toEditedItems() == of(list, source).toEditedItems()

    /** The items that were in the file and now have no text. Saving deletes them. */
    val emptiedItems: List<DraftItem> get() = items.filter { it.index != null && it.text.isBlank() }

    /**
     * Changes the text of an item. Line breaks split it into several items.
     *
     * Args:
     *   key: The item.
     *   text: What the text field contains now.
     *
     * Returns:
     *   The new draft, and the item that should have the focus.
     */
    fun withText(key: Int, text: String): Pair<ListDraft, Int> {
        val position = items.indexOfFirst { it.key == key }
        val item = items.getOrNull(position) ?: return this to key
        val parts = splitItems(text)
        val added = parts.drop(1).mapIndexed { offset, part -> newItem(nextKey + offset, part, position) }
        val changed = items.toMutableList()
        changed[position] = item.copy(text = parts.first())
        changed.addAll(position + 1, added)
        return copy(items = changed) to (added.lastOrNull()?.key ?: key)
    }

    /** The text that an item has in the file, or an empty one for new items. */
    fun originalText(item: DraftItem): String =
        item.index?.let { ChecklistDocument(source).items.getOrNull(it)?.text }.orEmpty()

    /** Adds an empty item after another one. Returns the new draft and the new item. */
    fun withNewItem(key: Int): Pair<ListDraft, Int> {
        val position = items.indexOfFirst { it.key == key }
        return with(position + 1, newItem(nextKey, "", position))
    }

    /** Adds an empty item at the end. It is not nested. Returns the new draft and the new item. */
    fun withNewItem(): Pair<ListDraft, Int> =
        with(items.size, newItem(nextKey, "", items.indexOfLast { it.depth == 0 }).copy(depth = 0))

    private fun with(position: Int, item: DraftItem): Pair<ListDraft, Int> =
        copy(items = items.toMutableList().apply { add(position, item) }) to item.key

    /** Removes an item. What was nested below it moves out by one level. */
    fun without(key: Int): ListDraft {
        val position = items.indexOfFirst { it.key == key }
        if (position < 0) return this
        val nested = position + 1 until blockEnd(position)
        val changed = items.mapIndexed { index, item -> if (index in nested) item.copy(depth = item.depth - 1) else item }
        return copy(items = changed.filter { it.key != key })
    }

    /** Takes over the items of an earlier draft, but keeps texts that have changed since. */
    fun withItemsOf(earlier: ListDraft): ListDraft {
        val texts = items.associate { it.key to it.text }
        return copy(items = earlier.items.map { it.copy(text = texts[it.key] ?: it.text) })
    }

    /** The keys of the items nested below an item. They move with it. */
    fun nestedIn(key: Int): Set<Int> {
        val position = items.indexOfFirst { it.key == key }
        return if (position < 0) emptySet() else items.subList(position + 1, blockEnd(position)).map { it.key }.toSet()
    }

    /** Moves an item one place up, together with what is nested below it. Returns null if it cannot go there. */
    fun movedUp(key: Int): ListDraft? {
        val position = items.indexOfFirst { it.key == key }
        val previous = (position - 1 downTo 0).firstOrNull { items[it].depth <= items[position].depth } ?: return null
        return if (areSiblings(previous, position)) withSwapped(previous, position) else null
    }

    /** Moves an item one place down, together with what is nested below it. Returns null if it cannot go there. */
    fun movedDown(key: Int): ListDraft? {
        val position = items.indexOfFirst { it.key == key }
        if (position < 0) return null
        val next = blockEnd(position)
        return if (areSiblings(position, next)) withSwapped(position, next) else null
    }

    /**
     * Moves an item while someone drags it.
     *
     * Args:
     *   key: The item.
     *   target: The item whose place it should take.
     *
     * Returns:
     *   The new draft. It is the same as before if the item cannot go there, or would end up between nested items.
     */
    fun dragged(key: Int, target: Int): ListDraft {
        val from = items.indexOfFirst { it.key == key }
        val to = items.indexOfFirst { it.key == target }
        if (from < 0 || to < 0) return this
        val steps = generateSequence(this) { if (to < from) it.movedUp(key) else it.movedDown(key) }
        // The block of the item ends up where the target was
        return steps.firstOrNull { step ->
            val position = step.items.indexOfFirst { it.key == key }
            if (to < from) position == to else step.blockEnd(position) == to + 1
        } ?: this
    }

    /** Finds the first item after those that are nested below an item. */
    private fun blockEnd(position: Int): Int =
        (position + 1..items.lastIndex).firstOrNull { items[it].depth <= items[position].depth } ?: items.size

    private fun areSiblings(first: Int, second: Int): Boolean {
        val next = items.getOrNull(second) ?: return false
        return next.depth == items[first].depth && next.group == items[first].group
    }

    /** Swaps two items that follow each other, with what is nested below them. */
    private fun withSwapped(first: Int, second: Int): ListDraft {
        val end = blockEnd(second)
        val swapped = items.subList(second, end) + items.subList(first, second)
        return copy(items = items.take(first) + swapped + items.drop(end))
    }

    /** Returns the items for [ItemEditor], without empty ones and without "- [ ]" that someone typed or pasted. */
    fun toEditedItems(): List<EditedItem> =
        items.map { EditedItem(it.index, it.text.replace(CHECKBOX, "").trim(), it.depth) }
            .filter { it.text.isNotEmpty() }

    /** Creates an item that looks and moves like the one before it, or like the nested ones that follow. */
    private fun newItem(key: Int, text: String, previous: Int): DraftItem {
        val before = items.getOrNull(previous)
        val after = items.getOrNull(previous + 1)
        val model = if (before == null || (after != null && after.depth > before.depth)) after else before
        return model?.copy(key = key, index = null, text = text) ?: DraftItem(key, index = null, text, group = 0, depth = 0)
    }

    companion object {
        private val LINE_BREAK = Regex("\r\n|\r|\n")
        private const val BULLET = """^\s*(?:[-*+]|\d{1,9}[.)])\s+"""
        private val CHECKBOX = Regex("""$BULLET\[[ xX]]\s+""")
        private val LIST_PREFIX = Regex("""$BULLET(?:\[[ xX]]\s+)?""")

        /** Starts editing a file. */
        fun of(list: String, source: String): ListDraft {
            val document = ChecklistDocument(source)
            val groups = ItemEditor(document).groups
            val items = document.items.mapIndexed { index, item ->
                DraftItem(key = index, index, item.text, groups[index], item.depth, item.section, item.heading)
            }
            return ListDraft(list, source, items)
        }

        /**
         * Splits text into items at line breaks. If every line has a bullet, it is a pasted list, so bullets are removed.
         *
         * Returns:
         *   At least one text. The last one is empty if the text ends with a line break, so that typing can go on there.
         */
        fun splitItems(text: String): List<String> {
            val lines = text.split(LINE_BREAK)
            if (lines.size == 1) return lines
            val filled = lines.filter { it.isNotBlank() }
            val isPastedList = filled.size > 1 && filled.all(LIST_PREFIX::containsMatchIn)
            val parts = if (isPastedList) lines.map { it.replace(LIST_PREFIX, "") } else lines
            return parts.filterIndexed { index, part -> index == 0 || index == parts.lastIndex || part.isNotBlank() }
        }
    }
}
