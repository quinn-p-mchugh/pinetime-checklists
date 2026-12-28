package net.quinnmchugh.checklists.core

/** Identifies items by their list and text, so that an item keeps its identity when it moves within a file. */
object ItemId {
    private const val FNV_OFFSET = 0x811c9dc5u
    private const val FNV_PRIME = 0x01000193u

    /**
     * Calculates the IDs of the items of one list.
     *
     * Args:
     *   list: The name of the list.
     *   texts: The texts of its items, in order. Equal texts get different IDs.
     *
     * Returns:
     *   One ID for each text.
     */
    fun forItems(list: String, texts: List<String>): List<UInt> {
        return texts.zip(occurrences(texts)).map { (text, occurrence) -> hash("$list\u0000$text\u0000$occurrence") }
    }

    /** Numbers equal values: 1 for the first one, 2 for the second one, and so on. */
    fun <T> occurrences(values: List<T>): List<Int> {
        val seen = mutableMapOf<T, Int>()
        return values.map { value -> (seen.getOrDefault(value, 0) + 1).also { seen[value] = it } }
    }

    /** Calculates the 32-bit FNV-1a hash of a text. */
    private fun hash(text: String): UInt =
        text.encodeToByteArray().fold(FNV_OFFSET) { hash, byte -> (hash xor byte.toUByte().toUInt()) * FNV_PRIME }
}
