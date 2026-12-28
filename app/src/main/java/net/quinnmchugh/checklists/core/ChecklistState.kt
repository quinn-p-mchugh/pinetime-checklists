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
 */
@Serializable
data class ItemState(val text: String, val isChecked: Boolean, val changedAt: Long = 0)

/**
 * A list as the app last saw it.
 *
 * @property name The file name without ".md".
 * @property resetMinute Minutes after midnight at which the list clears every day, or null if it never clears.
 * @property seenAt When the app last read the file, in local seconds since 1970.
 * @property items All items of the file, including those that do not fit on the watch.
 * @property frozenDay The last day whose history must not change any more, in days since 1970, or null if there is none.
 *   Days before a change of the clear time are frozen, because the new time would assign checks to the wrong one.
 */
@Serializable
data class ListState(
    val name: String,
    val resetMinute: Int? = null,
    val seenAt: Long,
    val items: List<ItemState>,
    val frozenDay: Long? = null,
) {
    /** The time of day at which the list clears, or null if it never clears. */
    val resetTime: LocalTime? get() = resetMinute?.let { LocalTime.ofSecondOfDay(it * 60L) }

    /** Whether the history of a day must stay as it is. */
    fun isFrozen(day: LocalDate): Boolean = frozenDay != null && day.toEpochDay() <= frozenDay

    /** The ID of each item, in the order of [items]. */
    fun itemIds(): List<UInt> = ItemId.forItems(name, items.map { it.text })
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

/** Everything the app must remember between runs. */
@Serializable
data class ChecklistState(val lists: List<ListState> = emptyList(), val watch: WatchState = WatchState())

/** Converts a local time to the form the watch uses: seconds since 1970 as if the local time were UTC. */
fun LocalDateTime.toLocalSeconds(): Long = toEpochSecond(ZoneOffset.UTC)

/** Converts seconds from [toLocalSeconds] back to a local time. */
fun localTimeOf(seconds: Long): LocalDateTime = LocalDateTime.ofEpochSecond(seconds, 0, ZoneOffset.UTC)
