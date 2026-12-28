package net.quinnmchugh.checklists.ui

import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.quinnmchugh.checklists.ChecklistApp
import net.quinnmchugh.checklists.core.ItemHistory
import net.quinnmchugh.checklists.core.ListDraft
import net.quinnmchugh.checklists.core.ListOrder
import net.quinnmchugh.checklists.core.ResetSchedule
import net.quinnmchugh.checklists.core.SaveResult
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

    /** Changes when a list clears, or stops it from clearing if the schedule is null. */
    fun setReset(list: String, schedule: ResetSchedule?) {
        background.launch { app.sync.setReset(list, schedule) }
    }

    /** Hides or shows checked items. */
    fun setHidesChecked(list: String, hidesChecked: Boolean) {
        background.launch { app.sync.setHidesChecked(list, hidesChecked) }
    }

    /** Counts how often the items of a list were done. Returns null if that failed. */
    suspend fun historyOf(list: String): List<ItemHistory>? = finish { app.sync.historyOf(list) }

    /** Unchecks all items. Returns what [checkAgain] needs to undo this. */
    suspend fun uncheckAll(list: String): Map<UInt, Long> = finish { app.sync.uncheckAll(list) }

    /** Checks items again after [uncheckAll]. */
    fun checkAgain(list: String, checked: Map<UInt, Long>) {
        background.launch { app.sync.checkAgain(list, checked) }
    }

    /** Creates a list. Returns its name, or null if that failed. */
    suspend fun createList(name: String): String? = finish { app.sync.createList(name) }

    /** Renames a list. Returns its new name, or null if that failed. */
    suspend fun renameList(list: String, newName: String): String? = finish { app.sync.renameList(list, newName) }

    /** Deletes a list. Returns whether that worked. */
    suspend fun deleteList(list: String): Boolean = finish { app.sync.deleteList(list) }

    /** Reads the text of a list to edit it, or returns null if that failed. */
    suspend fun textOf(list: String): String? = finish { app.sync.textOf(list) }

    /** Saves edited items. Returns null if that failed. */
    suspend fun saveItems(draft: ListDraft, replacesOthers: Boolean): SaveResult? =
        finish { app.sync.saveItems(draft, replacesOthers) }

    /** Saves an edited text. Returns null if that failed. */
    suspend fun saveText(draft: TextDraft, replacesOthers: Boolean): SaveResult? =
        finish { app.sync.saveText(draft.list, draft.source, draft.text, replacesOthers) }

    /** Adds an item after the last one. Returns whether that worked. */
    suspend fun addItem(list: String, text: String): Boolean = finish { app.sync.addItem(list, text) != null }

    /** Changes how the lists are sorted. */
    fun setOrder(order: ListOrder) {
        background.launch { app.sync.setOrder(order) }
    }

    /** Chooses the list that opens with a swipe on the watch face, or none. */
    fun setShortcut(list: String?) {
        background.launch { app.sync.setShortcut(list) }
    }

    /** Puts a list on the watch or takes it off. */
    fun setOnWatch(list: String, isOnWatch: Boolean) {
        background.launch { app.sync.setOnWatch(list, isOnWatch) }
    }

    /** Runs an action to its end even if the screen that waits for it closes. */
    private suspend fun <T> finish(action: suspend () -> T): T = background.async { action() }.await()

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
