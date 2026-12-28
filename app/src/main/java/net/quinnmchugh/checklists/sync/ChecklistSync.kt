package net.quinnmchugh.checklists.sync

import android.util.Log
import java.io.IOException
import java.time.LocalTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import net.quinnmchugh.checklists.core.ChecklistRepository
import net.quinnmchugh.checklists.core.UnexpectedHistoryException
import net.quinnmchugh.checklists.core.UnreadableHistoryException
import net.quinnmchugh.checklists.data.Settings

/** A problem that stops the app from working until the person fixes it. */
enum class SyncProblem { FOLDER_UNAVAILABLE, HISTORY_COLUMNS, HISTORY_ENCODING }

/**
 * Runs every change through the repository and then tells the watch about it.
 *
 * @param scope Outlives the screens, so that a change is always finished.
 * @param scheduleReset Arranges the next call of [refresh] at the time a list clears.
 */
class ChecklistSync(
    private val repository: ChecklistRepository,
    private val settings: Settings,
    private val gadgetbridge: Gadgetbridge,
    private val scope: CoroutineScope,
    private val scheduleReset: () -> Unit,
) {
    private val mutableProblem = MutableStateFlow<SyncProblem?>(null)
    private var sending: Job? = null

    /** The current problem, or null if everything works. */
    val problem: StateFlow<SyncProblem?> = mutableProblem.asStateFlow()

    private val mutableOtherWatch = MutableStateFlow<String?>(null)

    /** The Bluetooth address of another watch that tried to sync, or null if there is none. */
    val otherWatch: StateFlow<String?> = mutableOtherWatch.asStateFlow()

    /** Reads the files again and clears the lists that are due. */
    suspend fun refresh() = change { repository.refresh() }

    /** Checks or unchecks an item. See [ChecklistRepository.setChecked]. */
    suspend fun setChecked(list: String, itemId: UInt, isChecked: Boolean) =
        change { repository.setChecked(list, itemId, isChecked) }

    /** Changes when a list clears. See [ChecklistRepository.setResetTime]. */
    suspend fun setResetTime(list: String, time: LocalTime?) = change { repository.setResetTime(list, time) }

    /**
     * Handles a message from the watch and answers it.
     *
     * Messages from another address are ignored until the person chooses that watch, because any app can send them.
     */
    suspend fun onMessage(message: ReceivedMessage) {
        val knownAddress = settings.watchAddress
        if (knownAddress != null && !knownAddress.equals(message.address, ignoreCase = true)) {
            mutableOtherWatch.value = message.address
            return
        }
        settings.watchAddress = message.address
        val answer = reportingProblems { repository.answerWatch(message.bytes) } ?: return
        gadgetbridge.send(message.address, answer)
        scheduleReset()
    }

    /** Syncs with the watch in [otherWatch] from now on. It gets the lists the next time it writes. */
    fun useOtherWatch() {
        settings.watchAddress = mutableOtherWatch.value ?: return
        mutableOtherWatch.value = null
    }

    private suspend fun change(action: suspend () -> Unit) {
        reportingProblems { action() } ?: return
        scheduleReset()
        sendStatus()
    }

    /** Tells the watch about a change. Repeats it a few times, because Gadgetbridge does not confirm delivery. */
    private suspend fun sendStatus() {
        val address = settings.watchAddress ?: return
        val status = repository.statusForWatch() ?: return
        gadgetbridge.send(address, status)

        val contactBefore = lastContact()
        sending?.cancel()
        sending = scope.launch {
            repeat(REPEATS) {
                delay(REPEAT_DELAY)
                if (lastContact() != contactBefore) return@launch
                repository.statusForWatch()?.let { gadgetbridge.send(address, it) }
            }
        }
    }

    private fun lastContact(): Long? = repository.overview.value.watch.lastContact

    /** Runs an action. Returns null and shows the problem if the files cannot be used. */
    private suspend fun <T> reportingProblems(action: suspend () -> T): T? = try {
        action().also { mutableProblem.value = null }
    } catch (error: UnexpectedHistoryException) {
        report(SyncProblem.HISTORY_COLUMNS, error)
    } catch (error: UnreadableHistoryException) {
        report(SyncProblem.HISTORY_ENCODING, error)
    } catch (error: IOException) {
        report(SyncProblem.FOLDER_UNAVAILABLE, error)
    } catch (error: SecurityException) {
        report(SyncProblem.FOLDER_UNAVAILABLE, error)
    } catch (error: IllegalArgumentException) {
        // Android reports a folder that no longer exists this way
        report(SyncProblem.FOLDER_UNAVAILABLE, error)
    }

    private fun report(problem: SyncProblem, error: Exception): Nothing? {
        Log.w(TAG, "Could not sync the checklists", error)
        mutableProblem.value = problem
        return null
    }

    private companion object {
        const val TAG = "ChecklistSync"
        const val REPEATS = 3
        const val REPEAT_DELAY = 4000L
    }
}
