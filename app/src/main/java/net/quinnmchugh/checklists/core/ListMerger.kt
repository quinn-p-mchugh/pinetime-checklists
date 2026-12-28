package net.quinnmchugh.checklists.core

import java.time.LocalDate
import java.time.LocalDateTime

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
        val items = mergeItems(name, document, previous, changeTime)
        val known = previous ?: ListState(name, seenAt = 0, items = emptyList())
        val current = known.copy(
            resetMinute = document.reset?.let { it.time.toSecondOfDay() / 60 },
            skippedDays = document.reset?.skippedDays ?: 0,
            seenAt = now.toLocalSeconds(),
            items = items,
            frozenDay = previous?.let { frozenDay(it, document.reset) },
        )
        val reset = current.reset
        if (previous?.reset == null || reset == null) return MergeResult(current, emptyList())

        val lastDay = reset.dayOf(localTimeOf(previous.seenAt))
        val today = reset.dayOf(now)
        if (lastDay >= today) return MergeResult(current, emptyList())
        val isEditedToday = modifiedAt != null && modifiedAt >= today.atTime(reset.time)
        return endDay(current, previous, isEditedToday, reset, lastDay, today)
    }

    /** Freezes the days that ended under the old schedule if it has changed. */
    private fun frozenDay(previous: ListState, reset: ResetSchedule?): Long? {
        val oldReset = previous.reset
        if (oldReset == null || oldReset == reset) return previous.frozenDay
        val lastEndedDay = oldReset.dayOf(localTimeOf(previous.seenAt)).toEpochDay() - 1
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
        val headings = headingsOf(document)
        return document.items.zip(document.itemIds(name)).mapIndexed { index, (item, id) ->
            val old = known[id]
            val changedAt = when {
                old != null && old.isChecked == item.isChecked -> old.changedAt
                old == null && !item.isChecked -> 0
                else -> changeTime
            }
            ItemState(item.text, item.isChecked, changedAt, item.marker, item.depth, headings[index])
        }
    }

    /** Returns the heading for each item that starts a section, which can be empty, and null for the others. */
    private fun headingsOf(document: ChecklistDocument): List<String?> = document.items.mapIndexed { index, item ->
        val startsSection = item.section != (document.items.getOrNull(index - 1)?.section ?: 0)
        if (startsSection) item.heading.orEmpty() else null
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
        reset: ResetSchedule,
        lastDay: LocalDate,
        today: LocalDate,
    ): MergeResult {
        val finished = if (isEditedToday) previous else current
        val history = (historyOf(finished, lastDay) +
            missedDays(reset, lastDay, today).flatMap { day -> historyOf(finished.unchecked(), day) })
            .filterNot { current.isFrozen(it.date) }

        val known = previous.itemsById()
        val clearedAt = today.atTime(reset.time).toLocalSeconds()
        val items = current.items.zip(current.itemIds()).map { (item, id) ->
            val isCheckedToday = isEditedToday && item.isChecked && known[id]?.isChecked != true
            if (isCheckedToday) item else item.copy(isChecked = false, changedAt = clearedAt)
        }
        return MergeResult(current.copy(items = items), history)
    }

    private fun missedDays(reset: ResetSchedule, lastDay: LocalDate, today: LocalDate): List<LocalDate> {
        val before = maxOf(lastDay, today.minusDays(MAX_MISSED_DAYS + 1))
        return generateSequence(reset.nextDay(before), reset::nextDay).takeWhile { it < today }.toList()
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
