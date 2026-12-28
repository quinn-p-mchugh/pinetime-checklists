package net.quinnmchugh.checklists.ui

import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.time.LocalTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.quinnmchugh.checklists.ChecklistApp
import net.quinnmchugh.checklists.data.DocumentFolder

/** Connects the screens to the rest of the app. */
class ChecklistViewModel(private val app: ChecklistApp) : ViewModel() {
    /** Changes to show right away, before they are saved. */
    private val unsavedChecks = MutableStateFlow(emptyMap<ItemKey, Boolean>())
    private val folderStatus = MutableStateFlow(FolderStatus(app.settings.folder.value != null))

    /** What the screens show. */
    val state: StateFlow<UiState> = combine(
        app.repository.overview,
        app.sync.problem,
        unsavedChecks,
        folderStatus,
        app.sync.otherWatch,
    ) { overview, problem, unsaved, folder, otherWatch ->
        UiState.of(overview, problem, unsaved, folder, otherWatch)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_DELAY), UiState())

    /** Reads the files again. */
    fun refresh() {
        folderStatus.update { it.copy(isLoading = true) }
        background.launch {
            val name = app.settings.folder.value?.let(::folderName)
            app.sync.refresh()
            folderStatus.value = FolderStatus(app.settings.folder.value != null, name, isLoading = false)
        }
    }

    /**
     * Uses a folder from now on.
     *
     * Args:
     *   uri: The folder from Android's file picker.
     */
    fun chooseFolder(uri: Uri) {
        val access = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        app.contentResolver.takePersistableUriPermission(uri, access)
        app.settings.setFolder(uri)
        folderStatus.value = FolderStatus(isChosen = true, isLoading = true)
        refresh()
    }

    /** Checks or unchecks an item. */
    fun setChecked(item: ItemKey, isChecked: Boolean) {
        unsavedChecks.update { it + (item to isChecked) }
        background.launch {
            app.sync.setChecked(item.list, item.id, isChecked)
            unsavedChecks.update { if (it[item] == isChecked) it - item else it }
        }
    }

    /** Changes when a list clears, or stops it from clearing if the time is null. */
    fun setResetTime(list: String, time: LocalTime?) {
        background.launch { app.sync.setResetTime(list, time) }
    }

    /** Syncs with the other watch that tried to, instead of the one so far. */
    fun useOtherWatch() = app.sync.useOtherWatch()

    /** Returns an intent that opens Gadgetbridge, or null if it is not installed. */
    fun gadgetbridgeIntent(): Intent? = app.gadgetbridge.launchIntent()

    /** Saving must go on when the screen closes, so this does not use the scope of the screen. */
    private val background: CoroutineScope get() = app.scope

    private fun folderName(uri: Uri): String? = try {
        DocumentFolder(app.contentResolver, uri).name()
    } catch (_: SecurityException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    private companion object {
        const val STOP_DELAY = 5000L
    }
}
