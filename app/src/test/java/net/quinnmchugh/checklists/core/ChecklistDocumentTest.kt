package net.quinnmchugh.checklists.core

import java.time.DayOfWeek
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChecklistDocumentTest {
    @Test
    fun `finds every kind of checkbox line`() {
        val document = ChecklistDocument("- [ ] A\n* [x] B\n+ [X] C\n1. [ ] D\n  - [x] nested **E**\n- plain\n[ ] no bullet\n- [ ]\n")
        assertEquals(listOf("A", "B", "C", "D", "nested **E**"), document.items.map { it.text })
        assertEquals(listOf(false, true, true, false, true), document.items.map { it.isChecked })
    }

    @Test
    fun `ignores code blocks and front matter`() {
        val source = "---\nnote: |\n  - [ ] no\n---\n```md\n- [ ] no\n```\n~~~\n```\n- [ ] no\n~~~\n- [ ] yes\n"
        assertEquals(listOf("yes"), ChecklistDocument(source).items.map { it.text })
    }

    @Test
    fun `changes only the marks`() {
        val source = "\uFEFF# Títle 🌱\r\n\r\n-   [X] Löwe  \r\n\t- [ ] b\r\ntext without line break"
        val changed = ChecklistDocument(source).withChecked(listOf(false, true)).source
        assertEquals("\uFEFF# Títle 🌱\r\n\r\n-   [ ] Löwe  \r\n\t- [x] b\r\ntext without line break", changed)
        assertEquals(source, ChecklistDocument(source).withChecked(listOf(true, false)).source)
    }

    @Test
    fun `reads and writes markers`() {
        val source = "- [ ] Stretch  ^my-note \r\n- [x] 2 ^ 3\r\n- [ ] ^alone\r\n1. [ ] Käse 🌱\t\r\n"
        val document = ChecklistDocument(source)
        assertEquals(listOf("Stretch", "2 ^ 3", "^alone", "Käse 🌱"), document.items.map { it.text })
        assertEquals(listOf("my-note", null, null, null), document.items.map { it.marker })
        val marked = document.withMarkers(listOf(null, "a", "b", "c"))
        assertEquals("- [ ] Stretch  ^my-note \r\n- [x] 2 ^ 3 ^a\r\n- [ ] ^alone ^b\r\n1. [ ] Käse 🌱 ^c\t\r\n", marked.source)
        assertEquals(document.withoutAppChanges(), marked.withChecked(listOf(true, false, true, true)).withoutAppChanges())
    }

    @Test
    fun `reads reset times`() {
        fun reset(line: String) = ChecklistDocument("---\ntitle: x\n$line\n---\n- [ ] a")
        assertEquals(LocalTime.of(4, 0), reset("reset: \"04:00\"").reset?.time)
        assertEquals(LocalTime.of(4, 0), reset("reset: 4:00  # early").reset?.time)
        assertEquals(LocalTime.of(23, 59), reset("reset: '23:59'").reset?.time)
        assertTrue(reset("reset: 24:00").hasInvalidReset)
        assertTrue(reset("reset: soon").hasInvalidReset)
        assertNull(ChecklistDocument("reset: 04:00\n- [ ] a").reset?.time)
        assertNull(ChecklistDocument("---\nreset: 04:00\n- [ ] never closed").reset?.time)
    }

    @Test
    fun `reads the days on which a list clears`() {
        fun reset(lines: String) = ChecklistDocument("---\nreset: 04:00\n$lines\ntitle: x\n---\n- [ ] a")
        val expected = setOf(DayOfWeek.MONDAY, DayOfWeek.SUNDAY)
        listOf(
            "reset_days: [mon, sun]",
            "reset_days: \"Monday\", Sun # no work",
            "reset_days:\n  - mon\n  - 'sunday'",
            "reset_days:\n- mon\n- sun",
        ).forEach { assertEquals(it, expected, reset(it).reset?.days) }
        assertEquals(ResetSchedule.EVERY_DAY, reset("reset_days:").reset?.days)
        assertTrue(reset("reset_days: [mon, someday]").hasInvalidReset)
        assertFalse(ChecklistDocument("---\nreset_days: [mon]\n---\n- [ ] a").hasInvalidReset)

        val list = reset("reset_days:\n  - mon\n  - sun")
        val changed = list.withReset(ResetSchedule(LocalTime.of(5, 0), setOf(DayOfWeek.FRIDAY)))
        assertEquals("---\nreset: \"05:00\"\nreset_days: [fri]\ntitle: x\n---\n- [ ] a", changed.source)
        assertEquals("---\ntitle: x\n---\n- [ ] a", list.withReset(null).source)
        assertEquals("---\nreset: \"04:00\"\ntitle: x\n---\n- [ ] a", list.withReset(ResetSchedule(LocalTime.of(4, 0))).source)
    }

    @Test
    fun `setting and removing a reset time restores the file`() {
        listOf("- [ ] a\n", "\uFEFF- [ ] a\r\n", "---\ntags: [x]\n---\n- [ ] a", "").forEach { source ->
            val withReset = ChecklistDocument(source).withReset(ResetSchedule(LocalTime.of(4, 5)))
            assertEquals(LocalTime.of(4, 5), withReset.reset?.time)
            val changed = withReset.withReset(ResetSchedule(LocalTime.of(22, 0)))
            assertEquals(LocalTime.of(22, 0), changed.reset?.time)
            assertEquals(source, changed.withReset(null).source)
            val withDays = changed.withReset(ResetSchedule(LocalTime.of(22, 0), setOf(DayOfWeek.MONDAY)))
            assertEquals(setOf(DayOfWeek.MONDAY), withDays.reset?.days)
            assertEquals(source, withDays.withReset(null).source)
        }
    }
}
