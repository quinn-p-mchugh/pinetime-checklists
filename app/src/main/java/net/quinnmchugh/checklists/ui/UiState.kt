package net.quinnmchugh.checklists.ui

import java.time.LocalDateTime
import net.quinnmchugh.checklists.core.ChecklistOverview
import net.quinnmchugh.checklists.core.ItemState
import net.quinnmchugh.checklists.core.ListOrder
import net.quinnmchugh.checklists.core.ListState
import net.quinnmchugh.checklists.core.ResetSchedule
import net.quinnmchugh.checklists.core.WatchContent
import net.quinnmchugh.checklists.core.WatchText
import net.quinnmchugh.checklists.core.localTimeOf
import net.quinnmchugh.checklists.sync.SyncProblem

/** Identifies an item on the screen. */
data class ItemKey(val list: String, val id: UInt)

/**
 * An item on the screen.
 *
 * @property depth How deep the item is nested.
 * @property heading The heading if the item is the first one below it, or null. See [ItemState.heading].
 */
data class ItemUi(
    val key: ItemKey,
    val text: String,
    val isChecked: Boolean,
    val depth: Int = 0,
    val heading: String? = null,
)

/** A line of a list on the screen. */
sealed interface ListRow {
    /**
     * @property text The heading. It is empty if it has no text, and null above the items without a heading.
     * @property first The item below the heading.
     */
    data class Heading(val text: String?, val first: ItemKey) : ListRow
    data class Item(val item: ItemUi) : ListRow
}

/**
 * A list on the screen.
 *
 * @property reset When the list clears, or null if it never does.
 * @property hidesChecked Whether checked items are hidden.
 * @property isOnWatch Whether the person wants the list on the watch.
 * @property fitsOnWatch Whether the watch has room for the list.
 * @property isShortcut Whether the list opens with a swipe on the watch face.
 * @property itemsNotOnWatch How many items the watch has no room for.
 * @property itemsCut How many items are too long for the watch.
 */
data class ListUi(
    val name: String,
    val items: List<ItemUi>,
    val reset: ResetSchedule? = null,
    val hidesChecked: Boolean = false,
    val hasInvalidReset: Boolean = false,
    val isOnWatch: Boolean = true,
    val fitsOnWatch: Boolean = true,
    val isShortcut: Boolean = false,
    val itemsNotOnWatch: Int = 0,
    val itemsCut: Int = 0,
) {
    val checkedCount: Int get() = items.count { it.isChecked }

    /** The items to show. A checked item stays while an open one is nested below it. */
    val shownItems: List<ItemUi> get() = if (hidesChecked) items.filterIndexed { index, _ -> isOpen(index) } else items

    /** The items to show, with the headings above them. A heading without items is left out. */
    val rows: List<ListRow>
        get() {
            val shown = shownItems.map { it.key }.toSet()
            var heading: String? = null
            // Without any headings, there is nothing to tell apart
            var isHeadingDue = items.any { it.heading != null }
            return items.flatMap { item ->
                if (item.heading != null) {
                    heading = item.heading
                    isHeadingDue = true
                }
                if (item.key !in shown) return@flatMap emptyList()
                val above = if (isHeadingDue) ListRow.Heading(heading, item.key) else null
                isHeadingDue = false
                listOfNotNull(above, ListRow.Item(item))
            }
        }

    /** Whether an item or one nested below it is not checked. */
    private fun isOpen(index: Int): Boolean {
        val nested = items.drop(index + 1).takeWhile { it.depth > items[index].depth }
        return !items[index].isChecked || nested.any { !it.isChecked }
    }

    /** Whether something about this list needs attention. */
    val hasWarning: Boolean get() = hasInvalidReset || !fitsOnWatch || itemsNotOnWatch > 0 || itemsCut > 0

    companion object {
        /**
         * Prepares a list for the screen.
         *
         * Args:
         *   overview: The saved state.
         *   name: The name of the list.
         *   unsavedChecks: Changes that are still being saved.
         *
         * Returns:
         *   The list, or null if there is none with that name.
         */
        fun of(overview: ChecklistOverview, name: String?, unsavedChecks: Map<ItemKey, Boolean> = emptyMap()): ListUi? {
            val index = overview.lists.indexOfFirst { it.name == name }
            val list = overview.lists.getOrNull(index) ?: return null
            val watchItemCount = overview.watchContent.itemCounts[index]
            val items = list.items.zip(list.itemIds()) { item, id ->
                val key = ItemKey(list.name, id)
                ItemUi(key, item.text, unsavedChecks[key] ?: item.isChecked, item.depth, item.heading)
            }
            return ListUi(
                name = list.name,
                items = items,
                reset = list.reset,
                hidesChecked = list.hidesChecked,
                hasInvalidReset = list.name in overview.invalidResets,
                isShortcut = list.name == overview.shortcutList,
                isOnWatch = list.isOnWatch,
                fitsOnWatch = watchItemCount != null || !list.isOnWatch || list.items.isEmpty(),
                itemsNotOnWatch = watchItemCount?.let { list.items.size - it } ?: 0,
                itemsCut = list.items.take(watchItemCount ?: 0).count {
                    WatchText.convert(it.text, Int.MAX_VALUE).length > WatchContent.MAX_TEXT_LENGTH
                },
            )
        }
    }
}

/**
 * @property lastContact When the watch last wrote, or null if it never did.
 * @property hasCurrentLists Whether the watch had the current lists then.
 * @property isOtherWaiting Whether another watch tried to sync.
 */
data class WatchUi(
    val lastContact: LocalDateTime? = null,
    val hasCurrentLists: Boolean = false,
    val isOtherWaiting: Boolean = false,
)

data class FolderStatus(val isChosen: Boolean = false, val name: String? = null, val isLoading: Boolean = true)

/**
 * Everything the screens show.
 *
 * @property fileNames The names of all markdown files. A new list cannot have the same name.
 * @property order How the lists are sorted.
 */
data class UiState(
    val folder: FolderStatus = FolderStatus(isChosen = true),
    val lists: List<ListUi> = emptyList(),
    val fileNames: List<String> = emptyList(),
    val order: ListOrder = ListOrder(),
    val unreadableFiles: List<String> = emptyList(),
    val watch: WatchUi = WatchUi(),
    val problem: SyncProblem? = null,
) {
    companion object {
        /** Combines the saved state with changes that are still being saved. */
        fun of(
            overview: ChecklistOverview,
            problem: SyncProblem?,
            unsavedChecks: Map<ItemKey, Boolean>,
            folder: FolderStatus,
            otherWatch: String?,
        ) = UiState(
            folder = folder,
            lists = overview.lists.mapNotNull { ListUi.of(overview, it.name, unsavedChecks) },
            fileNames = overview.fileNames,
            order = overview.order,
            unreadableFiles = overview.unreadableFiles,
            watch = WatchUi(
                lastContact = overview.watch.lastContact?.let(::localTimeOf),
                hasCurrentLists = overview.watch.revision == overview.watchContent.revision,
                isOtherWaiting = otherWatch != null,
            ),
            problem = problem,
        )
    }
}
