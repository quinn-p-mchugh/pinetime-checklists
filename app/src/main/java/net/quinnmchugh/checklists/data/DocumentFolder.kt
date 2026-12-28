package net.quinnmchugh.checklists.data

import android.content.ContentResolver
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.util.Log
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import net.quinnmchugh.checklists.core.ChecklistFile
import net.quinnmchugh.checklists.core.ChecklistFolder
import net.quinnmchugh.checklists.core.History
import net.quinnmchugh.checklists.core.UnreadableHistoryException

/** A folder that the person chose with Android's file picker. */
class DocumentFolder(private val resolver: ContentResolver, private val treeUri: Uri) : ChecklistFolder {
    private data class Entry(val name: String, val uri: Uri, val modifiedAt: LocalDateTime?)

    private val folderUri: Uri
        get() = DocumentsContract.buildDocumentUriUsingTree(treeUri, DocumentsContract.getTreeDocumentId(treeUri))

    private var markdownFiles = emptyMap<String, Entry>()

    /** The name of the folder. */
    fun name(): String? =
        resolver.query(folderUri, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }

    override fun files(): List<ChecklistFile> {
        markdownFiles = entries()
            .filter { it.name.endsWith(MARKDOWN_EXTENSION, ignoreCase = true) && !it.name.startsWith(".") }
            .associateBy { it.name.dropLast(MARKDOWN_EXTENSION.length) }
        return markdownFiles.map { (name, entry) -> ChecklistFile(name, entry.modifiedAt) }
    }

    override fun read(name: String): String? = decode(readBytes(name))

    override fun readBytes(name: String): ByteArray = readBytes(markdownFiles.getValue(name).uri)

    override fun write(name: String, text: String) = overwrite(markdownFiles.getValue(name).uri, text)

    override fun create(name: String, text: String): String? = unlessRefused {
        val uri = DocumentsContract.createDocument(resolver, folderUri, MARKDOWN_TYPE, name + MARKDOWN_EXTENSION)
        uri?.let {
            overwrite(it, text)
            markdownNameOf(it, name)
        }
    }

    override fun rename(name: String, newName: String): String? = unlessRefused {
        val uri = markdownFiles.getValue(name).uri
        // Storage that ignores case would find the file itself in the way, so it gets another name in between
        val start = if (name.equals(newName, ignoreCase = true)) renameDocument(uri, "$newName (renaming)") else uri
        start?.let { renameDocument(it, newName) }?.let { markdownNameOf(it, newName) }
    }

    override fun delete(name: String): Boolean =
        unlessRefused { DocumentsContract.deleteDocument(resolver, markdownFiles.getValue(name).uri) } ?: false

    /** Returns where the file is after renaming. Some storage keeps the address and returns null. */
    private fun renameDocument(uri: Uri, newName: String): Uri? =
        DocumentsContract.renameDocument(resolver, uri, newName + MARKDOWN_EXTENSION) ?: uri

    /** Reads the folder again and returns the name that a file really got. */
    private fun markdownNameOf(uri: Uri, wanted: String): String {
        files()
        val id = DocumentsContract.getDocumentId(uri)
        return markdownFiles.values.firstOrNull { DocumentsContract.getDocumentId(it.uri) == id }
            ?.name?.dropLast(MARKDOWN_EXTENSION.length) ?: wanted
    }

    /** Runs an action. Returns null if the app that offers the folder does not support it. */
    private fun <T> unlessRefused(action: () -> T): T? = try {
        action()
    } catch (error: UnsupportedOperationException) {
        refused(error)
    } catch (error: IllegalStateException) {
        refused(error)
    }

    private fun refused(error: Exception): Nothing? {
        Log.w("DocumentFolder", "The storage refused a change", error)
        return null
    }

    override fun readHistory(): String? =
        historyUri()?.let { decode(readBytes(it)) ?: throw UnreadableHistoryException() }

    override fun changeHistory(change: History.Change) {
        val uri = historyUri() ?: createHistory()
        when (change) {
            is History.Change.Append -> append(uri, change.text)
            is History.Change.Replace -> overwrite(uri, change.text)
        }
    }

    private fun historyUri(): Uri? = entries().firstOrNull { it.name == History.FILE_NAME }?.uri

    private fun createHistory(): Uri = DocumentsContract.createDocument(resolver, folderUri, "text/csv", History.FILE_NAME)
        ?: throw IOException("Could not create ${History.FILE_NAME}")

    private fun entries(): List<Entry> {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, DocumentsContract.getTreeDocumentId(treeUri))
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_LAST_MODIFIED)
        val cursor = resolver.query(children, columns, null, null, null) ?: throw IOException("Could not open the folder")
        return cursor.use {
            generateSequence { if (it.moveToNext()) it else null }.map { row ->
                val modified = if (row.isNull(2)) 0L else row.getLong(2)
                Entry(
                    name = row.getString(1),
                    uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, row.getString(0)),
                    modifiedAt = modified.takeIf { time -> time > 0 }?.let(::toLocalTime),
                )
            }.toList()
        }
    }

    private fun readBytes(uri: Uri): ByteArray =
        resolver.openInputStream(uri)?.use { it.readBytes() } ?: throw IOException("Could not read a file")

    /**
     * Overwrites a file from its start and then cuts it to its new length.
     *
     * The usual way empties the file first, so a crash could lose it. This way, a crash while checking a box leaves
     * a complete file, because a checked box and an unchecked one take the same space.
     */
    private fun overwrite(uri: Uri, text: String) {
        val bytes = ByteBuffer.wrap(text.encodeToByteArray())
        val descriptor = resolver.openFileDescriptor(uri, "rw") ?: throw IOException("Could not write a file")
        ParcelFileDescriptor.AutoCloseOutputStream(descriptor).use { output ->
            val length = bytes.remaining().toLong()
            while (bytes.hasRemaining()) output.channel.write(bytes)
            output.channel.truncate(length)
        }
    }

    private fun append(uri: Uri, text: String) {
        val output = resolver.openOutputStream(uri, "wa") ?: throw IOException("Could not write a file")
        output.use { it.write(text.encodeToByteArray()) }
    }

    private companion object {
        const val MARKDOWN_EXTENSION = ".md"
        const val MARKDOWN_TYPE = "text/markdown"

        fun toLocalTime(milliseconds: Long): LocalDateTime =
            LocalDateTime.ofInstant(Instant.ofEpochMilli(milliseconds), ZoneId.systemDefault())

        /** Decodes UTF-8, or returns null if the bytes are something else. */
        fun decode(bytes: ByteArray): String? = try {
            Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: CharacterCodingException) {
            null
        }
    }
}
