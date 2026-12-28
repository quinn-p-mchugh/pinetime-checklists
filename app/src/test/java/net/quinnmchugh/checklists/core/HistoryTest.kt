package net.quinnmchugh.checklists.core

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryTest {
    private val monday = LocalDate.of(2026, 3, 2)

    private fun entry(item: String, isDone: Boolean, occurrence: Int = 1) =
        HistoryEntry(monday, "Morning", item, isDone, if (isDone) monday.atTime(8, 5) else null, idOf(item, occurrence), occurrence)

    private fun idOf(item: String, occurrence: Int = 1) = (item.hashCode() + occurrence).toUInt()

    private fun marker(item: String) = ItemId.toMarker(idOf(item))

    private fun apply(existing: String?, vararg entries: HistoryEntry): String = apply(existing, entries.toList(), emptyList())

    private fun apply(existing: String?, entries: List<HistoryEntry>, renames: List<HistoryRename>): String =
        when (val change = History.update(existing, entries, renames)) {
            null -> existing.orEmpty()
            is History.Change.Append -> existing + change.text
            is History.Change.Replace -> change.text
        }

    @Test
    fun `starts with a header`() {
        val expected = "date,list,item,done,completed_at,item_id\r\n" +
            "2026-03-02,Morning,Stretch,TRUE,2026-03-02 08:05:00,${marker("Stretch")}\r\n" +
            "2026-03-02,Morning,\"Eat, \"\"well\"\"\",FALSE,,${marker("Eat, \"well\"")}\r\n"
        assertEquals(expected, apply(null, entry("Stretch", true), entry("Eat, \"well\"", false)))
    }

    @Test
    fun `corrects a row and keeps everything else`() {
        val existing = "date,list,item,done,completed_at,note\n2026-03-02,Morning,Stretch,FALSE,,mine\n" +
            "2026-03-02,Morning,\"a\nb\",FALSE,\n"
        val rows = Csv.parse(apply(existing, entry("Stretch", true)))
        assertEquals(listOf("2026-03-02", "Morning", "Stretch", "TRUE", "2026-03-02 08:05:00", "mine", marker("Stretch")), rows[1])
        assertEquals("item_id", rows[0].last())
        assertEquals("a\nb", rows[2][2])
        assertEquals(3, rows.size)
    }

    @Test
    fun `writing the same entries twice adds them once`() {
        val once = apply(null, entry("A", true), entry("B", false))
        assertEquals(once, apply(once, entry("A", true), entry("B", false)))
    }

    @Test
    fun `tells items with the same text apart`() {
        val both = apply(null, entry("Drink", false), entry("Drink", false, occurrence = 2))
        val rows = Csv.parse(apply(both, entry("Drink", true, occurrence = 2)))
        assertEquals(listOf("FALSE", "TRUE"), rows.drop(1).map { it[3] })
    }

    @Test
    fun `renames an item in every row`() {
        // The first row is from a version of the app without IDs
        val old = "date,list,item,done,completed_at\n2026-03-01,Morning,Stretch,TRUE,\n2026-03-01,Evening,Stretch,TRUE,\n"
        val before = apply(old, entry("Stretch", true))
        val rename = HistoryRename.OfItem(idOf("Stretch"), "Morning", "Stretch", "Yoga", 1)
        val rows = Csv.parse(apply(before, emptyList(), listOf(rename))).drop(1)
        assertEquals(listOf("Yoga", "Stretch", "Yoga"), rows.map { it[2] })
        assertEquals(listOf(marker("Stretch"), "", marker("Stretch")), rows.map { it[5] })
    }

    @Test
    fun `renames a list but not the column names`() {
        val before = "date,list,item,done,completed_at,item_id\r\n2026-03-01,list,Stretch,TRUE,,\r\n"
        val rows = Csv.parse(apply(before, emptyList(), listOf(HistoryRename.OfList("list", "Morning"))))
        assertEquals("list", rows[0][1])
        assertEquals("Morning", rows[1][1])
    }

    @Test
    fun `changes nothing without a reason`() {
        assertNull(History.update(null, emptyList(), listOf(HistoryRename.OfList("a", "b"))))
        val existing = apply(null, entry("A", true))
        assertNull(History.update(existing, listOf(entry("A", true)), listOf(HistoryRename.OfList("a", "b"))))
    }

    @Test
    fun `only adds text if no row changes`() {
        val existing = apply(null, entry("A", true))
        assertTrue(History.update(existing, listOf(entry("B", true))) is History.Change.Append)
    }

    @Test
    fun `adds a missing line break before new rows`() {
        val existing = apply(null, entry("A", true)).trimEnd()
        assertEquals(3, Csv.parse(apply(existing, entry("B", true))).size)
    }

    @Test
    fun `refuses a file with other columns`() {
        assertThrows(UnexpectedHistoryException::class.java) { apply("a,b,c\n1,2,3\n", entry("A", true)) }
    }
}
