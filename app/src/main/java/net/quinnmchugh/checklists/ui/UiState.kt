package net.quinnmchugh.checklists.ui

import java.time.LocalDateTime
import java.time.LocalTime
import net.quinnmchugh.checklists.core.ChecklistOverview
import net.quinnmchugh.checklists.core.ListOrder
import net.quinnmchugh.checklists.core.ListState
import net.quinnmchugh.checklists.core.WatchContent
import net.quinnmchugh.checklists.core.WatchText
import net.quinnmchugh.checklists.core.localTimeOf
import net.quinnmchugh.checklists.sync.SyncProblem

/** Identifies an item on the screen. */
data class ItemKey(val list: String, val id: UInt)

data class ItemUi(val key: ItemKey, val text: String, val isChecked: Boolean)

/**
 * A list on the screen.
 *
 * @property isOnWatch Whether the person wants the list on the watch.
 * @property fitsOnWatch Whether the watch has room for the list.
 * @property isShortcut Whether the list opens with a swipe on the watch face.
 * @property itemsNotOnWatch How many items the watch has no room for.
 * @property itemsCut How many items are too long for the watch.
 */
data class ListUi(
    val name: String,
    val items: List<ItemUi>,
    val resetTime: LocalTime? = null,
    val hasInvalidReset: Boolean = false,
    val isOnWatch: Boolean = true,
    val fitsOnWatch: Boolean = true,
    val isShortcut: Boolean = false,
    val itemsNotOnWatch: Int = 0,
    val itemsCut: Int = 0,
) {
    val checkedCount: Int get() = items.count { it.isChecked }

    /** Whether something about this list needs attention. */
    val hasWarning: Boolean get() = hasInvalidReset || !fitsOnWatch || itemsNotOnWatch > 0 || itemsCut > 0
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
            lists = overview.lists.mapIndexed { index, list ->
                listUi(list, overview.watchContent.itemCounts[index], unsavedChecks).copy(
                    hasInvalidReset = list.name in overview.invalidResets,
                    isShortcut = list.name == overview.shortcutList,
                )
            },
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

        private fun listUi(list: ListState, watchItemCount: Int?, unsavedChecks: Map<ItemKey, Boolean>): ListUi {
            val items = list.items.zip(list.itemIds()) { item, id ->
                val key = ItemKey(list.name, id)
                ItemUi(key, item.text, unsavedChecks[key] ?: item.isChecked)
            }
            return ListUi(
                name = list.name,
                items = items,
                resetTime = list.resetTime,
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
