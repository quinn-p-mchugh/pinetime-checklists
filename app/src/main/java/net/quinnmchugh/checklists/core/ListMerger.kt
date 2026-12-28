package net.quinnmchugh.checklists.core

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * The result of reading a file again.
 *
 * @property list The list as it should be now.
 * @property history What to record about the days that ended since the app last read the file.
 */
data class MergeResult(val list: ListState, val history: List<HistoryEntry>)

/** Combines a file with what the app remembers about it, and clears the list if its day has ended. */
object ListMerger {
    /** The most days without any contact that get their own history rows. */
    private const val MAX_MISSED_DAYS = 31L

    /**
     * Reads a file again.
     *
     * Args:
     *   name: The name of the list.
     *   document: The current file.
     *   modifiedAt: When the file last changed, or null if the storage does not say.
     *   previous: The list as the app last saw it, or null if it is new.
     *   now: The current local time.
     *
     * Returns:
     *   The new state of the list, and the history of the days that ended.
     */
    fun merge(
        name: String,
        document: ChecklistDocument,
        modifiedAt: LocalDateTime?,
        previous: ListState?,
        now: LocalDateTime,
    ): MergeResult {
        val changeTime = (modifiedAt ?: now).coerceAtMost(now).toLocalSeconds()
        val current = ListState(
            name = name,
            resetMinute = document.resetTime?.let { it.toSecondOfDay() / 60 },
            seenAt = now.toLocalSeconds(),
            items = mergeItems(name, document, previous, changeTime),
            frozenDay = previous?.let { frozenDay(it, document.resetTime) },
            isOnWatch = previous?.isOnWatch ?: true,
        )
        val reset = current.resetTime
        if (previous?.resetTime == null || reset == null) return MergeResult(current, emptyList())

        val lastDay = ResetSchedule.dayOf(reset, localTimeOf(previous.seenAt))
        val today = ResetSchedule.dayOf(reset, now)
        if (lastDay >= today) return MergeResult(current, emptyList())
        val isEditedToday = modifiedAt != null && modifiedAt >= today.atTime(reset)
        return endDay(current, previous, isEditedToday, reset, lastDay, today)
    }

    /** Freezes the days that ended under the old clear time if the time has changed. */
    private fun frozenDay(previous: ListState, reset: LocalTime?): Long? {
        val oldReset = previous.resetTime
        if (oldReset == null || oldReset == reset) return previous.frozenDay
        val lastEndedDay = ResetSchedule.dayOf(oldReset, localTimeOf(previous.seenAt)).toEpochDay() - 1
        return maxOf(lastEndedDay, previous.frozenDay ?: lastEndedDay)
    }

    /** Keeps the change times of items that did not change. */
    private fun mergeItems(
        name: String,
        document: ChecklistDocument,
        previous: ListState?,
        changeTime: Long,
    ): List<ItemState> {
        val known = previous?.itemsById().orEmpty()
        return document.items.zip(document.itemIds(name)).map { (item, id) ->
            val old = known[id]
            val changedAt = when {
                old != null && old.isChecked == item.isChecked -> old.changedAt
                old == null && !item.isChecked -> 0
                else -> changeTime
            }
            ItemState(item.text, item.isChecked, changedAt, item.marker)
        }
    }

    /**
     * Records the days that ended and clears the list.
     *
     * If someone edited the file after the reset, items that were checked since the app last looked belong to today.
     */
    private fun endDay(
        current: ListState,
        previous: ListState,
        isEditedToday: Boolean,
        reset: LocalTime,
        lastDay: LocalDate,
        today: LocalDate,
    ): MergeResult {
        val finished = if (isEditedToday) previous else current
        val history = (historyOf(finished, lastDay) +
            missedDays(lastDay, today).flatMap { day -> historyOf(finished.unchecked(), day) })
            .filterNot { current.isFrozen(it.date) }

        val known = previous.itemsById()
        val clearedAt = today.atTime(reset).toLocalSeconds()
        val items = current.items.zip(current.itemIds()).map { (item, id) ->
            val isCheckedToday = isEditedToday && item.isChecked && known[id]?.isChecked != true
            if (isCheckedToday) item else item.copy(isChecked = false, changedAt = clearedAt)
        }
        return MergeResult(current.copy(items = items), history)
    }

    private fun missedDays(lastDay: LocalDate, today: LocalDate): List<LocalDate> {
        val first = maxOf(lastDay.plusDays(1), today.minusDays(MAX_MISSED_DAYS))
        return generateSequence(first) { it.plusDays(1) }.takeWhile { it < today }.toList()
    }

    private fun ListState.itemsById(): Map<UInt, ItemState> = itemIds().zip(items).toMap()

    private fun ListState.unchecked(): ListState = copy(items = items.map { it.copy(isChecked = false) })

    private fun historyOf(list: ListState, date: LocalDate): List<HistoryEntry> =
        ItemId.occurrences(list.items.map { it.text }).zip(list.itemIds()).mapIndexed { index, (occurrence, id) ->
            val item = list.items[index]
            val completedAt = if (item.isChecked && item.changedAt > 0) localTimeOf(item.changedAt) else null
            HistoryEntry(date, list.name, item.text, item.isChecked, completedAt, id, occurrence)
        }
}
