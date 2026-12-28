package net.quinnmchugh.checklists.core

import java.time.LocalDateTime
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

    /** Reads a markdown file as it is, even if it is damaged. */
    fun readBytes(name: String): ByteArray

    /** Replaces the text of a markdown file. */
    fun write(name: String, text: String)

    /** Creates a markdown file. Returns its name, which the storage can change, or null if it refuses. */
    fun create(name: String, text: String): String?

    /** Renames a markdown file. Returns its new name, which the storage can change, or null if it refuses. */
    fun rename(name: String, newName: String): String?

    /** Deletes a markdown file for good. Returns false if the storage refuses. */
    fun delete(name: String): Boolean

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
 * @property fileNames The names of all markdown files, including those that are not shown.
 * @property order How the lists are sorted.
 * @property shortcutList The list that opens with a swipe on the watch face, or null for all lists.
 * @property unreadableFiles The files that are not valid text.
 * @property invalidResets The lists whose `reset` line is not a time.
 * @property widgetLists The list that each widget shows. See [ChecklistState.widgetLists].
 * @property isLoaded Whether the app has read the files since it started.
 * @property watch What the app knows about the watch.
 * @property watchContent What the watch should have.
 */
data class ChecklistOverview(
    val lists: List<ListState> = emptyList(),
    val fileNames: List<String> = emptyList(),
    val order: ListOrder = ListOrder(),
    val shortcutList: String? = null,
    val unreadableFiles: List<String> = emptyList(),
    val invalidResets: Set<String> = emptySet(),
    val widgetLists: Map<Int, String> = emptyMap(),
    val isLoaded: Boolean = false,
    val watch: WatchState = WatchState(),
    val watchContent: WatchContent = WatchContent.of(emptyList()),
)

/** The result of saving an edited list. */
enum class SaveResult {
    SAVED,

    /** Someone else changed or deleted the file since the editing started. Nothing is saved. */
    CONFLICT,
}

/**
 * Keeps the files, the history, and the watch in step.
 *
 * Every change saves the history first, then the file, then the app's state. If the app stops in between, it does the
 * same work again and gets the same result. New names are the exception: the file gets its name first, because the
 * storage can refuse it.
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
        changeItems(current, state, list) { id, item ->
            val isChanged = id == itemId && item.isChecked != isChecked
            if (isChanged) item.copy(isChecked = isChecked, changedAt = changedAt) else item
        }
    }

    /**
     * Changes when a list clears.
     *
     * Args:
     *   list: The name of the list.
     *   schedule: The time and days, or null to never clear it.
     */
    suspend fun setReset(list: String, schedule: ResetSchedule?) {
        mutex.withLock {
            val current = folder() ?: return@withLock
            // The file may have been renamed or deleted since the screen showed it
            if (readFiles(current).lists.none { it.name == list }) return@withLock
            val text = current.read(list) ?: return@withLock
            replaceText(current, list, text, ChecklistDocument(text).withReset(schedule).source)
            readFiles(current, changed = list)
        }
    }

    /**
     * Unchecks all items of a list.
     *
     * Returns:
     *   The items that were checked, with the time of their last change. [checkAgain] takes them to undo this.
     */
    suspend fun uncheckAll(list: String): Map<UInt, Long> = mutex.withLock {
        val current = folder() ?: return@withLock emptyMap()
        val state = readFiles(current)
        val found = state.lists.firstOrNull { it.name == list } ?: return@withLock emptyMap()
        val checked = found.itemIds().zip(found.items).filter { (_, item) -> item.isChecked }
        val changedAt = clock().toLocalSeconds()
        changeItems(current, state, list) { _, item ->
            if (item.isChecked) item.copy(isChecked = false, changedAt = changedAt) else item
        }
        checked.associate { (id, item) -> id to item.changedAt }
    }

    /** Checks items again after [uncheckAll]. */
    suspend fun checkAgain(list: String, checked: Map<UInt, Long>) = mutex.withLock {
        val current = folder() ?: return@withLock
        changeItems(current, readFiles(current), list) { id, item ->
            checked[id]?.let { item.copy(isChecked = true, changedAt = it) } ?: item
        }
    }

    /**
     * Creates an empty list.
     *
     * Returns:
     *   Its name, or null if there is a file with that name or the storage refuses it.
     */
    suspend fun createList(name: String): String? = mutex.withLock {
        val current = folder() ?: return@withLock null
        readFiles(current)
        if (ListName.problem(name, current.names()) != null) return@withLock null
        val created = current.create(name, "") ?: return@withLock null
        // The app shows files without items only if it knows them as lists
        val state = storage.load()
        val list = ListState(created, seenAt = clock().toLocalSeconds(), items = emptyList())
        storage.save(state.copy(lists = state.lists + list))
        readFiles(current, changed = created)
        created
    }

    /**
     * Renames a list, its file, and its rows in the history.
     *
     * Returns:
     *   The new name, or null if there is a file with that name or the storage refuses it.
     */
    suspend fun renameList(list: String, newName: String): String? = mutex.withLock {
        val current = folder() ?: return@withLock null
        val names = readFiles(current).let { current.names() }
        if (list !in names || ListName.problem(newName, names - list) != null) return@withLock null
        // Fails before the file has its new name if the history cannot be changed
        History.update(current.readHistory(), emptyList(), listOf(HistoryRename.OfList(list, newName)))
        val renamed = current.rename(list, newName) ?: return@withLock null
        saveHistory(current, emptyList(), listOf(HistoryRename.OfList(list, renamed)))
        storage.save(storage.load().withRenamedList(list, renamed))
        readFiles(current, changed = renamed)
        renamed
    }

    /** Deletes a list and its file. The history stays. Returns false if the storage refuses it. */
    suspend fun deleteList(list: String): Boolean = mutex.withLock {
        val current = folder() ?: return@withLock false
        readFiles(current)
        if (list !in current.names() || !current.delete(list)) return@withLock false
        val state = storage.load()
        storage.save(
            state.copy(
                lists = state.lists.filter { it.name != list },
                order = state.order.copy(names = state.order.names - list),
                shortcutList = state.shortcutList.takeIf { it != list },
            ),
        )
        readFiles(current)
        true
    }

    /** Reads the text of a list to edit it. Returns null if the file is gone or not text. */
    suspend fun textOf(list: String): String? = mutex.withLock {
        val current = folder() ?: return@withLock null
        readFiles(current)
        if (list in current.names()) current.read(list) else null
    }

    /**
     * Saves the items of a list after editing.
     *
     * Checks that changed in the meantime are kept.
     *
     * Args:
     *   draft: The edited items.
     *   replacesOthers: Whether to save even if someone else changed the file. Their changes are lost.
     */
    suspend fun saveItems(draft: ListDraft, replacesOthers: Boolean): SaveResult? =
        save(draft.list, draft.source, replacesOthers) { current ->
            val document = ChecklistDocument(current ?: draft.source)
            ItemEditor(document).apply(draft.toEditedItems()).source
        }

    /**
     * Saves the whole text of a list after editing. See [saveItems].
     *
     * Args:
     *   list: The name of the list.
     *   source: The text of the file when the editing started.
     *   text: The new text.
     *   replacesOthers: Whether to save even if someone else changed the file.
     */
    suspend fun saveText(list: String, source: String, text: String, replacesOthers: Boolean): SaveResult? =
        save(list, source, replacesOthers) { current ->
            if (current == null) text else withNewerChecks(list, source, current, text)
        }

    /** Adds an item after the last one. Returns null if the file is gone. */
    suspend fun addItem(list: String, text: String): Unit? = mutex.withLock {
        val current = folder() ?: return@withLock null
        readFiles(current)
        val source = if (list in current.names()) current.read(list) else null
        val draft = ListDraft.of(list, source ?: return@withLock null)
        val (withItem, key) = draft.withNewItem()
        val items = withItem.withText(key, text).first.toEditedItems()
        replaceText(current, list, source, ItemEditor(ChecklistDocument(source)).apply(items).source)
        readFiles(current, changed = list)
        Unit
    }

    /** Changes how the lists are sorted, in the app and on the watch. */
    suspend fun setOrder(order: ListOrder) = changeState { it.copy(order = order) }

    /** Chooses the list that opens with a swipe on the watch face, or all lists if [list] is null. */
    suspend fun setShortcut(list: String?) = changeState { it.copy(shortcutList = list) }

    /** Puts a list on the watch or takes it off. */
    suspend fun setOnWatch(list: String, isOnWatch: Boolean) = changeState { state ->
        state.copy(lists = state.lists.map { if (it.name == list) it.copy(isOnWatch = isOnWatch) else it })
    }

    /** Shows or hides checked items on the phone. */
    suspend fun setHidesChecked(list: String, hidesChecked: Boolean) = changeState { state ->
        state.copy(lists = state.lists.map { if (it.name == list) it.copy(hidesChecked = hidesChecked) else it })
    }

    /** Chooses the list that a widget shows. */
    suspend fun setWidgetList(widget: Int, list: String) =
        changeState { it.copy(widgetLists = it.widgetLists + (widget to list)) }

    /** Forgets widgets that were removed. */
    suspend fun forgetWidgets(widgets: Set<Int>) = changeState { it.copy(widgetLists = it.widgetLists - widgets) }

    /** Counts how often the items of a list were done in the last days, in the order of the list. */
    suspend fun historyOf(list: String): List<ItemHistory> = mutex.withLock {
        val current = folder() ?: return@withLock emptyList()
        val found = readFiles(current).lists.firstOrNull { it.name == list } ?: return@withLock emptyList()
        HistorySummary.of(found, current.readHistory().orEmpty(), clock())
    }

    private suspend fun changeState(change: (ChecklistState) -> ChecklistState) = mutex.withLock {
        val current = folder() ?: return@withLock
        readFiles(current)
        storage.save(change(storage.load()))
        readFiles(current)
        Unit
    }

    /**
     * Saves an edited file unless someone else changed it.
     *
     * Args:
     *   newText: Returns the new text. It gets the current text of the file, or null if that one must be replaced.
     *
     * Returns:
     *   The result, or null if the text could not be saved.
     */
    private suspend fun save(
        list: String,
        source: String,
        replacesOthers: Boolean,
        newText: (current: String?) -> String,
    ): SaveResult? = mutex.withLock {
        val folder = folder() ?: return@withLock null
        // Records the days that ended, and adds markers so that renamed items are recognized
        readFiles(folder, changed = list)
        val current = if (list in folder.names()) folder.read(list) else null
        val isUnchanged = current != null &&
            ChecklistDocument(current).withoutAppChanges() == ChecklistDocument(source).withoutAppChanges()
        if (!isUnchanged && !replacesOthers) {
            // The app may have saved the same changes before, while the screen turned
            val isSaved = current != null &&
                ChecklistDocument(current).withoutAppChanges() == ChecklistDocument(newText(null)).withoutAppChanges()
            return@withLock if (isSaved) SaveResult.SAVED else SaveResult.CONFLICT
        }

        val text = newText(current.takeIf { isUnchanged })
        if (list in folder.names()) {
            replaceText(folder, list, current.orEmpty(), text)
        } else {
            folder.create(list, text) ?: return@withLock null
        }
        readFiles(folder, changed = list)
        SaveResult.SAVED
    }

    /** Takes over checks that changed while someone edited the text, unless they changed the same ones. */
    private fun withNewerChecks(list: String, source: String, current: String, text: String): String {
        fun checksOf(document: ChecklistDocument) =
            document.itemIds(list).zip(document.items.map { it.isChecked }).toMap()

        val before = checksOf(ChecklistDocument(source))
        val now = checksOf(ChecklistDocument(current))
        val edited = ChecklistDocument(text)
        val checked = edited.itemIds(list).zip(edited.items) { id, item ->
            if (item.isChecked == before[id]) now[id] ?: item.isChecked else item.isChecked
        }
        return edited.withChecked(checked).source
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
            is WatchMessage.GetContent -> WatchProtocol.contentPart(message, contentOf(storage.load()))
            null -> null
        }
    }

    /** Writes a message that tells the watch the current state, or returns null if the app has no watch yet. */
    suspend fun statusForWatch(): ByteArray? = mutex.withLock {
        if (folder() == null || storage.load().watch.logId == 0u) null else statusMessage()
    }

    private fun statusMessage(): ByteArray {
        val state = storage.load()
        return WatchProtocol.status(state, contentOf(state), clock().toLocalSeconds())
    }

    private fun contentOf(state: ChecklistState): WatchContent = WatchContent.of(state.lists, state.shortcutList)

    private fun ChecklistFolder.names(): List<String> = files().map { it.name }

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

    /**
     * Reads all files, records the days that ended, and clears the lists that are due.
     *
     * Args:
     *   folder: The folder.
     *   changed: The list that the app itself is changing, or null. Its items get their markers right away. Those of
     *     other files wait until nobody has changed the file for a while, because someone could still be typing there.
     */
    private fun readFiles(folder: ChecklistFolder, changed: String? = null): ChecklistState {
        finishPendingWrite(folder)
        val now = clock()
        val files = folder.files()
        val documents = files.associate { it.name to folder.read(it.name)?.let(::ChecklistDocument) }
        val readable = documents.mapNotNull { (name, document) -> document?.let { name to it } }.toMap()
        val before = storage.load()
        val renames = findRenamedLists(before.lists, readable)
        val state = renames.fold(before) { state, (old, new) -> state.withRenamedList(old, new) }
        val previous = state.lists.associateBy { it.name }

        val modifiedAt = files.associate { it.name to it.modifiedAt }
        val marked = readable.filter { (name, document) ->
            val isQuiet = modifiedAt[name]?.let { it <= now.minusSeconds(QUIET_SECONDS) } ?: true
            document.reset != null && (name == changed || isQuiet)
        }.keys
        val withMarkers = ItemMarkers.assign(readable, previous, marked)
        // A list that has lost its last item stays, so that new ones can be added
        val shown = state.order.sort(readable.filter { (name, it) -> it.items.isNotEmpty() || name in previous }.keys.toList())
        val results = shown.map { name ->
            ListMerger.merge(name, withMarkers.getValue(name), modifiedAt[name], previous[name], now)
        }

        val itemRenames = results.flatMap { result -> previous[result.list.name]?.let { renamedItems(it, result.list) }.orEmpty() }
        val listRenames = renames.map { (old, new) -> HistoryRename.OfList(old, new) }
        saveHistory(folder, results.flatMap { it.history }, listRenames + itemRenames)
        readable.forEach { (name, document) ->
            val text = withMarkers.getValue(name).source
            if (text != document.source) replaceText(folder, name, document.source, text)
        }
        val newState = saveLists(folder, state, results.map { it.list })
        mutableOverview.value = mutableOverview.value.copy(
            fileNames = files.map { it.name },
            unreadableFiles = documents.filterValues { it == null }.keys.sortedWith(String.CASE_INSENSITIVE_ORDER),
            invalidResets = shown.filter { readable.getValue(it).hasInvalidReset }.toSet(),
        )
        return newState
    }

    /** Finds lists whose file got another name in another app. Their markers tell. Returns the old and new names. */
    private fun findRenamedLists(
        lists: List<ListState>,
        documents: Map<String, ChecklistDocument>,
    ): List<Pair<String, String>> {
        val gone = lists.filter { it.name !in documents }.toMutableList()
        val known = lists.map { it.name }.toSet()
        return documents.filterKeys { it !in known }.mapNotNull { (name, document) ->
            val markers = document.items.mapNotNull { it.marker }.filter { ItemId.parseMarker(it) != null }.toSet()
            val old = gone.firstOrNull { list -> list.items.any { it.marker in markers } } ?: return@mapNotNull null
            gone -= old
            old.name to name
        }
    }

    private fun renamedItems(old: ListState, new: ListState): List<HistoryRename> {
        val newTexts = new.itemIds().zip(new.items.map { it.text }).toMap()
        val texts = old.items.map { it.text }
        return old.itemIds().zip(texts.zip(ItemId.occurrences(texts))).mapNotNull { (id, item) ->
            val (oldText, occurrence) = item
            val newText = newTexts[id]?.takeIf { it != oldText } ?: return@mapNotNull null
            HistoryRename.OfItem(id, new.name, oldText, newText, occurrence)
        }
    }

    private fun ChecklistState.withRenamedList(old: String, new: String): ChecklistState = copy(
        lists = lists.map { if (it.name == old) it.copy(name = new) else it },
        order = order.renamed(old, new),
        shortcutList = if (shortcutList == old) new else shortcutList,
        widgetLists = widgetLists.mapValues { (_, list) -> if (list == old) new else list },
    )

    private fun saveHistory(
        folder: ChecklistFolder,
        entries: List<HistoryEntry>,
        renames: List<HistoryRename> = emptyList(),
    ) {
        if (entries.isEmpty() && renames.isEmpty()) return
        History.update(folder.readHistory(), entries, renames)?.let(folder::changeHistory)
    }

    /** Writes a text of another length. If the app stops halfway, [finishPendingWrite] completes it. */
    private fun replaceText(folder: ChecklistFolder, name: String, oldText: String, newText: String) {
        if (oldText == newText) return
        storage.save(storage.load().copy(pendingWrite = PendingWrite(name, oldText, newText)))
        folder.write(name, newText)
        storage.save(storage.load().copy(pendingWrite = null))
    }

    private fun finishPendingWrite(folder: ChecklistFolder) {
        val pending = storage.load().pendingWrite ?: return
        val current = if (pending.name in folder.names()) folder.readBytes(pending.name) else null
        if (current != null && pending.isUnfinished(current)) folder.write(pending.name, pending.newText)
        storage.save(storage.load().copy(pendingWrite = null))
    }

    private fun changeItems(
        folder: ChecklistFolder,
        state: ChecklistState,
        list: String,
        change: (id: UInt, item: ItemState) -> ItemState,
    ) {
        val lists = state.lists.map { candidate ->
            if (candidate.name != list) return@map candidate
            candidate.copy(items = candidate.itemIds().zip(candidate.items, change))
        }
        saveLists(folder, state, lists)
    }

    /** Writes the files whose checkboxes changed, then saves the state and shows it. */
    private fun saveLists(folder: ChecklistFolder, state: ChecklistState, lists: List<ListState>): ChecklistState {
        lists.forEach { writeChecks(folder, it) }
        val newState = state.copy(lists = lists)
        storage.save(newState)
        mutableOverview.value = mutableOverview.value.copy(
            lists = lists,
            order = newState.order,
            shortcutList = newState.shortcutList,
            widgetLists = newState.widgetLists,
            isLoaded = true,
            watch = newState.watch,
            watchContent = contentOf(newState),
        )
        return newState
    }

    /** Reads the file again right before writing it, so that it never brings back an older text. */
    private fun writeChecks(folder: ChecklistFolder, list: ListState) {
        val document = ChecklistDocument(folder.read(list.name) ?: return)
        val wanted = list.itemIds().zip(list.items).toMap()
        val checked = document.items.zip(document.itemIds(list.name)) { item, id -> wanted[id]?.isChecked ?: item.isChecked }
        if (document.items.map { it.isChecked } != checked) {
            folder.write(list.name, document.withChecked(checked).source)
        }
    }

    private companion object {
        /** How long nobody may have changed a file before the app adds markers on its own. */
        const val QUIET_SECONDS = 60L
    }
}
