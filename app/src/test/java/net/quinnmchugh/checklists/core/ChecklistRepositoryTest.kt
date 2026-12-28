package net.quinnmchugh.checklists.core

import java.io.IOException
import java.time.LocalDateTime
import java.time.LocalTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ChecklistRepositoryTest {
    private var now = LocalDateTime.of(2026, 3, 2, 8, 0)
    private val folder = FakeFolder { now }
    private val repository = ChecklistRepository({ folder }, FakeStorage(), { now }, { 7u })

    private fun daily(vararg lines: String) = "---\nreset: \"04:00\"\n---\n" + lines.joinToString("\n")

    private fun id(list: String, item: String) =
        repository.overview.value.lists.single { it.name == list }.let { it.itemIds()[it.items.indexOfFirst { i -> i.text == item }] }

    @Test
    fun `checking an item changes the file`() = runTest {
        folder.edit("Shop", "- [ ] Tofu\n- [ ] Oats")
        repository.refresh()
        repository.setChecked("Shop", id("Shop", "Oats"), true)
        assertEquals("- [ ] Tofu\n- [x] Oats", folder.text("Shop"))
    }

    @Test
    fun `a daily list clears and records the day`() = runTest {
        folder.edit("Morning", daily("- [ ] Stretch", "- [ ] Water"))
        repository.refresh()
        now = now.plusMinutes(5)
        repository.setChecked("Morning", id("Morning", "Stretch"), true)
        now = LocalDateTime.of(2026, 3, 3, 3, 59)
        repository.refresh()
        assertNull(folder.history)
        now = LocalDateTime.of(2026, 3, 3, 4, 0)
        repository.refresh()
        assertEquals(daily("- [ ] Stretch", "- [ ] Water"), folder.text("Morning"))
        assertEquals(listOf("2026-03-02 Stretch TRUE 2026-03-02 08:05:00", "2026-03-02 Water FALSE"), folder.historyLines())
    }

    @Test
    fun `a list without a reset time never clears`() = runTest {
        folder.edit("Shop", "- [x] Tofu")
        repository.refresh()
        now = now.plusDays(9)
        repository.refresh()
        assertEquals("- [x] Tofu", folder.text("Shop"))
        assertNull(folder.history)
    }

    @Test
    fun `records days on which the phone was off`() = runTest {
        folder.edit("Morning", daily("- [x] Stretch"))
        repository.refresh()
        now = now.plusDays(3)
        repository.refresh()
        assertEquals(
            listOf("2026-03-02 Stretch TRUE 2026-03-02 08:00:00", "2026-03-03 Stretch FALSE", "2026-03-04 Stretch FALSE"),
            folder.historyLines(),
        )
    }

    @Test
    fun `an edit after the reset counts for today`() = runTest {
        folder.edit("Morning", daily("- [x] Stretch", "- [ ] Water"))
        repository.refresh()
        now = LocalDateTime.of(2026, 3, 3, 7, 0)
        folder.edit("Morning", daily("- [x] Stretch", "- [x] Water"))
        now = now.plusMinutes(10)
        repository.refresh()
        assertEquals(daily("- [ ] Stretch", "- [x] Water"), folder.text("Morning"))
        assertEquals(listOf("2026-03-02 Stretch TRUE 2026-03-02 08:00:00", "2026-03-02 Water FALSE"), folder.historyLines())
    }

    @Test
    fun `turning on daily clearing keeps the current checks`() = runTest {
        folder.edit("Morning", "- [x] Stretch")
        repository.refresh()
        now = now.plusDays(2)
        repository.setResetTime("Morning", LocalTime.of(4, 0))
        assertEquals(daily("- [x] Stretch"), folder.text("Morning"))
        assertNull(folder.history)
        repository.setResetTime("Morning", null)
        assertEquals("- [x] Stretch", folder.text("Morning"))
    }

    @Test
    fun `ignores a change to a list whose file is gone`() = runTest {
        folder.edit("Morning", daily("- [ ] Stretch"))
        repository.refresh()
        val stretch = id("Morning", "Stretch")
        folder.remove("Morning")
        repository.setResetTime("Morning", null)
        repository.setChecked("Morning", stretch, true)
        assertTrue(repository.overview.value.lists.isEmpty())
    }

    @Test
    fun `a later clear time does not change the history of yesterday`() = runTest {
        folder.edit("Morning", daily("- [x] Stretch"))
        repository.refresh()
        now = LocalDateTime.of(2026, 3, 3, 10, 0)
        repository.refresh()
        val monday = listOf("2026-03-02 Stretch TRUE 2026-03-02 08:00:00")
        assertEquals(monday, folder.historyLines())

        repository.setResetTime("Morning", LocalTime.of(12, 0))
        now = LocalDateTime.of(2026, 3, 3, 12, 0)
        repository.refresh()
        assertEquals(monday, folder.historyLines())
        repository.setChecked("Morning", id("Morning", "Stretch"), true)
        now = LocalDateTime.of(2026, 3, 4, 12, 0)
        repository.refresh()
        assertEquals(monday + "2026-03-03 Stretch TRUE 2026-03-03 12:00:00", folder.historyLines())
    }

    @Test
    fun `turning daily clearing off and on keeps the history of yesterday`() = runTest {
        folder.edit("Morning", daily("- [x] Stretch"))
        repository.refresh()
        now = LocalDateTime.of(2026, 3, 3, 10, 0)
        repository.refresh()
        val monday = folder.historyLines()
        repository.setResetTime("Morning", null)
        repository.setResetTime("Morning", LocalTime.of(12, 0))
        now = LocalDateTime.of(2026, 3, 3, 12, 0)
        repository.refresh()
        assertEquals(monday, folder.historyLines())
    }

    @Test
    fun `repeats the work after a failure and gets the same result`() = runTest {
        folder.edit("Morning", daily("- [x] Stretch"))
        repository.refresh()
        now = now.plusDays(1)
        var writes = 0
        folder.beforeWrite = { if (++writes == 2) throw IOException("full") }
        assertThrows(IOException::class.java) { kotlinx.coroutines.runBlocking { repository.refresh() } }
        repository.refresh()
        assertEquals(listOf("2026-03-02 Stretch TRUE 2026-03-02 08:00:00"), folder.historyLines())
        assertEquals(daily("- [ ] Stretch"), folder.text("Morning"))
    }

    @Test
    fun `does not clear when the history cannot be written`() = runTest {
        folder.edit("Morning", daily("- [x] Stretch"))
        repository.refresh()
        folder.history = "something else\n"
        now = now.plusDays(1)
        assertThrows(UnexpectedHistoryException::class.java) { kotlinx.coroutines.runBlocking { repository.refresh() } }
        assertEquals(daily("- [x] Stretch"), folder.text("Morning"))
    }

    @Test
    fun `ignores nonsense from the watch`() = runTest {
        assertNull(repository.answerWatch(byteArrayOf()))
        assertNull(repository.answerWatch(byteArrayOf(2, 1, 0)))
        assertNull(repository.answerWatch(byteArrayOf(1, 3, 0, 0)))
        assertNull(repository.statusForWatch())
        assertTrue(repository.overview.value.lists.isEmpty())
    }
}
