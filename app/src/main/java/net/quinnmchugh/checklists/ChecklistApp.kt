package net.quinnmchugh.checklists

import android.app.Application
import android.content.Context
import androidx.glance.appwidget.updateAll
import java.io.File
import java.time.LocalDateTime
import kotlin.random.Random
import kotlin.random.nextUInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import net.quinnmchugh.checklists.core.ChecklistRepository
import net.quinnmchugh.checklists.data.DocumentFolder
import net.quinnmchugh.checklists.data.Settings
import net.quinnmchugh.checklists.data.StateFile
import net.quinnmchugh.checklists.sync.BackgroundWork
import net.quinnmchugh.checklists.sync.ChecklistSync
import net.quinnmchugh.checklists.sync.Gadgetbridge
import net.quinnmchugh.checklists.widget.ChecklistWidget

/** Creates the parts of the app and connects them. */
class ChecklistApp : Application() {
    /** Runs work that must finish even if the screen closes. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val settings by lazy { Settings(this) }
    val gadgetbridge by lazy { Gadgetbridge(this) }
    val repository by lazy {
        ChecklistRepository(
            folder = { settings.folder.value?.let { DocumentFolder(contentResolver, it) } },
            storage = StateFile(File(filesDir, "state.json")),
            clock = LocalDateTime::now,
            newLogId = { Random.nextUInt(1u, UInt.MAX_VALUE) },
        )
    }
    val sync by lazy {
        ChecklistSync(
            repository = repository,
            settings = settings,
            gadgetbridge = gadgetbridge,
            scope = scope,
            scheduleReset = { BackgroundWork.scheduleReset(this, repository.overview.value.lists) },
        )
    }

    override fun onCreate() {
        super.onCreate()
        BackgroundWork.scheduleRefresh(this)
        scope.launch { updateWidgets() }
    }

    /** Shows every change in the widgets. */
    private suspend fun updateWidgets() = repository.overview
        .filter { it.isLoaded }
        .map { it.lists to it.widgetLists }
        .distinctUntilChanged()
        .collect { ChecklistWidget().updateAll(this) }

    companion object {
        fun of(context: Context): ChecklistApp = context.applicationContext as ChecklistApp
    }
}
