package net.quinnmchugh.checklists.sync

import android.app.Application
import java.time.LocalDateTime
import kotlinx.coroutines.test.runTest
import net.quinnmchugh.checklists.core.ChecklistRepository
import net.quinnmchugh.checklists.core.FakeFolder
import net.quinnmchugh.checklists.core.FakeStorage
import net.quinnmchugh.checklists.data.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class ChecklistSyncTest {
    private val application = RuntimeEnvironment.getApplication()
    private val settings = Settings(application)
    private val now = LocalDateTime.of(2026, 3, 2, 8, 0)
    private val folder = FakeFolder { now }
    private val repository = ChecklistRepository({ folder }, FakeStorage(), { now }, { 7u })

    /** The first message of a new watch. */
    private val hello = byteArrayOf(2, 1) + ByteArray(13)

    private fun answeredAddresses() =
        shadowOf(application).broadcastIntents.mapNotNull { it.getStringExtra("EXTRA_DEVICE_ADDRESS") }.distinct()

    @Test
    fun `another watch must be confirmed`() = runTest {
        val sync = ChecklistSync(repository, settings, Gadgetbridge(application), this) {}
        sync.onMessage(ReceivedMessage("AA:AA", hello))
        sync.onMessage(ReceivedMessage("BB:BB", hello))
        assertEquals("AA:AA", settings.watchAddress)
        assertEquals(listOf("AA:AA"), answeredAddresses())
        assertEquals("BB:BB", sync.otherWatch.value)

        sync.useOtherWatch()
        assertNull(sync.otherWatch.value)
        sync.onMessage(ReceivedMessage("bb:bb", hello))
        assertEquals(listOf("AA:AA", "bb:bb"), answeredAddresses())
    }
}
