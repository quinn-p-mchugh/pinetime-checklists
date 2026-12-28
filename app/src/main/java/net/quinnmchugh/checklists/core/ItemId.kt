package net.quinnmchugh.checklists.core

/**
 * Identifies items on the watch and in the history.
 *
 * An item can carry its ID in the file as a marker, like `- [ ] Stretch ^0k3f9a2`. Then it stays the same item when its
 * text or its list gets another name. Without a marker, the ID follows from the names of the list and the item. The
 * first marker an item gets contains that same ID, so nothing changes for the watch at that moment.
 */
object ItemId {
    private const val FNV_OFFSET = 0x811c9dc5u
    private const val FNV_PRIME = 0x01000193u
    private const val RADIX = 36
    private const val MARKER_LENGTH = 7
    private val MARKER = Regex("[0-9a-z]{$MARKER_LENGTH}")

    /**
     * Calculates the IDs of the items of one list.
     *
     * Args:
     *   list: The name of the list.
     *   texts: The texts of its items, in order.
     *   markers: The marker of each item, or null for items without one.
     *
     * Returns:
     *   One ID for each item. They are all different, even if texts or markers repeat.
     */
    fun forItems(list: String, texts: List<String>, markers: List<String?> = texts.map { null }): List<UInt> {
        val used = mutableSetOf<UInt>()
        val marked = markers.map { marker -> marker?.let { ofMarker(list, it) }?.takeIf(used::add) }
        val occurrences = occurrences(texts)
        return texts.indices.map { index -> marked[index] ?: unusedId(list, texts[index], occurrences[index], used) }
    }

    /** Writes an ID the way markers in files and the history contain it. */
    fun toMarker(id: UInt): String = id.toString(RADIX).padStart(MARKER_LENGTH, '0')

    /** Reads the ID from a marker of this app. Returns null for other markers, such as those of Obsidian. */
    fun parseMarker(marker: String): UInt? = if (MARKER.matches(marker)) marker.toUIntOrNull(RADIX) else null

    /** Numbers equal values: 1 for the first one, 2 for the second one, and so on. */
    fun <T> occurrences(values: List<T>): List<Int> {
        val seen = mutableMapOf<T, Int>()
        return values.map { value -> (seen.getOrDefault(value, 0) + 1).also { seen[value] = it } }
    }

    /**
     * Finds an ID that is not used yet, and marks it as used.
     *
     * Args:
     *   list: The name of the list.
     *   text: The text of the item.
     *   occurrence: The first number to try.
     *   used: The IDs that are taken.
     */
    fun unusedId(list: String, text: String, occurrence: Int, used: MutableSet<UInt>): UInt =
        generateSequence(occurrence) { it + 1 }.map { hash("$list\u0000$text\u0000$it") }.first(used::add)

    private fun ofMarker(list: String, marker: String): UInt = parseMarker(marker) ?: hash("$list\u0000^$marker")

    /** Calculates the 32-bit FNV-1a hash of a text. */
    private fun hash(text: String): UInt =
        text.encodeToByteArray().fold(FNV_OFFSET) { hash, byte -> (hash xor byte.toUByte().toUInt()) * FNV_PRIME }
}
