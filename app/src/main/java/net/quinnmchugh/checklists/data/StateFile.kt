package net.quinnmchugh.checklists.data

import android.util.AtomicFile
import android.util.Log
import java.io.File
import java.io.FileNotFoundException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import net.quinnmchugh.checklists.core.ChecklistState
import net.quinnmchugh.checklists.core.StateStorage

/** Keeps the app's state in a file. A crash while saving leaves the earlier state intact. */
class StateFile(file: File) : StateStorage {
    private val file = AtomicFile(file)
    private val json = Json { ignoreUnknownKeys = true }

    override fun load(): ChecklistState = try {
        json.decodeFromString(file.readFully().decodeToString())
    } catch (_: FileNotFoundException) {
        ChecklistState()
    } catch (error: SerializationException) {
        // The markdown files still hold every check, so the app can start over
        Log.e("StateFile", "The saved state is damaged", error)
        ChecklistState()
    }

    override fun save(state: ChecklistState) {
        val bytes = json.encodeToString(ChecklistState.serializer(), state).encodeToByteArray()
        val output = file.startWrite()
        try {
            output.write(bytes)
            file.finishWrite(output)
        } catch (error: Exception) {
            file.failWrite(output)
            throw error
        }
    }
}
