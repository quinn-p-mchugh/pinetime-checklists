package net.quinnmchugh.checklists.core

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset
import kotlinx.serialization.Serializable

/**
 * An item as the app last saw it.
 *
 * @property text The text in the markdown file.
 * @property isChecked Whether the box is checked.
 * @property changedAt When the box last changed, in local seconds since 1970. It is 0 if that is unknown.
 * @property marker What identifies the item in the file, or null if it has no marker.
 * @property depth How many items this one is nested in.
 * @property heading The heading if the item is the first one below it, or null. It is empty if the heading has no text.
 */
@Serializable
data class ItemState(
    val text: String,
    val isChecked: Boolean,
    val changedAt: Long = 0,
    val marker: String? = null,
    val depth: Int = 0,
    val heading: String? = null,
)

/**
 * A list as the app last saw it.
 *
 * @property name The file name without ".md".
 * @property resetMinute Minutes after midnight at which the list clears, or null if it never clears.
 * @property seenAt When the app last read the file, in local seconds since 1970.
 * @property items All items of the file, including those that do not fit on the watch.
 * @property frozenDay The last day whose history must not change any more, in days since 1970, or null if there is none.
 *   Days before a change of the clear time are frozen, because the new time would assign checks to the wrong one.
 * @property isOnWatch Whether the person wants the list on the watch.
 * @property skippedDays The days on which the list does not clear. See [ResetSchedule.skippedDays].
 * @property hidesChecked Whether the phone hides checked items.
 */
@Serializable
data class ListState(
    val name: String,
    val resetMinute: Int? = null,
    val seenAt: Long,
    val items: List<ItemState>,
    val frozenDay: Long? = null,
    val isOnWatch: Boolean = true,
    val skippedDays: Int = 0,
    val hidesChecked: Boolean = false,
) {
    /** When the list clears, or null if it never clears. */
    val reset: ResetSchedule?
        get() = resetMinute?.let { ResetSchedule.of(LocalTime.ofSecondOfDay(it * 60L), skippedDays) }

    /** Whether the history of a day must stay as it is. */
    fun isFrozen(day: LocalDate): Boolean = frozenDay != null && day.toEpochDay() <= frozenDay

    /** The ID of each item, in the order of [items]. */
    fun itemIds(): List<UInt> = ItemId.forItems(name, items.map { it.text }, items.map { it.marker })
}

/**
 * What the app knows about the watch.
 *
 * @property logId Identifies the watch's record of taps. It changes when the watch loses its storage.
 * @property lastSequence The number of the last tap the app has saved.
 * @property revision The content the watch had when it last wrote.
 * @property lastContact When the watch last wrote, in local seconds since 1970, or null if it never did.
 */
@Serializable
data class WatchState(
    val logId: UInt = 0u,
    val lastSequence: UInt = 0u,
    val revision: UInt = 0u,
    val lastContact: Long? = null,
)

/**
 * The order of the lists, in the app and on the watch.
 *
 * @property isManual Whether [names] decides. Otherwise the lists go from A to Z.
 * @property names The names in the order the person chose. It stays here while the lists go from A to Z.
 */
@Serializable
data class ListOrder(val isManual: Boolean = false, val names: List<String> = emptyList()) {
    /** Sorts names. New ones that the person has not placed yet go last. */
    fun sort(unsorted: List<String>): List<String> {
        val fromAToZ = unsorted.sortedWith(String.CASE_INSENSITIVE_ORDER)
        if (!isManual) return fromAToZ
        val positions = names.withIndex().associate { (index, name) -> name to index }
        return fromAToZ.sortedBy { positions[it] ?: names.size }
    }

    /** Replaces a name and keeps its place. */
    fun renamed(old: String, new: String): ListOrder = copy(names = (names - new).map { if (it == old) new else it })
}

/**
 * A file that the app is about to write.
 *
 * If the app stops halfway, the file can hold a mix of both texts. The app then finishes the work from here.
 */
@Serializable
data class PendingWrite(val name: String, val oldText: String, val newText: String) {
    /** Whether a file has the old text, or the start of the new text over the old one. */
    fun isUnfinished(bytes: ByteArray): Boolean {
        val old = oldText.encodeToByteArray()
        val new = newText.encodeToByteArray()
        if (bytes.contentEquals(new)) return false
        val written = bytes.indices.firstOrNull { it >= new.size || bytes[it] != new[it] } ?: bytes.size
        // Bytes that are the same in both texts count as written, so the rest must be the old text
        val hasOldRest = (written until bytes.size).all { it < old.size && bytes[it] == old[it] }
        return hasOldRest && bytes.size == maxOf(old.size, written)
    }
}

/**
 * Everything the app must remember between runs.
 *
 * @property shortcutList The list that opens with a swipe on the watch face, or null for all lists.
 * @property pendingWrite The file that the app is writing, or null.
 * @property widgetLists The list that each widget shows, by the number that Android gives the widget.
 */
@Serializable
data class ChecklistState(
    val lists: List<ListState> = emptyList(),
    val watch: WatchState = WatchState(),
    val order: ListOrder = ListOrder(),
    val shortcutList: String? = null,
    val pendingWrite: PendingWrite? = null,
    val widgetLists: Map<Int, String> = emptyMap(),
)

/** Converts a local time to the form the watch uses: seconds since 1970 as if the local time were UTC. */
fun LocalDateTime.toLocalSeconds(): Long = toEpochSecond(ZoneOffset.UTC)

/** Converts seconds from [toLocalSeconds] back to a local time. */
fun localTimeOf(seconds: Long): LocalDateTime = LocalDateTime.ofEpochSecond(seconds, 0, ZoneOffset.UTC)
