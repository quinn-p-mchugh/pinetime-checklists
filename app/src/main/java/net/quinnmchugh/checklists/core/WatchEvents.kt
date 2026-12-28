package net.quinnmchugh.checklists.core

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * The result of applying taps from the watch.
 *
 * @property lists The changed lists.
 * @property corrections History rows that must change because the watch reported them late.
 */
data class EventResult(val lists: List<ListState>, val corrections: List<HistoryEntry>)

/** Applies taps from the watch to the lists. */
object WatchEvents {
    /** A watch whose clock is further off than this has probably lost its time. */
    private const val MAX_CLOCK_LEAD_MINUTES = 5L
    private const val MAX_AGE_DAYS = 365L

    /** Older taps do not change the history, so that a false message cannot rewrite much of it. */
    private const val MAX_CORRECTION_DAYS = 14L

    /** How far the clocks of the watch and the phone may differ without affecting which change is newer. */
    private const val CLOCK_DIFFERENCE_SECONDS = 30L

    private data class Position(val listIndex: Int, val itemIndex: Int)

    private data class CorrectionKey(val position: Position, val date: LocalDate)

    /**
     * Applies taps in the order they happened.
     *
     * A tap from a day that has ended corrects the history, unless that day is frozen or too long ago.
     * A tap that is older than a change on the phone does nothing.
     * A tap on an item that no longer exists is ignored.
     *
     * Args:
     *   lists: The lists, already up to date with their files.
     *   events: The taps, oldest first.
     *   now: The current local time.
     *
     * Returns:
     *   The changed lists and history.
     */
    fun apply(lists: List<ListState>, events: List<WatchEvent>, now: LocalDateTime): EventResult {
        val positions = lists.flatMapIndexed { listIndex, list ->
            list.itemIds().mapIndexed { itemIndex, id -> id to Position(listIndex, itemIndex) }
        }.toMap()
        val items = lists.map { it.items.toMutableList() }
        val corrections = linkedMapOf<CorrectionKey, HistoryEntry>()

        events.forEach { event ->
            val position = positions[event.itemId] ?: return@forEach
            val list = lists[position.listIndex]
            val item = items[position.listIndex][position.itemIndex]
            val time = plausibleTime(event, now)
            val endedDay = list.resetTime?.let { endedDayOf(it, time, now) }
            if (endedDay != null) {
                if (list.isFrozen(endedDay) || time < now.minusDays(MAX_CORRECTION_DAYS)) return@forEach
                val completedAt = if (event.isChecked) time else null
                corrections[CorrectionKey(position, endedDay)] =
                    HistoryEntry(
                        endedDay,
                        list.name,
                        item.text,
                        event.isChecked,
                        completedAt,
                        event.itemId,
                        list.occurrenceOf(position),
                    )
            } else if (time.toLocalSeconds() + CLOCK_DIFFERENCE_SECONDS >= item.changedAt) {
                items[position.listIndex][position.itemIndex] =
                    item.copy(isChecked = event.isChecked, changedAt = time.toLocalSeconds())
            }
        }
        val changedLists = lists.zip(items) { list, changed -> list.copy(items = changed.toList()) }
        return EventResult(changedLists, corrections.values.toList())
    }

    private fun ListState.occurrenceOf(position: Position): Int =
        ItemId.occurrences(items.map { it.text })[position.itemIndex]

    /** Returns the day of a tap if that day has ended, or null if it is still going on. */
    private fun endedDayOf(reset: LocalTime, time: LocalDateTime, now: LocalDateTime): LocalDate? =
        ResetSchedule.dayOf(reset, time).takeIf { it < ResetSchedule.dayOf(reset, now) }

    private fun plausibleTime(event: WatchEvent, now: LocalDateTime): LocalDateTime {
        val time = localTimeOf(event.time)
        val isPlausible = time <= now.plusMinutes(MAX_CLOCK_LEAD_MINUTES) && time >= now.minusDays(MAX_AGE_DAYS)
        return if (isPlausible) time else now
    }
}
