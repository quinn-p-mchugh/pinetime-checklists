package net.quinnmchugh.checklists.core

import java.time.LocalDateTime
import java.time.LocalTime
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * A markdown file in the chosen folder.
 *
 * @property name The file name without ".md".
 * @property modifiedAt When it last changed, or null if the storage does not say.
 */
data class ChecklistFile(val name: String, val modifiedAt: LocalDateTime?)

/** The folder that holds the markdown files and the history. */
interface ChecklistFolder {
    /** Lists the markdown files, not those in subfolders. */
    fun files(): List<ChecklistFile>

    /** Reads a markdown file. Returns null if it is not valid UTF-8 text. */
    fun read(name: String): String?

    fun write(name: String, text: String)

    /**
     * Reads the history, or returns null if there is none yet.
     *
     * Raises:
     *   UnreadableHistoryException: If it is not valid UTF-8 text.
     */
    fun readHistory(): String?

    fun changeHistory(change: History.Change)
}

/** Remembers the app's state between runs. */
interface StateStorage {
    fun load(): ChecklistState

    fun save(state: ChecklistState)
}

/**
 * What the app shows.
 *
 * @property lists The lists, in the order of the watch.
 * @property unreadableFiles The files that are not valid text.
 * @property invalidResets The lists whose `reset` line is not a time.
 * @property watch What the app knows about the watch.
 * @property watchContent What the watch should have.
 */
data class ChecklistOverview(
    val lists: List<ListState> = emptyList(),
    val unreadableFiles: List<String> = emptyList(),
    val invalidResets: Set<String> = emptySet(),
    val watch: WatchState = WatchState(),
    val watchContent: WatchContent = WatchContent.of(emptyList()),
)

/**
 * Keeps the files, the history, and the watch in step.
 *
 * Every change saves the history first, then the file, then the app's state. If the app stops in between, it does the
 * same work again and gets the same result.
 *
 * @param folder Returns the chosen folder, or null if none is chosen.
 * @param storage Where the app keeps its state.
 * @param clock Returns the current local time.
 * @param newLogId Returns a random ID for the record of taps of a new watch.
 */
class ChecklistRepository(
    private val folder: () -> ChecklistFolder?,
    private val storage: StateStorage,
    private val clock: () -> LocalDateTime,
    private val newLogId: () -> UInt,
) {
    private val mutex = Mutex()
    private val mutableOverview = MutableStateFlow(ChecklistOverview())

    /** The latest state for display. */
    val overview: StateFlow<ChecklistOverview> = mutableOverview.asStateFlow()

    /** Reads all files again and clears the lists that are due. */
    suspend fun refresh() {
        mutex.withLock { folder()?.let(::readFiles) }
    }

    /**
     * Checks or unchecks an item.
     *
     * Args:
     *   list: The name of the list.
     *   itemId: The item, as in [ItemId]. Nothing happens if it no longer exists.
     *   isChecked: The new state.
     */
    suspend fun setChecked(list: String, itemId: UInt, isChecked: Boolean) = mutex.withLock {
        val current = folder() ?: return@withLock
        val state = readFiles(current)
        val changedAt = clock().toLocalSeconds()
        val lists = state.lists.map { candidate ->
            if (candidate.name != list) return@map candidate
            val items = candidate.items.zip(candidate.itemIds()) { item, id ->
                if (id == itemId && item.isChecked != isChecked) ItemState(item.text, isChecked, changedAt) else item
            }
            candidate.copy(items = items)
        }
        saveLists(current, state, lists)
    }

    /**
     * Changes when a list clears.
     *
     * Args:
     *   list: The name of the list.
     *   time: The time of day, or null to never clear it.
     */
    suspend fun setResetTime(list: String, time: LocalTime?) {
        mutex.withLock {
            val current = folder() ?: return@withLock
            // The file may have been renamed or deleted since the screen showed it
            if (readFiles(current).lists.none { it.name == list }) return@withLock
            val text = current.read(list) ?: return@withLock
            current.write(list, ChecklistDocument(text).withResetTime(time).source)
            readFiles(current)
        }
    }

    /**
     * Answers a message from the watch. Taps are saved before the answer confirms them.
     *
     * Args:
     *   bytes: The message.
     *
     * Returns:
     *   The answer, or null if there is none.
     */
    suspend fun answerWatch(bytes: ByteArray): ByteArray? = mutex.withLock {
        val current = folder() ?: return@withLock null
        when (val message = WatchProtocol.parse(bytes)) {
            is WatchMessage.Sync -> {
                saveEvents(current, message)
                statusMessage()
            }
            is WatchMessage.GetContent -> WatchProtocol.contentPart(message, WatchContent.of(storage.load().lists))
            null -> null
        }
    }

    /** Writes a message that tells the watch the current state, or returns null if the app has no watch yet. */
    suspend fun statusForWatch(): ByteArray? = mutex.withLock {
        if (folder() == null || storage.load().watch.logId == 0u) null else statusMessage()
    }

    private fun statusMessage(): ByteArray {
        val state = storage.load()
        return WatchProtocol.status(state, WatchContent.of(state.lists), clock().toLocalSeconds())
    }

    private fun saveEvents(folder: ChecklistFolder, message: WatchMessage.Sync) {
        val state = readFiles(folder)
        val watch = identifyWatch(state.watch, message)
        val alreadySaved = (watch.lastSequence - message.acknowledgedSequence).toInt()
        val events = message.events.drop(alreadySaved)
        val now = clock()
        val result = WatchEvents.apply(state.lists, events, now)
        saveHistory(folder, result.corrections)
        val newWatch = watch.copy(
            lastSequence = watch.lastSequence + events.size.toUInt(),
            revision = message.revision,
            lastContact = now.toLocalSeconds(),
        )
        saveLists(folder, state.copy(watch = newWatch), result.lists)
    }

    /** Finds out which taps the app has already saved from the watch that sent a message. */
    private fun identifyWatch(known: WatchState, message: WatchMessage.Sync): WatchState = when {
        message.logId == 0u && known.logId != 0u && known.lastSequence == 0u -> known
        message.logId == 0u -> known.copy(logId = newLogId(), lastSequence = 0u)
        message.logId != known.logId -> known.copy(logId = message.logId, lastSequence = message.acknowledgedSequence)
        else -> known.copy(lastSequence = maxOf(known.lastSequence, message.acknowledgedSequence))
    }

    /** Reads all files, records the days that ended, and clears the lists that are due. */
    private fun readFiles(folder: ChecklistFolder): ChecklistState {
        val state = storage.load()
        val previous = state.lists.associateBy { it.name }
        val now = clock()
        val unreadable = mutableListOf<String>()
        val invalidResets = mutableSetOf<String>()

        val results = folder.files().sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }).mapNotNull { file ->
            val document = folder.read(file.name)?.let(::ChecklistDocument)
            if (document == null) unreadable += file.name
            if (document == null || document.items.isEmpty()) return@mapNotNull null
            if (document.hasInvalidReset) invalidResets += file.name
            ListMerger.merge(file.name, document, file.modifiedAt, previous[file.name], now)
        }
        saveHistory(folder, results.flatMap { it.history })
        val newState = saveLists(folder, state, results.map { it.list })
        mutableOverview.value = mutableOverview.value.copy(unreadableFiles = unreadable, invalidResets = invalidResets)
        return newState
    }

    private fun saveHistory(folder: ChecklistFolder, entries: List<HistoryEntry>) {
        if (entries.isNotEmpty()) folder.changeHistory(History.update(folder.readHistory(), entries))
    }

    /** Writes the files whose checkboxes changed, then saves the state and shows it. */
    private fun saveLists(folder: ChecklistFolder, state: ChecklistState, lists: List<ListState>): ChecklistState {
        lists.forEach { writeChecks(folder, it) }
        val newState = state.copy(lists = lists)
        storage.save(newState)
        mutableOverview.value = mutableOverview.value.copy(
            lists = lists,
            watch = newState.watch,
            watchContent = WatchContent.of(lists),
        )
        return newState
    }

    /** Reads the file again right before writing it, so that it never brings back an older text. */
    private fun writeChecks(folder: ChecklistFolder, list: ListState) {
        val document = ChecklistDocument(folder.read(list.name) ?: return)
        val wanted = list.itemIds().zip(list.items).toMap()
        val ids = ItemId.forItems(list.name, document.items.map { it.text })
        val checked = document.items.zip(ids) { item, id -> wanted[id]?.isChecked ?: item.isChecked }
        if (document.items.map { it.isChecked } != checked) {
            folder.write(list.name, document.withChecked(checked).source)
        }
    }
}
