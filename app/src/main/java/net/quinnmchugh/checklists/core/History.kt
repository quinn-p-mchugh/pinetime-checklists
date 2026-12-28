package net.quinnmchugh.checklists.core

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * What happened to one item on one day.
 *
 * @property date The day, which starts when the list clears.
 * @property list The name of the list.
 * @property item The text of the item.
 * @property isDone Whether the item was checked at the end of the day.
 * @property completedAt When it was checked, or null if it was not or the time is unknown.
 * @property occurrence Tells apart items with the same text in one list: 1 for the first one, 2 for the second one.
 */
data class HistoryEntry(
    val date: LocalDate,
    val list: String,
    val item: String,
    val isDone: Boolean,
    val completedAt: LocalDateTime?,
    val occurrence: Int = 1,
)

/** The history file does not have the columns the app writes. */
class UnexpectedHistoryException : Exception("The first line of ${History.FILE_NAME} must be ${History.HEADER}")

/** The history file is not UTF-8 text. Writing it back would destroy the characters that cannot be read. */
class UnreadableHistoryException : Exception("${History.FILE_NAME} is not UTF-8 text")

/** Keeps one CSV row for each item and day. */
object History {
    const val FILE_NAME = "checklist-history.csv"
    const val HEADER = "date,list,item,done,completed_at"
    private const val LINE_BREAK = "\r\n"
    private const val COLUMN_COUNT = 5
    private val TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    /** A change to the file: either text to add at the end, or a complete new text. */
    sealed interface Change {
        data class Append(val text: String) : Change
        data class Replace(val text: String) : Change
    }

    /** Identifies a row. The occurrence tells apart items with the same text in one list. */
    private data class Key(val date: String, val list: String, val item: String, val occurrence: Int)

    /**
     * Adds entries to the history, or corrects the rows that already exist for them.
     *
     * Args:
     *   existing: The current text of the file, or null if there is none.
     *   entries: The entries.
     *
     * Returns:
     *   How to change the file.
     *
     * Raises:
     *   UnexpectedHistoryException: If the file has other columns.
     */
    fun update(existing: String?, entries: List<HistoryEntry>): Change {
        val newRows = entries.map(::toRow)
        if (existing.isNullOrBlank()) {
            return Change.Replace(format(listOf(HEADER.split(','))) + format(newRows))
        }
        val rows = Csv.parse(existing)
        if (rows.first().take(COLUMN_COUNT).map { it.removePrefix("\uFEFF") } != HEADER.split(',')) {
            throw UnexpectedHistoryException()
        }

        val positions = keysOf(rows).withIndex().associate { (index, key) -> key to index }
        val newKeys = entries.zip(newRows).map { (entry, row) -> Key(row[0], row[1], row[2], entry.occurrence) }
        val (corrections, additions) = newKeys.zip(newRows).partition { (key, _) -> key in positions }
        if (corrections.isEmpty()) {
            val separator = if (existing.endsWith("\n")) "" else LINE_BREAK
            return Change.Append(separator + format(newRows))
        }
        val corrected = rows.toMutableList()
        corrections.forEach { (key, row) ->
            val index = positions.getValue(key)
            corrected[index] = row + rows[index].drop(COLUMN_COUNT)
        }
        return Change.Replace(format(corrected + additions.map { it.second }))
    }

    private fun keysOf(rows: List<List<String>>): List<Key> {
        val identities = rows.map { row -> List(3) { row.getOrElse(it) { "" } } }
        return identities.zip(ItemId.occurrences(identities)) { columns, occurrence ->
            Key(columns[0], columns[1], columns[2], occurrence)
        }
    }

    private fun toRow(entry: HistoryEntry): List<String> = listOf(
        entry.date.toString(),
        entry.list,
        entry.item,
        if (entry.isDone) "TRUE" else "FALSE",
        entry.completedAt?.format(TIME_FORMAT).orEmpty(),
    )

    private fun format(rows: List<List<String>>): String =
        rows.joinToString("") { Csv.format(it) + LINE_BREAK }
}

/** Reads and writes comma-separated values as described in RFC 4180. */
object Csv {
    private val NEEDS_QUOTES = Regex("[\",\r\n]")

    /** Writes one row without a line break. */
    fun format(fields: List<String>): String = fields.joinToString(",") { field ->
        if (NEEDS_QUOTES.containsMatchIn(field)) "\"${field.replace("\"", "\"\"")}\"" else field
    }

    /** Reads all rows and skips empty lines. */
    fun parse(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var fields = mutableListOf<String>()
        val field = StringBuilder()
        var isQuoted = false
        var position = 0

        fun endRow() {
            fields += field.toString()
            field.clear()
            if (fields != listOf("")) rows += fields
            fields = mutableListOf()
        }

        while (position < text.length) {
            val character = text[position]
            when {
                isQuoted && character == '"' && text.getOrNull(position + 1) == '"' -> {
                    field.append('"')
                    position++
                }
                character == '"' -> isQuoted = !isQuoted
                isQuoted -> field.append(character)
                character == ',' -> {
                    fields += field.toString()
                    field.clear()
                }
                character == '\n' -> endRow()
                character != '\r' -> field.append(character)
            }
            position++
        }
        if (field.isNotEmpty() || fields.isNotEmpty()) endRow()
        return rows
    }
}
