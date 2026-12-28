package net.quinnmchugh.checklists.core

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class HistoryTest {
    private val monday = LocalDate.of(2026, 3, 2)

    private fun entry(item: String, isDone: Boolean, occurrence: Int = 1) =
        HistoryEntry(monday, "Morning", item, isDone, if (isDone) monday.atTime(8, 5) else null, occurrence)

    private fun apply(existing: String?, vararg entries: HistoryEntry): String =
        when (val change = History.update(existing, entries.toList())) {
            is History.Change.Append -> existing + change.text
            is History.Change.Replace -> change.text
        }

    @Test
    fun `starts with a header`() {
        val expected = "date,list,item,done,completed_at\r\n" +
            "2026-03-02,Morning,Stretch,TRUE,2026-03-02 08:05:00\r\n" +
            "2026-03-02,Morning,\"Eat, \"\"well\"\"\",FALSE,\r\n"
        assertEquals(expected, apply(null, entry("Stretch", true), entry("Eat, \"well\"", false)))
    }

    @Test
    fun `corrects a row and keeps everything else`() {
        val existing = "date,list,item,done,completed_at,note\n2026-03-02,Morning,Stretch,FALSE,,mine\n" +
            "2026-03-02,Morning,\"a\nb\",FALSE,\n"
        val rows = Csv.parse(apply(existing, entry("Stretch", true)))
        assertEquals(listOf("2026-03-02", "Morning", "Stretch", "TRUE", "2026-03-02 08:05:00", "mine"), rows[1])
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
    fun `adds a missing line break before new rows`() {
        val existing = apply(null, entry("A", true)).trimEnd()
        assertEquals(3, Csv.parse(apply(existing, entry("B", true))).size)
    }

    @Test
    fun `refuses a file with other columns`() {
        assertThrows(UnexpectedHistoryException::class.java) { apply("a,b,c\n1,2,3\n", entry("A", true)) }
    }
}
