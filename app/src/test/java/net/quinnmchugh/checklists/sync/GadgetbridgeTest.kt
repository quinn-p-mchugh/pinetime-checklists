package net.quinnmchugh.checklists.sync

import android.app.Application
import android.content.Intent
import org.junit.Assert.assertArrayEquals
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
class GadgetbridgeTest {
    private fun event(characteristic: String = Gadgetbridge.CHARACTERISTIC, payload: String = "02FF") =
        Intent("nodomain.freeyourgadget.gadgetbridge.ble_api.events.CHARACTERISTIC_CHANGED")
            .putExtra("EXTRA_DEVICE_ADDRESS", "00:11:22:33:44:55")
            .putExtra("EXTRA_CHARACTERISTIC", characteristic)
            .putExtra("EXTRA_PAYLOAD", payload)

    @Test
    fun `reads messages from the watch`() {
        val message = checkNotNull(Gadgetbridge.parse(event(Gadgetbridge.CHARACTERISTIC.uppercase())))
        assertEquals("00:11:22:33:44:55", message.address)
        assertArrayEquals(byteArrayOf(2, -1), message.bytes)
    }

    @Test
    fun `ignores everything else`() {
        assertNull(Gadgetbridge.parse(event(characteristic = "something else")))
        assertNull(Gadgetbridge.parse(event(payload = "zz")))
        assertNull(Gadgetbridge.parse(Intent("other")))
    }

    @Test
    fun `sends hexadecimal text to Gadgetbridge`() {
        val application = RuntimeEnvironment.getApplication()
        Gadgetbridge(application).send("00:11:22:33:44:55", byteArrayOf(2, 3, -1))
        val intent = shadowOf(application).broadcastIntents.first()
        assertEquals("nodomain.freeyourgadget.gadgetbridge.ble_api.commands.CHARACTERISTIC_WRITE", intent.action)
        assertEquals("nodomain.freeyourgadget.gadgetbridge", intent.`package`)
        assertEquals("0203ff", intent.getStringExtra("EXTRA_PAYLOAD"))
        assertEquals(Gadgetbridge.CHARACTERISTIC, intent.getStringExtra("EXTRA_CHARACTERISTIC_UUID"))
    }
}
