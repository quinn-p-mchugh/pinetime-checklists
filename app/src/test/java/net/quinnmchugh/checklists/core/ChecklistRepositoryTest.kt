package net.quinnmchugh.checklists.core

import java.io.IOException
import java.time.LocalDateTime
import java.time.LocalTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ChecklistRepositoryTest {
    private var now = LocalDateTime.of(2026, 3, 2, 8, 0)
    private val folder = FakeFolder { now }
    private val repository = ChecklistRepository({ folder }, FakeStorage(), { now }, { 7u })

    /** The text of a file without the markers that the app adds. */
    private fun plain(name: String) = folder.text(name).replace(Regex(" \\^[0-9a-z]{7}"), "")

    private fun marker(name: String, item: String) = ItemId.toMarker(id(name, item))

    private fun list(name: String) = repository.overview.value.lists.single { it.name == name }

    private fun names() = repository.overview.value.lists.map { it.name }

    private fun watchNames() = repository.overview.value.run { watchContent.itemCounts.keys.map { lists[it].name } }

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
        assertEquals(daily("- [ ] Stretch", "- [ ] Water"), plain("Morning"))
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
        assertEquals(daily("- [ ] Stretch", "- [x] Water"), plain("Morning"))
        assertEquals(listOf("2026-03-02 Stretch TRUE 2026-03-02 08:00:00", "2026-03-02 Water FALSE"), folder.historyLines())
    }

    @Test
    fun `a list keeps its checks on days that are left out`() = runTest {
        // 2 March 2026 is a Monday, so the list clears on Tuesday and then on Friday
        folder.edit("Work", "---\nreset: 04:00\nreset_days: [tue, fri]\n---\n- [ ] Plan")
        repository.refresh()
        now = LocalDateTime.of(2026, 3, 3, 9, 0)
        repository.setChecked("Work", id("Work", "Plan"), true)
        now = LocalDateTime.of(2026, 3, 6, 3, 0)
        repository.refresh()
        assertTrue(list("Work").items.single().isChecked)
        assertEquals(listOf("2026-02-27 Plan FALSE"), folder.historyLines())
        now = LocalDateTime.of(2026, 3, 6, 4, 0)
        repository.refresh()
        assertEquals(false, list("Work").items.single().isChecked)
        now = LocalDateTime.of(2026, 3, 11, 12, 0)
        repository.refresh()
        assertEquals(
            listOf(
                "2026-02-27 Plan FALSE",
                "2026-03-03 Plan TRUE 2026-03-03 09:00:00",
                "2026-03-06 Plan FALSE",
            ),
            folder.historyLines(),
        )
    }

    @Test
    fun `counts how often items were done`() = runTest {
        folder.edit("Morning", daily("- [ ] Stretch", "- [ ] Water"))
        repository.refresh()
        assertEquals(DoneCount(0, 0), repository.historyOf("Morning")[0].month)
        repeat(10) { day ->
            repository.setChecked("Morning", id("Morning", "Stretch"), day % 2 == 0)
            now = now.plusDays(1)
            repository.refresh()
        }
        val (stretch, water) = repository.historyOf("Morning")
        assertEquals(listOf(DoneCount(3, 7), DoneCount(5, 10)), listOf(stretch.week, stretch.month))
        assertEquals(DoneCount(0, 10), water.month)
        assertEquals(emptyList<ItemHistory>(), repository.historyOf("Gone"))
    }

    @Test
    fun `remembers headings, nesting, and what is hidden`() = runTest {
        folder.edit("Trip", "- [ ] Tent\n  - [ ] Pegs\n## Food ##\n- [ ] Tofu\n- [ ] Oats\n#\n- [ ] Map")
        repository.refresh()
        assertEquals(listOf(0, 1, 0, 0, 0), list("Trip").items.map { it.depth })
        assertEquals(listOf(null, null, "Food", null, ""), list("Trip").items.map { it.heading })
        repository.setHidesChecked("Trip", true)
        repository.setWidgetList(5, "Trip")
        repository.setWidgetList(6, "Trip")
        repository.renameList("Trip", "Hike")
        repository.forgetWidgets(setOf(6))
        repository.refresh()
        assertTrue(list("Hike").hidesChecked)
        assertEquals(mapOf(5 to "Hike"), repository.overview.value.widgetLists)
    }

    @Test
    fun `a new item goes to the end without being nested`() = runTest {
        folder.edit("Trip", "- [ ] Tent\n  - [ ] Pegs\n")
        repository.addItem("Trip", "Map")
        assertEquals("- [ ] Tent\n  - [ ] Pegs\n- [ ] Map\n", folder.text("Trip"))
    }

    @Test
    fun `turning on daily clearing keeps the current checks`() = runTest {
        folder.edit("Morning", "- [x] Stretch")
        repository.refresh()
        now = now.plusDays(2)
        repository.setReset("Morning", ResetSchedule(LocalTime.of(4, 0)))
        assertEquals(daily("- [x] Stretch"), plain("Morning"))
        assertNull(folder.history)
        repository.setReset("Morning", null)
        assertEquals("- [x] Stretch", plain("Morning"))
    }

    @Test
    fun `ignores a change to a list whose file is gone`() = runTest {
        folder.edit("Morning", daily("- [ ] Stretch"))
        repository.refresh()
        val stretch = id("Morning", "Stretch")
        folder.remove("Morning")
        repository.setReset("Morning", null)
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

        repository.setReset("Morning", ResetSchedule(LocalTime.of(12, 0)))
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
        repository.setReset("Morning", null)
        repository.setReset("Morning", ResetSchedule(LocalTime.of(12, 0)))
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
        assertEquals(daily("- [ ] Stretch"), plain("Morning"))
    }

    @Test
    fun `does not clear when the history cannot be written`() = runTest {
        folder.edit("Morning", daily("- [x] Stretch"))
        repository.refresh()
        folder.history = "something else\n"
        now = now.plusDays(1)
        assertThrows(UnexpectedHistoryException::class.java) { kotlinx.coroutines.runBlocking { repository.refresh() } }
        assertEquals(daily("- [x] Stretch"), plain("Morning"))
    }

    @Test
    fun `ignores nonsense from the watch`() = runTest {
        assertNull(repository.answerWatch(byteArrayOf()))
        assertNull(repository.answerWatch(byteArrayOf(2, 1, 0)))
        assertNull(repository.answerWatch(byteArrayOf(1, 3, 0, 0)))
        assertNull(repository.statusForWatch())
        assertTrue(repository.overview.value.lists.isEmpty())
    }

    @Test
    fun `daily lists get markers once nobody types in the file`() = runTest {
        folder.edit("Morning", daily("- [ ] Stretch"))
        folder.edit("Shop", "- [ ] Tofu")
        repository.refresh()
        val stretch = id("Morning", "Stretch")
        assertEquals(daily("- [ ] Stretch"), folder.text("Morning"))
        now = now.plusMinutes(2)
        repository.refresh()
        assertEquals(daily("- [ ] Stretch ^${ItemId.toMarker(stretch)}"), folder.text("Morning"))
        assertEquals(stretch, id("Morning", "Stretch"))
        assertEquals("- [ ] Tofu", folder.text("Shop"))
    }

    @Test
    fun `a renamed item keeps its history, check, and ID`() = runTest {
        folder.edit("Morning", daily("- [x] Stretch", "- [ ] Water"))
        repository.refresh()
        val stretch = id("Morning", "Stretch")
        now = now.plusDays(1)
        repository.refresh()
        repository.setChecked("Morning", stretch, true)
        val draft = ListDraft.of("Morning", folder.text("Morning"))
        val renamed = draft.withText(0, "Yoga").first
        assertEquals(SaveResult.SAVED, repository.saveItems(renamed, replacesOthers = false))
        assertEquals(stretch, id("Morning", "Yoga"))
        assertEquals(true, list("Morning").items[0].isChecked)
        now = now.plusDays(1)
        repository.refresh()
        assertEquals(listOf("Yoga", "Water", "Yoga", "Water"), folder.historyLines().map { it.split(" ")[1] })
    }

    @Test
    fun `an item renamed in another app keeps its history`() = runTest {
        folder.edit("Morning", daily("- [x] Stretch"))
        repository.refresh()
        now = now.plusDays(1)
        repository.refresh()
        folder.edit("Morning", folder.text("Morning").replace("Stretch", "Yoga"))
        repository.refresh()
        assertEquals(listOf("2026-03-02 Yoga TRUE 2026-03-02 08:00:00"), folder.historyLines())
    }

    @Test
    fun `renames a list with its history, order, and shortcut`() = runTest {
        folder.edit("Morning", daily("- [x] Stretch"))
        folder.edit("Shop", "- [ ] Tofu")
        repository.refresh()
        now = now.plusDays(1)
        repository.refresh()
        val stretch = id("Morning", "Stretch")
        repository.setOrder(ListOrder(isManual = true, listOf("Shop", "Morning")))
        repository.setShortcut("Morning")
        assertEquals("Dailies", repository.renameList("Morning", "Dailies"))
        assertEquals(listOf("Shop", "Dailies"), names())
        assertEquals(stretch, id("Dailies", "Stretch"))
        assertEquals("Dailies", repository.overview.value.shortcutList)
        assertTrue(checkNotNull(folder.history).contains(",Dailies,Stretch,"))
        assertNull(repository.renameList("Dailies", "shop"))
    }

    @Test
    fun `follows a list that another app renamed`() = runTest {
        folder.edit("Morning", daily("- [x] Stretch"))
        repository.refresh()
        now = now.plusDays(1)
        repository.refresh()
        repository.setOnWatch("Morning", false)
        val text = folder.text("Morning")
        folder.remove("Morning")
        folder.edit("Dailies", text)
        repository.refresh()
        assertEquals(listOf("Dailies"), names())
        assertEquals(false, list("Dailies").isOnWatch)
        assertTrue(checkNotNull(folder.history).contains(",Dailies,Stretch,"))
    }

    @Test
    fun `a copied file gets its own markers`() = runTest {
        folder.edit("Morning", daily("- [ ] Stretch"))
        repository.refresh()
        now = now.plusMinutes(2)
        repository.refresh()
        val original = folder.text("Morning")
        folder.edit("A copy", original)
        repository.refresh()
        assertEquals(original, folder.text("Morning"))
        assertNotEquals(marker("Morning", "Stretch"), marker("A copy", "Stretch"))
        val items = repository.overview.value.watchContent.items
        assertEquals(items.size, items.map { it.id }.toSet().size)
    }

    @Test
    fun `a new list with the old name of another one gets other IDs`() = runTest {
        folder.edit("Morning", daily("- [ ] Stretch"))
        repository.refresh()
        now = now.plusMinutes(2)
        repository.refresh()
        repository.renameList("Morning", "Old")
        folder.edit("Morning", "- [ ] Stretch")
        repository.refresh()
        assertNotEquals(id("Morning", "Stretch"), id("Old", "Stretch"))
    }

    @Test
    fun `creates, fills, and deletes a list`() = runTest {
        assertEquals("Trip", repository.createList("Trip"))
        assertEquals("", folder.text("Trip"))
        assertEquals(listOf("Trip"), names())
        assertTrue(watchNames().isEmpty())
        repository.addItem("Trip", "Tent")
        repository.addItem("Trip", "- [ ] Map\n- [ ] Rope")
        assertEquals("- [ ] Tent\n- [ ] Map\n- [ ] Rope", folder.text("Trip").trim())
        assertNull(repository.createList("trip"))
        assertTrue(repository.deleteList("Trip"))
        assertTrue(names().isEmpty())
        assertTrue(folder.files().isEmpty())
    }

    @Test
    fun `a new item has no category`() = runTest {
        folder.edit("Shop", "## Fruit\n- [ ] Apples\n")
        repository.addItem("Shop", "Tofu")
        assertEquals("- [ ] Tofu\n\n## Fruit\n- [ ] Apples\n", folder.text("Shop"))
    }

    @Test
    fun `reports what the storage refuses`() = runTest {
        folder.edit("Shop", "- [ ] Tofu")
        folder.isRefusing = true
        assertNull(repository.createList("Trip"))
        assertNull(repository.renameList("Shop", "Trip"))
        assertEquals(false, repository.deleteList("Shop"))
        assertEquals(listOf("Shop"), names())
    }

    @Test
    fun `a list that lost its last item stays, but notes are not lists`() = runTest {
        folder.edit("Shop", "- [ ] Tofu")
        folder.edit("Diary", "Today")
        repository.refresh()
        folder.edit("Shop", "")
        repository.refresh()
        assertEquals(listOf("Shop"), names())
        assertTrue(watchNames().isEmpty())
    }

    @Test
    fun `checks from the watch survive editing`() = runTest {
        folder.edit("Shop", "- [ ] Tofu\n- [ ] Oats")
        val source = checkNotNull(repository.textOf("Shop"))
        repository.setChecked("Shop", id("Shop", "Oats"), true)
        val draft = ListDraft.of("Shop", source).dragged(1, 0).withText(0, "Rice").first
        assertEquals(SaveResult.SAVED, repository.saveItems(draft, replacesOthers = false))
        assertEquals("- [x] Oats\n- [ ] Rice", folder.text("Shop"))

        val text = checkNotNull(repository.textOf("Shop"))
        repository.setChecked("Shop", id("Shop", "Rice"), true)
        repository.saveText("Shop", text, "# Food\n$text\n- [ ] Salt", replacesOthers = false)
        assertEquals("# Food\n- [x] Oats\n- [x] Rice\n- [ ] Salt", folder.text("Shop"))
    }

    @Test
    fun `asks before it replaces the changes of another app`() = runTest {
        folder.edit("Shop", "- [ ] Tofu")
        val source = checkNotNull(repository.textOf("Shop"))
        val draft = ListDraft.of("Shop", source).withText(0, "Rice").first
        folder.edit("Shop", "- [ ] Tofu\n- [ ] Oats")
        assertEquals(SaveResult.CONFLICT, repository.saveItems(draft, replacesOthers = false))
        assertEquals("- [ ] Tofu\n- [ ] Oats", folder.text("Shop"))
        assertEquals(SaveResult.SAVED, repository.saveItems(draft, replacesOthers = true))
        assertEquals("- [ ] Rice", folder.text("Shop"))
        assertEquals("Saving twice", SaveResult.SAVED, repository.saveItems(draft, replacesOthers = false))

        folder.remove("Shop")
        assertEquals(SaveResult.CONFLICT, repository.saveItems(draft, replacesOthers = false))
        assertEquals(SaveResult.SAVED, repository.saveItems(draft, replacesOthers = true))
        assertEquals("- [ ] Rice", folder.text("Shop"))
    }

    @Test
    fun `finishes a write that stopped halfway`() = runTest {
        folder.edit("Shop", "- [ ] Tofu\n- [ ] Oats\n")
        val draft = ListDraft.of("Shop", checkNotNull(repository.textOf("Shop"))).withText(1, "Käse and more").first
        folder.beforeWrite = {
            folder.beforeWrite = {}
            folder.edit("Shop", "- [ ] Tofu\n- [ ] Käs\n")
            throw IOException("stopped")
        }
        assertThrows(IOException::class.java) { kotlinx.coroutines.runBlocking { repository.saveItems(draft, false) } }
        repository.refresh()
        assertEquals("- [ ] Tofu\n- [ ] Käse and more\n", folder.text("Shop"))
    }

    @Test
    fun `does not finish a write over the changes of another app`() = runTest {
        folder.edit("Shop", "- [ ] Tofu")
        val draft = ListDraft.of("Shop", checkNotNull(repository.textOf("Shop"))).withText(0, "Rice").first
        folder.beforeWrite = {
            folder.beforeWrite = {}
            throw IOException("stopped")
        }
        assertThrows(IOException::class.java) { kotlinx.coroutines.runBlocking { repository.saveItems(draft, false) } }
        folder.edit("Shop", "- [ ] Something else")
        repository.refresh()
        assertEquals("- [ ] Something else", folder.text("Shop"))
    }

    @Test
    fun `unchecks everything and undoes it`() = runTest {
        folder.edit("Shop", "- [x] Tofu\n- [ ] Oats\n- [x] Rice")
        repository.refresh()
        val before = list("Shop")
        now = now.plusMinutes(5)
        val checked = repository.uncheckAll("Shop")
        assertEquals("- [ ] Tofu\n- [ ] Oats\n- [ ] Rice", folder.text("Shop"))
        repository.checkAgain("Shop", checked)
        assertEquals("- [x] Tofu\n- [ ] Oats\n- [x] Rice", folder.text("Shop"))
        assertEquals(before.items.filter { it.isChecked }, list("Shop").items.filter { it.isChecked })
    }

    @Test
    fun `sorts the lists for the app and the watch`() = runTest {
        listOf("Dailies", "a Project", "Zoo").forEach { folder.edit(it, "- [ ] Item") }
        repository.refresh()
        assertEquals(listOf("a Project", "Dailies", "Zoo"), names())
        repository.setOrder(ListOrder(isManual = true, listOf("Zoo", "Dailies")))
        assertEquals(listOf("Zoo", "Dailies", "a Project"), names())
        assertEquals(names(), watchNames())
        repository.setOnWatch("Dailies", false)
        assertEquals(listOf("Zoo", "a Project"), watchNames())
        repository.setOrder(repository.overview.value.order.copy(isManual = false))
        assertEquals(listOf("a Project", "Dailies", "Zoo"), names())
    }
}
