package net.quinnmchugh.checklists.data

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.io.File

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

    /** Creates a file. Android sends this request as a call with the folder and the name. */
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        check(method == "android:createDocument") { "Unexpected call: $method" }
        @Suppress("DEPRECATION")
        val parent = checkNotNull(extras?.getParcelable<Uri>("uri"))
        val created = File(file(parent), checkNotNull(extras.getString(Document.COLUMN_DISPLAY_NAME)))
        created.createNewFile()
        return Bundle().apply { putParcelable("uri", DocumentsContract.buildDocumentUriUsingTree(parent, created.path)) }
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
        const val AUTHORITY = "net.quinnmchugh.checklists.test"
    }
}
