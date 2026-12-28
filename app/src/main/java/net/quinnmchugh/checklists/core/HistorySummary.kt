package net.quinnmchugh.checklists.core

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeParseException

/**
 * How often an item was done.
 *
 * @property done The number of days on which it was done.
 * @property days The number of days in the history. Days before the item existed do not count.
 */
data class DoneCount(val done: Int, val days: Int)

/**
 * The history of one item.
 *
 * @property week The last 7 days.
 * @property month The last 30 days.
 */
data class ItemHistory(val id: UInt, val text: String, val week: DoneCount, val month: DoneCount)

/** Counts the rows of the history. */
object HistorySummary {
    private const val WEEK = 7L
    private const val MONTH = 30L

    private data class Row(val date: LocalDate, val item: String, val isDone: Boolean, val id: String)

    /**
     * Counts how often each item of a list was done.
     *
     * Args:
     *   list: The list. Items that are no longer in it are left out.
     *   history: The text of the history file.
     *   now: The current local time. The day that is still going on does not count.
     *
     * Returns:
     *   The counts, in the order of the list.
     */
    fun of(list: ListState, history: String, now: LocalDateTime): List<ItemHistory> {
        val today = list.reset?.dayOf(now) ?: now.toLocalDate()
        val rows = History.rowsOf(history, list.name).mapNotNull(::parse).filter { it.date < today }
        val ids = list.itemIds()
        return list.items.mapIndexed { index, item ->
            val marker = ItemId.toMarker(ids[index])
            // Rows from the first versions of the app have no ID
            val own = rows.filter { if (it.id.isEmpty()) it.item == item.text else it.id == marker }
            ItemHistory(ids[index], item.text, count(own, today.minusDays(WEEK)), count(own, today.minusDays(MONTH)))
        }
    }

    private fun count(rows: List<Row>, first: LocalDate): DoneCount {
        val days = rows.filter { it.date >= first }.groupBy { it.date }
        return DoneCount(days.count { (_, rows) -> rows.any { it.isDone } }, days.size)
    }

    private fun parse(row: History.Row): Row? = try {
        Row(LocalDate.parse(row.date), row.item, row.isDone, row.itemId)
    } catch (_: DateTimeParseException) {
        // A spreadsheet program may have written the date in another form
        null
    }
}
