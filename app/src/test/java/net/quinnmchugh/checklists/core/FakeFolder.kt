package net.quinnmchugh.checklists.core

import java.time.LocalDateTime

/** Keeps files in memory. */
class FakeFolder(private val clock: () -> LocalDateTime) : ChecklistFolder {
    private data class StoredFile(val text: String, val modifiedAt: LocalDateTime)

    private val stored = sortedMapOf<String, StoredFile>()
    var history: String? = null

    /** Called before each write. It can throw to simulate a failure. */
    var beforeWrite: () -> Unit = {}

    /** Edits a file the way another app does. */
    fun edit(name: String, text: String) {
        stored[name] = StoredFile(text, clock())
    }

    fun remove(name: String) {
        stored -= name
    }

    fun text(name: String): String = stored.getValue(name).text

    override fun files() = stored.map { (name, file) -> ChecklistFile(name, file.modifiedAt) }

    override fun read(name: String): String? = stored.getValue(name).text

    override fun write(name: String, text: String) {
        beforeWrite()
        edit(name, text)
    }

    override fun readBytes(name: String): ByteArray = stored.getValue(name).text.encodeToByteArray()

    /** Refuses to create, rename, and delete files, like some cloud storage. */
    var isRefusing = false

    override fun create(name: String, text: String): String? {
        if (isRefusing) return null
        edit(name, text)
        return name
    }

    override fun rename(name: String, newName: String): String? {
        if (isRefusing) return null
        stored[newName] = checkNotNull(stored.remove(name))
        return newName
    }

    override fun delete(name: String): Boolean {
        if (!isRefusing) stored -= name
        return !isRefusing
    }

    override fun readHistory() = history

    override fun changeHistory(change: History.Change) {
        beforeWrite()
        history = when (change) {
            is History.Change.Append -> history + change.text
            is History.Change.Replace -> change.text
        }
    }

    /** The history as "date item done time" lines. */
    fun historyLines(): List<String> =
        history?.let { Csv.parse(it) }.orEmpty().drop(1).map { "${it[0]} ${it[2]} ${it[3]} ${it[4]}".trim() }
}

/** Keeps the state in memory. */
class FakeStorage : StateStorage {
    private var state = ChecklistState()

    override fun load() = state

    override fun save(state: ChecklistState) {
        this.state = state
    }
}
