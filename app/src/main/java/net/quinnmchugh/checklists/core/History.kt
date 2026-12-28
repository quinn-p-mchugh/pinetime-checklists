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
 * @property itemId Identifies the item, as in [ItemId].
 * @property occurrence Tells apart items with the same text in one list: 1 for the first one, 2 for the second one.
 */
data class HistoryEntry(
    val date: LocalDate,
    val list: String,
    val item: String,
    val isDone: Boolean,
    val completedAt: LocalDateTime?,
    val itemId: UInt,
    val occurrence: Int = 1,
)

/** A new name that the rows of earlier days take too, so that a list or an item keeps one history. */
sealed interface HistoryRename {
    data class OfList(val old: String, val new: String) : HistoryRename

    /**
     * @property list The current name of the list.
     * @property occurrence Finds rows without an ID, like [HistoryEntry.occurrence].
     */
    data class OfItem(
        val itemId: UInt,
        val list: String,
        val old: String,
        val new: String,
        val occurrence: Int,
    ) : HistoryRename
}

/** The history file does not have the columns the app writes. */
class UnexpectedHistoryException : Exception("The first line of ${History.FILE_NAME} must start with ${History.COLUMNS}")

/** The history file is not UTF-8 text. Writing it back would destroy the characters that cannot be read. */
class UnreadableHistoryException : Exception("${History.FILE_NAME} is not UTF-8 text")

/** Keeps one CSV row for each item and day. */
object History {
    const val FILE_NAME = "checklist-history.csv"

    /** The columns that must come first. */
    const val COLUMNS = "date,list,item,done,completed_at"
    private const val ID_COLUMN = "item_id"
    private const val LIST = 1
    private const val ITEM = 2
    private const val DONE = 3
    private const val LINE_BREAK = "\r\n"
    private val COLUMN_NAMES = COLUMNS.split(',')
    private val TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    /** A change to the file: either text to add at the end, or a complete new text. */
    sealed interface Change {
        data class Append(val text: String) : Change
        data class Replace(val text: String) : Change
    }

    /** One item on one day, as the file has it. [itemId] is empty in rows from the first versions of the app. */
    data class Row(val date: String, val item: String, val isDone: Boolean, val itemId: String)

    /**
     * Reads the rows of a list.
     *
     * Raises:
     *   UnexpectedHistoryException: If the file has other columns.
     */
    fun rowsOf(text: String, list: String): List<Row> {
        val table = tableOf(Csv.parse(text))
        return table.rows.drop(1).filter { it.size >= COLUMN_NAMES.size && it[LIST] == list }.map { row ->
            Row(row[0], row[ITEM], row[DONE].equals("TRUE", ignoreCase = true), table.idOf(row))
        }
    }

    /** Identifies a row by its names. The occurrence tells apart items with the same text in one list. */
    private data class Key(val date: String, val list: String, val item: String, val occurrence: Int)

    /** The rows of the file, including the first one with the column names. */
    private class Table(val rows: List<List<String>>, val idColumn: Int) {
        fun idOf(row: List<String>): String = row.getOrElse(idColumn) { "" }

        /** Replaces the first columns and the ID of a row. Columns that someone else added stay. */
        fun rowOf(entry: HistoryEntry, existing: List<String> = emptyList()): List<String> {
            val row = columnsOf(entry) + existing.drop(COLUMN_NAMES.size)
            return withId(row, ItemId.toMarker(entry.itemId))
        }

        fun withId(row: List<String>, id: String): List<String> {
            val padded = row + List((idColumn + 1 - row.size).coerceAtLeast(0)) { "" }
            return padded.mapIndexed { column, value -> if (column == idColumn) id else value }
        }

        fun withRows(newRows: List<List<String>>) = Table(newRows, idColumn)

        /** Changes every row except the one with the column names. */
        fun mapEntries(change: (row: List<String>, key: Key) -> List<String>): Table =
            withRows(rows.take(1) + rows.zip(keysOf(rows)).drop(1).map { (row, key) -> change(row, key) })
    }

    /**
     * Adds entries to the history, or corrects the rows that already exist for them. Then applies new names.
     *
     * Args:
     *   existing: The current text of the file, or null if there is none.
     *   entries: The entries.
     *   renames: The lists and items with a new name.
     *
     * Returns:
     *   How to change the file, or null if it stays as it is.
     *
     * Raises:
     *   UnexpectedHistoryException: If the file has other columns.
     */
    fun update(existing: String?, entries: List<HistoryEntry>, renames: List<HistoryRename> = emptyList()): Change? {
        val original = existing.orEmpty().let(Csv::parse)
        if (entries.isEmpty() && (renames.isEmpty() || original.isEmpty())) return null

        val listRenames = renames.filterIsInstance<HistoryRename.OfList>()
        val itemRenames = renames.filterIsInstance<HistoryRename.OfItem>()
        val renamedLists = listRenames.fold(tableOf(original), ::renameList)
        val rows = itemRenames.fold(record(renamedLists, entries), ::renameItem).rows
        return when {
            rows == original -> null
            original.isNotEmpty() && rows.take(original.size) == original -> {
                val separator = if (existing.orEmpty().endsWith("\n")) "" else LINE_BREAK
                Change.Append(separator + format(rows.drop(original.size)))
            }
            else -> Change.Replace(format(rows))
        }
    }

    /** Checks the columns, and adds the one for the ID if an older version of the app wrote the file. */
    private fun tableOf(rows: List<List<String>>): Table {
        if (rows.isEmpty()) return Table(listOf(COLUMN_NAMES + ID_COLUMN), COLUMN_NAMES.size)
        val names = rows.first().map { it.removePrefix("\uFEFF") }
        if (names.take(COLUMN_NAMES.size) != COLUMN_NAMES) throw UnexpectedHistoryException()
        val idColumn = names.indexOf(ID_COLUMN)
        if (idColumn >= 0) return Table(rows, idColumn)

        // After the longest row, so that it covers nothing
        val table = Table(rows, rows.maxOf { it.size })
        return table.withRows(rows.mapIndexed { index, row -> table.withId(row, if (index == 0) ID_COLUMN else "") })
    }

    private fun record(table: Table, entries: List<HistoryEntry>): Table {
        val newIds = entries.map { ItemId.toMarker(it.itemId) }.toSet()
        val byId = table.rows.withIndex().filter { table.idOf(it.value).isNotEmpty() }
            .associate { (index, row) -> Triple(row[0], row.getOrNull(LIST), table.idOf(row)) to index }
        val byName = keysOf(table.rows).withIndex().associate { (index, key) -> key to index }

        val rows = table.rows.toMutableList()
        entries.forEach { entry ->
            val date = entry.date.toString()
            val index = byId[Triple(date, entry.list, ItemId.toMarker(entry.itemId))]
                // A row with the ID of another item in this update belongs to that one, even if the names match
                ?: byName[Key(date, entry.list, entry.item, entry.occurrence)]?.takeIf { table.idOf(rows[it]) !in newIds }
            if (index == null) rows += table.rowOf(entry) else rows[index] = table.rowOf(entry, rows[index])
        }
        return table.withRows(rows)
    }

    private fun renameList(table: Table, rename: HistoryRename.OfList): Table =
        table.mapEntries { row, _ -> if (row.getOrNull(LIST) == rename.old) row.with(LIST, rename.new) else row }

    /** Renames the rows with the ID of the item. Rows from before there were IDs get it now. */
    private fun renameItem(table: Table, rename: HistoryRename.OfItem): Table {
        val id = ItemId.toMarker(rename.itemId)
        return table.mapEntries { row, key ->
            val isOldRow = table.idOf(row).isEmpty() && key.list == rename.list && key.item == rename.old &&
                key.occurrence == rename.occurrence
            if (table.idOf(row) == id || isOldRow) table.withId(row.with(ITEM, rename.new), id) else row
        }
    }

    private fun keysOf(rows: List<List<String>>): List<Key> {
        val identities = rows.map { row -> List(3) { row.getOrElse(it) { "" } } }
        return identities.zip(ItemId.occurrences(identities)) { columns, occurrence ->
            Key(columns[0], columns[1], columns[2], occurrence)
        }
    }

    private fun columnsOf(entry: HistoryEntry): List<String> = listOf(
        entry.date.toString(),
        entry.list,
        entry.item,
        if (entry.isDone) "TRUE" else "FALSE",
        entry.completedAt?.format(TIME_FORMAT).orEmpty(),
    )

    private fun List<String>.with(index: Int, value: String): List<String> =
        mapIndexed { column, old -> if (column == index) value else old }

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
