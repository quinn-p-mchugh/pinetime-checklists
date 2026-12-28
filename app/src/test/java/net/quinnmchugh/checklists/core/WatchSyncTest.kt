package net.quinnmchugh.checklists.core

import java.io.BufferedReader
import java.io.BufferedWriter
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.random.Random
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/**
 * Connects the app's sync code to the watch's real code, which runs as a program on the computer.
 *
 * The program comes from tests/checklist/run.sh in the firmware. Set WATCH_PROGRAM to its path. Without it, these tests
 * are skipped.
 */
class WatchSyncTest {
    private var now = LocalDateTime.of(2026, 3, 2, 8, 0)
    private val folder = FakeFolder { now }
    private val repository = ChecklistRepository({ folder }, FakeStorage(), { now }, { 7u })
    private var lossRate = 0.0
    private var random = Random(1)
    private lateinit var watch: Process
    private lateinit var input: BufferedWriter
    private lateinit var output: BufferedReader

    @Before
    fun startWatch() {
        val program = System.getenv("WATCH_PROGRAM")
        assumeTrue("WATCH_PROGRAM is not set", program != null)
        watch = ProcessBuilder(program).redirectError(ProcessBuilder.Redirect.INHERIT).start()
        input = watch.outputStream.bufferedWriter()
        output = watch.inputStream.bufferedReader()
        folder.edit("Morning", "---\nreset: \"04:00\"\n---\n- [ ] Stretch\n- [ ] Water **plants**\n- [ ] Lunch")
        folder.edit("Shop", "- [ ] Tofu\n- [ ] Oats 🌾")
    }

    @After
    fun stopWatch() {
        if (::watch.isInitialized) watch.destroy()
    }

    /** Runs a command and returns its output. Messages from the watch go to the app and the answers go back. */
    private suspend fun run(command: String): List<String> {
        val lines = command(command)
        val messages = ArrayDeque(lines.filter { it.startsWith("send ") })
        while (messages.isNotEmpty()) {
            val message = messages.removeFirst().removePrefix("send ")
            if (isLost()) continue
            val answer = repository.answerWatch(message.hexToByteArray()) ?: continue
            if (!isLost()) messages += command("receive ${answer.toHexString()}").filter { it.startsWith("send ") }
        }
        return lines.filterNot { it.startsWith("send ") }
    }

    private fun isLost() = random.nextDouble() < lossRate

    private fun command(command: String): List<String> {
        input.write("$command\n")
        input.flush()
        val lines = mutableListOf<String>()
        while (true) {
            val line = checkNotNull(output.readLine()) { "The watch program stopped" }
            if (line == "ok") return lines
            check(line != "failed") { "$command failed" }
            lines += line
        }
    }

    private suspend fun setTime(time: LocalDateTime) {
        now = time
        run("time ${time.toLocalSeconds()}")
    }

    private suspend fun push() {
        val status = repository.statusForWatch() ?: return
        if (!isLost()) run("receive ${status.toHexString()}")
    }

    private suspend fun watchItems() = run("items").map { it.removePrefix("item ") }

    private fun phoneItems() = repository.overview.value.lists.flatMap { list ->
        list.items.map { "${list.name}\t${WatchText.convert(it.text, 60)}\t${if (it.isChecked) 1 else 0}" }
    }

    private suspend fun connect() {
        setTime(now)
        run("connect")
    }

    @Test
    fun `the watch gets the lists and the app gets the taps`() = runTest {
        connect()
        assertEquals(
            listOf("Morning\tStretch\t0", "Morning\tWater plants\t0", "Morning\tLunch\t0", "Shop\tTofu\t0", "Shop\tOats\t0"),
            watchItems(),
        )
        run("tap 4")
        assertEquals("- [ ] Tofu\n- [x] Oats 🌾", folder.text("Shop"))
    }

    @Test
    fun `an edit in another app reaches the watch`() = runTest {
        connect()
        now = now.plusMinutes(1)
        folder.edit("Shop", "- [x] Lentils\n- [ ] Tofu")
        repository.refresh()
        push()
        assertEquals(listOf("Shop\tLentils\t1", "Shop\tTofu\t0"), watchItems().takeLast(2))
    }

    @Test
    fun `late taps correct the history`() = runTest {
        connect()
        run("disconnect")
        setTime(LocalDateTime.of(2026, 3, 2, 21, 15))
        run("tap 0")
        now = LocalDateTime.of(2026, 3, 3, 4, 1)
        repository.refresh()
        assertEquals("2026-03-02 Stretch FALSE", folder.historyLines().first())
        setTime(LocalDateTime.of(2026, 3, 3, 9, 0))
        run("tap 1")
        run("connect")
        assertEquals("2026-03-02 Stretch TRUE 2026-03-02 21:15:00", folder.historyLines().first())
        assertEquals(3, folder.historyLines().size)
        assertEquals(phoneItems(), watchItems())
        assertEquals("Morning\tStretch\t0", watchItems()[0])
        assertEquals("Morning\tWater plants\t1", watchItems()[1])
    }

    @Test
    fun `the newer change wins`() = runTest {
        connect()
        run("disconnect")
        setTime(now.plusMinutes(10))
        run("tap 3")
        now = now.plusMinutes(10)
        val shop = repository.overview.value.lists.last()
        repository.setChecked("Shop", shop.itemIds()[0], true)
        now = now.plusMinutes(1)
        repository.setChecked("Shop", shop.itemIds()[0], false)
        connect()
        assertEquals("Shop\tTofu\t0", watchItems()[3])
        assertEquals("- [ ] Tofu\n- [ ] Oats 🌾", folder.text("Shop"))
    }

    @Test
    fun `the watch knows the order and the shortcut`() = runTest {
        connect()
        assertEquals(listOf("shortcut "), run("shortcut"))
        repository.setOrder(ListOrder(isManual = true, listOf("Shop", "Morning")))
        repository.setShortcut("Morning")
        push()
        assertEquals(listOf("Shop", "Morning"), watchItems().map { it.substringBefore("\t") }.distinct())
        assertEquals(listOf("shortcut Morning"), run("shortcut"))
    }

    @Test
    fun `the watch leaves out the same days`() = runTest {
        // 2 March 2026 is a Monday
        repository.refresh()
        repository.setReset("Morning", ResetSchedule(LocalTime.of(4, 0), setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY)))
        repository.setShortcut("Morning")
        connect()
        run("tap 0")
        run("disconnect")
        setTime(LocalDateTime.of(2026, 3, 4, 3, 59))
        repository.refresh()
        assertEquals("Morning\tStretch\t1", watchItems()[0])
        assertEquals(phoneItems(), watchItems())
        setTime(LocalDateTime.of(2026, 3, 4, 4, 0))
        repository.refresh()
        assertEquals("Morning\tStretch\t0", watchItems()[0])
        assertEquals(phoneItems(), watchItems())
        assertEquals(listOf("shortcut Morning"), run("shortcut"))
    }

    @Test
    fun `an unsent tap survives a new name`() = runTest {
        connect()
        now = now.plusMinutes(2)
        repository.refresh()
        run("disconnect")
        run("tap 0")
        val draft = ListDraft.of("Morning", folder.text("Morning")).withText(0, "Yoga").first
        repository.saveItems(draft, replacesOthers = false)
        repository.renameList("Morning", "Dailies")
        connect()
        assertEquals("Dailies\tYoga\t1", watchItems()[0])
        assertEquals(true, folder.text("Dailies").contains("- [x] Yoga"))
    }

    @Test
    fun `the watch takes as many items as it holds`() = runTest {
        folder.edit("Morning", (1..150).joinToString("\n") { "- [ ] Item $it" })
        (1..18).forEach { list -> folder.edit("List $list", (1..90).joinToString("\n") { "- [x] $list-$it" }) }
        connect()
        assertEquals(WatchContent.MAX_ITEMS, watchItems().size)
        run("tap ${WatchContent.MAX_ITEMS - 1}")
        assertEquals("0", watchItems().last().substringAfterLast("\t"))
        val tapped = repository.overview.value.watchContent.items.last()
        assertEquals(false, repository.overview.value.lists[tapped.listIndex].items[tapped.itemIndex].isChecked)
    }

    @Test
    fun `the watch takes the first lists if there are too many`() = runTest {
        (10..60).forEach { folder.edit("$it", "- [ ] Item") }
        connect()
        assertEquals(WatchContent.MAX_LISTS, watchItems().map { it.substringBefore("\t") }.distinct().size)
    }

    @Test
    fun `the watch takes as much text as it holds`() = runTest {
        (1..18).forEach { list -> folder.edit("List $list", (1..90).joinToString("\n") { "- [ ] $it " + "x".repeat(200) }) }
        connect()
        val content = repository.overview.value.watchContent
        assertEquals(content.items.size, watchItems().size)
        assertEquals(true, content.bytes.size in 64_000..65_000)
        assertEquals(100, watchItems()[0].split("\t")[1].length)
    }

    @Test
    fun `both sides agree after random changes and lost messages`() = runTest {
        repeat(60) { round ->
            random = Random(round)
            lossRate = random.nextDouble(0.6)
            repeat(25) { randomStep() }
            lossRate = 0.0
            run("disconnect")
            connect()
            repository.refresh()
            push()
            assertEquals("Round $round", phoneItems(), watchItems())
            assertEquals("Round $round", listOf("pending 0"), run("pending"))
            assertEquals("Round $round", folder.historyLines().map { it.substringBefore(" TRUE").substringBefore(" FALSE") }.distinct().size, folder.historyLines().size)
        }
    }

    private suspend fun randomStep() {
        when (random.nextInt(10)) {
            in 0..2 -> if (watchItems().isNotEmpty()) run("tap ${random.nextInt(watchItems().size)}")
            3 -> run("connect")
            4 -> run("disconnect")
            5 -> run("advance 6000")
            6 -> setTime(now.plusMinutes(random.nextLong(600)))
            7 -> run("restart")
            8 -> checkOnPhone()
            9 -> editShop()
        }
    }

    private suspend fun checkOnPhone() {
        val list = repository.overview.value.lists.randomOrNull(random) ?: return
        repository.setChecked(list.name, list.itemIds().random(random), random.nextBoolean())
        push()
    }

    private suspend fun editShop() {
        val items = listOf("Tofu", "Oats 🌾", "Lentils", "Rice").shuffled(random).take(random.nextInt(1, 5))
        folder.edit("Shop", items.joinToString("\n") { "- [${if (random.nextBoolean()) "x" else " "}] $it" })
        repository.refresh()
        push()
    }
}
