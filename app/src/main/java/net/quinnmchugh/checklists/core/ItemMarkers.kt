package net.quinnmchugh.checklists.core

/** Decides which markers the items in the files need, so that no two items on the watch share an ID. */
object ItemMarkers {
    /**
     * Adds missing markers and replaces repeated ones.
     *
     * Markers repeat when someone copies a line or a file. The original keeps its marker if the app knows which one it
     * is. Markers from other apps, such as Obsidian, stay as they are.
     *
     * Args:
     *   documents: All files, by the name of the list.
     *   previous: The lists as the app last saw them, by their current name.
     *   marked: The names of the lists in which every item needs a marker.
     *
     * Returns:
     *   All files with the right markers. Files that need no change are the same as before.
     */
    fun assign(
        documents: Map<String, ChecklistDocument>,
        previous: Map<String, ListState>,
        marked: Set<String>,
    ): Map<String, ChecklistDocument> {
        val ids = documents.mapValues { (name, document) -> document.itemIds(name) }
        val owners = findOwners(documents, ids, previous)
        val used = ids.values.flatten().toMutableSet()
        return documents.mapValues { (name, document) ->
            val occurrences = ItemId.occurrences(document.items.map { it.text })
            val markers = document.items.mapIndexed { index, item ->
                val id = ids.getValue(name)[index]
                val isTaken = owners[id]?.let { it != name } == true
                val newId = if (isTaken) ItemId.unusedId(name, item.text, occurrences[index], used) else id
                val isMissing = item.marker == null && (isTaken || name in marked)
                val isRepeated = item.marker?.let(ItemId::parseMarker)?.let { it != newId } == true
                if (isMissing || isRepeated) ItemId.toMarker(newId) else null
            }
            if (markers.any { it != null }) document.withMarkers(markers) else document
        }
    }

    /** Finds the list to which each marker of this app belongs. */
    private fun findOwners(
        documents: Map<String, ChecklistDocument>,
        ids: Map<String, List<UInt>>,
        previous: Map<String, ListState>,
    ): Map<UInt, String> {
        val previousIds = previous.mapValues { (_, list) -> list.itemIds().toSet() }
        return documents.flatMap { (name, document) ->
            document.items.zip(ids.getValue(name))
                .filter { (item, id) -> item.marker?.let(ItemId::parseMarker) == id }
                .map { (_, id) -> id to name }
        }.groupBy({ it.first }, { it.second }).mapValues { (id, names) ->
            names.firstOrNull { id in previousIds[it].orEmpty() } ?: names.first()
        }
    }
}
