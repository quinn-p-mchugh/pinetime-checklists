package net.quinnmchugh.checklists.data

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.io.File
import org.robolectric.Robolectric

/**
 * Offers a folder on the computer the way Android's file picker offers one on the phone.
 *
 * Android's own DocumentsProvider refuses the kind of query that Robolectric makes, so this answers the same requests
 * itself. The path of a file is its document ID.
 */
class FolderProvider : ContentProvider() {
    override fun onCreate() = true

    override fun query(
        uri: Uri,
        projection: Array<String>?,
        selection: String?,
        selectionArgs: Array<String>?,
        sortOrder: String?,
    ): Cursor {
        val file = file(uri)
        val files = if (uri.lastPathSegment == "children") file.listFiles().orEmpty().toList() else listOf(file)
        val columns = projection ?: arrayOf(Document.COLUMN_DOCUMENT_ID)
        return MatrixCursor(columns).apply {
            files.forEach { found -> addRow(columns.map { value(found, it) }) }
        }
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor =
        ParcelFileDescriptor.open(file(uri), ParcelFileDescriptor.parseMode(mode))

    /** Creates, renames, or deletes a file. Android sends these requests as calls. */
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        @Suppress("DEPRECATION")
        val uri = checkNotNull(extras?.getParcelable<Uri>("uri"))
        val name = extras.getString(Document.COLUMN_DISPLAY_NAME)
        val result = when (method) {
            "android:createDocument" -> unusedFile(file(uri), checkNotNull(name)).also { it.createNewFile() }
            "android:renameDocument" -> unusedFile(checkNotNull(file(uri).parentFile), checkNotNull(name))
                .also { check(file(uri).renameTo(it)) }
            "android:deleteDocument" -> file(uri).also { check(it.delete()) }
            else -> error("Unexpected call: $method")
        }
        return Bundle().apply { putParcelable("uri", DocumentsContract.buildDocumentUriUsingTree(uri, result.path)) }
    }

    /** Adds a number to a name that is taken, like Android. Phones do not tell apart uppercase and lowercase. */
    private fun unusedFile(folder: File, name: String): File {
        val taken = folder.list().orEmpty().map { it.lowercase() }
        val names = generateSequence(0) { it + 1 }.map { number ->
            if (number == 0) name else "${name.substringBeforeLast('.')} ($number).${name.substringAfterLast('.')}"
        }
        return File(folder, names.first { it.lowercase() !in taken })
    }

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?) = 0

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?) = 0

    private fun file(uri: Uri) = File(DocumentsContract.getDocumentId(uri))

    private fun value(file: File, column: String): Any? = when (column) {
        Document.COLUMN_DOCUMENT_ID -> file.path
        Document.COLUMN_DISPLAY_NAME -> file.name
        Document.COLUMN_LAST_MODIFIED -> file.lastModified()
        Document.COLUMN_MIME_TYPE -> if (file.isDirectory) Document.MIME_TYPE_DIR else "application/octet-stream"
        else -> null
    }

    companion object {
        /** Offers a folder on the computer. Returns its address, like Android's file picker. */
        fun offer(folder: File): Uri {
            val info = ProviderInfo().apply {
                authority = AUTHORITY
                exported = true
                grantUriPermissions = true
                readPermission = "android.permission.MANAGE_DOCUMENTS"
                writePermission = "android.permission.MANAGE_DOCUMENTS"
            }
            Robolectric.buildContentProvider(FolderProvider::class.java).create(info)
            return DocumentsContract.buildTreeDocumentUri(AUTHORITY, folder.path)
        }

        const val AUTHORITY = "net.quinnmchugh.checklists.test"
    }
}
