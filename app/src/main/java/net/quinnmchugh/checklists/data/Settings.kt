package net.quinnmchugh.checklists.data

import android.content.Context
import android.net.Uri
import androidx.core.content.edit
import androidx.core.net.toUri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Remembers the chosen folder and the watch. */
class Settings(context: Context) {
    private val preferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val mutableFolder = MutableStateFlow(preferences.getString(FOLDER, null)?.toUri())

    /** The chosen folder, or null if none is chosen. */
    val folder: StateFlow<Uri?> = mutableFolder.asStateFlow()

    /** The Bluetooth address of the watch. The app learns it from the first message, or when the person switches. */
    var watchAddress: String?
        get() = preferences.getString(WATCH_ADDRESS, null)
        set(value) = preferences.edit { putString(WATCH_ADDRESS, value) }

    fun setFolder(uri: Uri) {
        preferences.edit { putString(FOLDER, uri.toString()) }
        mutableFolder.value = uri
    }

    private companion object {
        const val FOLDER = "folder"
        const val WATCH_ADDRESS = "watch_address"
    }
}
