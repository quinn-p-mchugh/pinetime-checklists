package net.quinnmchugh.checklists.core

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32

/**
 * The lists in the form the watch stores them. The format is described in the firmware's doc/ChecklistService.md.
 *
 * @property bytes The encoded lists.
 * @property items The items on the watch, in its order.
 * @property itemCounts How many items of each list are on the watch, by the place of the list in the app's state. It has no
 *   entry for lists that are not on the watch.
 */
class WatchContent private constructor(val bytes: ByteArray, val items: List<Item>, val itemCounts: Map<Int, Int>) {
    /** An item on the watch, with its place in the app's state. */
    data class Item(val id: UInt, val listIndex: Int, val itemIndex: Int)

    /** A checksum that identifies this content. */
    val revision: UInt = CRC32().apply { update(bytes) }.value.toUInt()

    /** Keeps track of the room that is left on the watch. */
    private class Room(private var bytes: Int) {
        private var items = MAX_ITEMS

        /** Uses the room for an item. Returns false if it does not fit. */
        fun takeItem(text: String): Boolean {
            val size = ENTRY_SIZE + text.length
            if (items == 0 || bytes < size) return false
            items--
            bytes -= size
            return true
        }
    }

    companion object {
        const val MAX_LISTS = 40
        const val MAX_ITEMS_PER_LIST = 100
        const val MAX_ITEMS = 1400
        const val MAX_NAME_LENGTH = 30
        const val MAX_TEXT_LENGTH = 100

        private const val MAX_SIZE = 65_000
        private const val FORMAT: Byte = 1
        private const val HEADER_SIZE = 4
        private const val ENTRY_SIZE = 8
        private const val NO_RESET = 0xFFFF

        /** Marks the first item of the list that a swipe on the watch face opens. */
        private const val SHORTCUT_FLAG = 1

        /** Above it, one bit for each day on which the list does not clear. */
        private const val SKIPPED_DAYS_SHIFT = 1

        /**
         * Encodes the lists that fit on the watch.
         *
         * Args:
         *   lists: The lists. The watch gets the first [MAX_LISTS] that have items and belong on it, and of each list the
         *     first items that fit.
         *   shortcut: The name of the list that opens with a swipe on the watch face, or null.
         *
         * Returns:
         *   The content for the watch.
         */
        fun of(lists: List<ListState>, shortcut: String? = null): WatchContent {
            val places = lists.indices.filter { lists[it].isOnWatch && lists[it].items.isNotEmpty() }.take(MAX_LISTS)
            val watchLists = places.map(lists::get)
            val names = watchLists.map { WatchText.convert(it.name, MAX_NAME_LENGTH) }
            val room = Room(MAX_SIZE - HEADER_SIZE - names.sumOf { ENTRY_SIZE + it.length })
            val textsByList = watchLists.map { textsThatFit(it, room) }
            val items = watchLists.flatMapIndexed { index, list ->
                list.itemIds().take(textsByList[index].size).mapIndexed { itemIndex, id -> Item(id, places[index], itemIndex) }
            }
            val flags = lists.map { list ->
                (if (list.name == shortcut) SHORTCUT_FLAG else 0) or (list.skippedDays shl SKIPPED_DAYS_SHIFT)
            }
            val itemCounts = textsByList.map { it.size }
            val texts = textsByList.flatten()

            val textStart = HEADER_SIZE + ENTRY_SIZE * (watchLists.size + items.size)
            val size = textStart + (names + texts).sumOf { it.length }
            val buffer = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
            buffer.put(FORMAT).put(watchLists.size.toByte()).putShort(items.size.toShort())
            writeLists(buffer, watchLists, names, itemCounts, textStart)
            writeItems(buffer, items, texts, textStart + names.sumOf { it.length }, flags)
            (names + texts).forEach { buffer.put(it.toByteArray(Charsets.US_ASCII)) }
            return WatchContent(buffer.array(), items, places.zip(itemCounts).toMap())
        }

        private fun textsThatFit(list: ListState, room: Room): List<String> = list.items
            .take(MAX_ITEMS_PER_LIST)
            .map { WatchText.convert(it.text, MAX_TEXT_LENGTH) }
            .takeWhile(room::takeItem)

        private fun writeLists(
            buffer: ByteBuffer,
            lists: List<ListState>,
            names: List<String>,
            itemCounts: List<Int>,
            textStart: Int,
        ) {
            var textPosition = textStart
            var firstItem = 0
            lists.forEachIndexed { index, list ->
                val nameLength = names[index].length
                buffer.putShort(textPosition.toShort()).put(nameLength.toByte()).put(itemCounts[index].toByte())
                buffer.putShort(firstItem.toShort()).putShort((list.resetMinute ?: NO_RESET).toShort())
                textPosition += nameLength
                firstItem += itemCounts[index]
            }
        }

        private fun writeItems(
            buffer: ByteBuffer,
            items: List<Item>,
            texts: List<String>,
            textStart: Int,
            flags: List<Int>,
        ) {
            var textPosition = textStart
            items.zip(texts).forEach { (item, text) ->
                buffer.putInt(item.id.toInt()).putShort(textPosition.toShort()).put(text.length.toByte())
                buffer.put(if (item.itemIndex == 0) flags[item.listIndex].toByte() else 0)
                textPosition += text.length
            }
        }
    }
}
