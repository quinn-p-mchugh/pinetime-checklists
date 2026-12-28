package net.quinnmchugh.checklists.core

import java.nio.BufferUnderflowException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * A tap on the watch.
 *
 * @property itemId The item, as in [ItemId].
 * @property time When it happened, in local seconds since 1970.
 * @property isChecked The state of the box after the tap.
 */
data class WatchEvent(val itemId: UInt, val time: Long, val isChecked: Boolean)

/** A message from the watch. */
sealed interface WatchMessage {
    /**
     * Tells what the watch has and asks for a status.
     *
     * @property logId The watch's record of taps, or 0 if it has none yet.
     * @property revision The content the watch has.
     * @property acknowledgedSequence The last tap that the watch knows the app has saved.
     * @property events The taps after that one, oldest first.
     */
    data class Sync(
        val logId: UInt,
        val revision: UInt,
        val acknowledgedSequence: UInt,
        val events: List<WatchEvent>,
    ) : WatchMessage

    /** Asks for the part of the content that starts at [offset]. */
    data class GetContent(val revision: UInt, val offset: Int) : WatchMessage
}

/** Reads and writes the messages described in the firmware's doc/ChecklistService.md. */
object WatchProtocol {
    private const val VERSION: Byte = 2
    private const val TYPE_SYNC: Byte = 1
    private const val TYPE_GET_CONTENT: Byte = 2
    private const val TYPE_STATUS: Byte = 3
    private const val TYPE_CONTENT: Byte = 4
    private const val STATUS_HEADER_SIZE = 22
    private const val CONTENT_HEADER_SIZE = 8
    private const val MAX_CONTENT_PART = 200

    /**
     * Reads a message from the watch.
     *
     * Args:
     *   bytes: The message.
     *
     * Returns:
     *   The message, or null if this version of the app does not understand it.
     */
    fun parse(bytes: ByteArray): WatchMessage? {
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        return try {
            if (buffer.get() != VERSION) return null
            when (buffer.get()) {
                TYPE_SYNC -> parseSync(buffer)
                TYPE_GET_CONTENT -> WatchMessage.GetContent(buffer.uInt(), buffer.uShort())
                else -> null
            }
        } catch (_: BufferUnderflowException) {
            null
        }
    }

    private fun parseSync(buffer: ByteBuffer): WatchMessage.Sync {
        val logId = buffer.uInt()
        val revision = buffer.uInt()
        val acknowledgedSequence = buffer.uInt()
        val count = buffer.get().toUByte().toInt()
        val events = List(count) { WatchEvent(buffer.uInt(), buffer.uInt().toLong(), buffer.get() != 0.toByte()) }
        return WatchMessage.Sync(logId, revision, acknowledgedSequence, events)
    }

    /**
     * Writes a message that tells the watch which items are checked.
     *
     * Args:
     *   state: The current state of the lists and the watch.
     *   content: The same lists as the watch stores them.
     *   now: The current local time in seconds since 1970.
     *
     * Returns:
     *   The message.
     */
    fun status(state: ChecklistState, content: WatchContent, now: Long): ByteArray {
        val bits = ByteArray((content.items.size + 7) / 8)
        content.items.forEachIndexed { index, item ->
            if (state.lists[item.listIndex].items[item.itemIndex].isChecked) {
                bits[index / 8] = (bits[index / 8].toInt() or (1 shl (index % 8))).toByte()
            }
        }
        return message(TYPE_STATUS, STATUS_HEADER_SIZE + bits.size)
            .putInt(state.watch.logId.toInt())
            .putInt(state.watch.lastSequence.toInt())
            .putInt(content.revision.toInt())
            .putShort(content.bytes.size.toShort())
            .putInt(now.toInt())
            .putShort(content.items.size.toShort())
            .put(bits)
            .array()
    }

    /**
     * Writes a message with the part of the content the watch asked for.
     *
     * Args:
     *   request: The watch's request.
     *   content: The current content.
     *
     * Returns:
     *   The message. It contains no data if the watch asked for content that is no longer current.
     */
    fun contentPart(request: WatchMessage.GetContent, content: WatchContent): ByteArray {
        val isCurrent = request.revision == content.revision && request.offset < content.bytes.size
        val length = if (isCurrent) minOf(MAX_CONTENT_PART, content.bytes.size - request.offset) else 0
        return message(TYPE_CONTENT, CONTENT_HEADER_SIZE + length)
            .putInt(request.revision.toInt())
            .putShort(request.offset.toShort())
            .put(content.bytes, if (isCurrent) request.offset else 0, length)
            .array()
    }

    private fun message(type: Byte, size: Int): ByteBuffer =
        ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN).put(VERSION).put(type)

    private fun ByteBuffer.uInt(): UInt = getInt().toUInt()

    private fun ByteBuffer.uShort(): Int = getShort().toUShort().toInt()
}
