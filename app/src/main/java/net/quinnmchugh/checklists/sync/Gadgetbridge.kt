package net.quinnmchugh.checklists.sync

import android.content.Context
import android.content.Intent
import net.quinnmchugh.checklists.BuildConfig

/**
 * A message from the watch, as Gadgetbridge passes it on.
 *
 * @property address The Bluetooth address of the watch.
 * @property bytes The message.
 */
class ReceivedMessage(val address: String, val bytes: ByteArray)

/** Exchanges messages with the watch through Gadgetbridge's BLE Intent API. */
class Gadgetbridge(private val context: Context) {
    /**
     * Sends a message to the watch. Gadgetbridge drops it without notice if the watch is not connected.
     *
     * Args:
     *   address: The Bluetooth address of the watch.
     *   message: The message.
     */
    fun send(address: String, message: ByteArray) {
        PACKAGES.forEach { packageName ->
            val intent = Intent(ACTION_WRITE)
                .setPackage(packageName)
                .putExtra("EXTRA_DEVICE_ADDRESS", address)
                .putExtra("EXTRA_CHARACTERISTIC_UUID", CHARACTERISTIC)
                .putExtra("EXTRA_PAYLOAD", message.toHexString())
            context.sendBroadcast(intent)
        }
    }

    /** Returns an intent that opens Gadgetbridge, or null if it is not installed. */
    fun launchIntent(): Intent? = PACKAGES.firstNotNullOfOrNull(context.packageManager::getLaunchIntentForPackage)

    companion object {
        const val CHARACTERISTIC = "00c10001-78fc-48fe-8e23-433b3a1942d0"

        /** The package that Gadgetbridge must send messages to. */
        const val APP_PACKAGE = BuildConfig.APPLICATION_ID

        private const val ACTION_WRITE = "nodomain.freeyourgadget.gadgetbridge.ble_api.commands.CHARACTERISTIC_WRITE"
        private const val ACTION_CHANGED = "nodomain.freeyourgadget.gadgetbridge.ble_api.events.CHARACTERISTIC_CHANGED"
        private val PACKAGES = listOf(
            "nodomain.freeyourgadget.gadgetbridge",
            "nodomain.freeyourgadget.gadgetbridge.nightly",
            "nodomain.freeyourgadget.gadgetbridge.nightly_nopebble",
        )

        /**
         * Reads a broadcast from Gadgetbridge.
         *
         * Args:
         *   intent: The broadcast.
         *
         * Returns:
         *   The message, or null if the broadcast is about something else.
         */
        fun parse(intent: Intent): ReceivedMessage? {
            // Events call this extra EXTRA_CHARACTERISTIC, but commands call it EXTRA_CHARACTERISTIC_UUID
            val characteristic = intent.getStringExtra("EXTRA_CHARACTERISTIC")
            val address = intent.getStringExtra("EXTRA_DEVICE_ADDRESS")
            val payload = intent.getStringExtra("EXTRA_PAYLOAD")
            if (intent.action != ACTION_CHANGED || !CHARACTERISTIC.equals(characteristic, ignoreCase = true)) return null
            if (address == null || payload == null) return null
            return try {
                ReceivedMessage(address, payload.hexToByteArray())
            } catch (_: IllegalArgumentException) {
                null
            }
        }
    }
}
