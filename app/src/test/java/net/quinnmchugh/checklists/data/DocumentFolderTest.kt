package net.quinnmchugh.checklists.data

import java.io.File
import net.quinnmchugh.checklists.core.ChecklistState
import net.quinnmchugh.checklists.core.History
import net.quinnmchugh.checklists.core.ItemState
import net.quinnmchugh.checklists.core.ListState
import net.quinnmchugh.checklists.core.WatchState
import net.quinnmchugh.checklists.core.UnreadableHistoryException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class DocumentFolderTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private lateinit var folder: DocumentFolder

    @Before
    fun offerFolder() {
        val tree = FolderProvider.offer(temporary.root)
        folder = DocumentFolder(RuntimeEnvironment.getApplication().contentResolver, tree)
    }

    private fun file(name: String) = File(temporary.root, name)

    @Test
    fun `lists only markdown files`() {
        listOf("Shop.md", "Trip.MD", "photo.jpg", ".hidden.md").forEach { file(it).writeText("- [ ] a") }
        assertEquals(setOf("Shop", "Trip"), folder.files().map { it.name }.toSet())
    }

    @Test
    fun `writes shorter and longer text`() {
        file("Shop.md").writeText("- [ ] Käse 🌱")
        folder.files()
        folder.write("Shop", "- [x] a")
        assertEquals("- [x] a", file("Shop.md").readText())
        folder.write("Shop", "- [x] a much longer text")
        assertEquals("- [x] a much longer text", folder.read("Shop"))
    }

    @Test
    fun `creates, renames, and deletes files`() {
        assertEquals("Trip", folder.create("Trip", "- [ ] Tent"))
        assertEquals("- [ ] Tent", folder.read("Trip"))
        assertEquals("trip", folder.rename("Trip", "trip"))
        assertEquals("Holiday 2.0", folder.rename("trip", "Holiday 2.0"))
        assertEquals("- [ ] Tent", file("Holiday 2.0.md").readText())
        assertEquals(1, folder.files().size)
        assertEquals(true, folder.delete("Holiday 2.0"))
        assertEquals(0, folder.files().size)
    }

    @Test
    fun `returns the name that the storage chose`() {
        file("trip.md").writeText("- [ ] a")
        assertEquals("Trip (1)", folder.create("Trip", ""))
        assertEquals("- [ ] a", file("trip.md").readText())
    }

    @Test
    fun `does not read files that are not text`() {
        file("Broken.md").writeBytes(byteArrayOf(0x2D, 0xFF.toByte(), 0xFE.toByte()))
        folder.files()
        assertNull(folder.read("Broken"))
    }

    @Test
    fun `creates and extends the history`() {
        assertNull(folder.readHistory())
        folder.changeHistory(History.Change.Replace("one\n"))
        folder.changeHistory(History.Change.Append("two\n"))
        assertEquals("one\ntwo\n", file(History.FILE_NAME).readText())
    }

    @Test
    fun `refuses a history that is not UTF-8`() {
        val bytes = "caf\u00E9".toByteArray(Charsets.ISO_8859_1)
        file(History.FILE_NAME).writeBytes(bytes)
        assertThrows(UnreadableHistoryException::class.java) { folder.readHistory() }
        assertArrayEquals(bytes, file(History.FILE_NAME).readBytes())
    }

    @Test
    fun `keeps the state and survives a damaged file`() {
        val path = file("state.json")
        val state = ChecklistState(
            listOf(ListState("Shop", 240, 5, listOf(ItemState("a", true, 4)))),
            WatchState(UInt.MAX_VALUE, 3u, 4u, 5),
        )
        assertEquals(ChecklistState(), StateFile(path).load())
        StateFile(path).save(state)
        assertEquals(state, StateFile(path).load())
        path.writeText("{")
        assertEquals(ChecklistState(), StateFile(path).load())
    }
}
