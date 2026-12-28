package net.quinnmchugh.checklists.core

import kotlinx.serialization.Serializable

/**
 * An item while someone edits the list.
 *
 * @property key Identifies the row on the screen.
 * @property index The place of the item in the file, or null if it is new.
 * @property group Items can only move within their group. See [ItemEditor.groups].
 * @property depth How deep the item is nested.
 */
@Serializable
data class DraftItem(val key: Int, val index: Int?, val text: String, val group: Int, val depth: Int)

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

    /** Adds an empty item after another one, or at the end if [key] is null. Returns the new draft and the new item. */
    fun withNewItem(key: Int? = null): Pair<ListDraft, Int> {
        val position = if (key == null) items.lastIndex else items.indexOfFirst { it.key == key }
        val item = newItem(nextKey, "", position)
        return copy(items = items.toMutableList().apply { add(position + 1, item) }) to item.key
    }

    fun without(key: Int): ListDraft = copy(items = items.filter { it.key != key })

    /** Whether an item can go to the place of another one. */
    fun canMove(from: Int, to: Int): Boolean =
        from in items.indices && to in items.indices &&
            (minOf(from, to)..maxOf(from, to)).all { items[it].group == items[from].group }

    /** Moves an item to another place. Changes nothing if it cannot go there. */
    fun moved(from: Int, to: Int): ListDraft =
        if (canMove(from, to)) copy(items = items.toMutableList().apply { add(to, removeAt(from)) }) else this

    /** Returns the items for [ItemEditor], without empty ones and without "- [ ]" that someone typed or pasted. */
    fun toEditedItems(): List<EditedItem> =
        items.map { EditedItem(it.index, it.text.replace(CHECKBOX, "").trim()) }.filter { it.text.isNotEmpty() }

    /** Creates an item that looks and moves like the one before it, or like the nested ones that follow. */
    private fun newItem(key: Int, text: String, previous: Int): DraftItem {
        val before = items.getOrNull(previous)
        val after = items.getOrNull(previous + 1)
        val model = if (before == null || (after != null && after.depth > before.depth)) after else before
        return DraftItem(key, index = null, text, model?.group ?: 0, model?.depth ?: 0)
    }

    companion object {
        private val LINE_BREAK = Regex("\r\n|\r|\n")
        private const val BULLET = """^\s*(?:[-*+]|\d{1,9}[.)])\s+"""
        private val CHECKBOX = Regex("""$BULLET\[[ xX]]\s+""")
        private val LIST_PREFIX = Regex("""$BULLET(?:\[[ xX]]\s+)?""")

        /** Starts editing a file. */
        fun of(list: String, source: String): ListDraft {
            val document = ChecklistDocument(source)
            val editor = ItemEditor(document)
            val items = document.items.mapIndexed { index, item ->
                DraftItem(key = index, index, item.text, editor.groups[index], editor.depths[index])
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
