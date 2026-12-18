package app.hamta.messenger.mesh

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Serializes GATT notifications and characteristic writes so that only one frame
 * is in flight per connection.
 *
 * Android refuses (or silently drops) a notify/write that is issued before the
 * previous one completed. Large packets are split into hundreds of ~450 byte
 * fragments; at the old fixed 20 ms pacing many frames were dropped and the
 * receiver never got a complete fragment set. Waiting for the GATT callback of
 * every frame fixes that for every multi-fragment photo and voice note.
 */
object BleFrameFlowControl {
    /** How long we wait for one frame to complete before retrying. */
    private const val ACK_TIMEOUT_MS = 600L

    /** Pause before retrying a refused frame. */
    private const val RETRY_DELAY_MS = 15L

    /** How many times one frame is tried before giving up. */
    private const val MAX_ATTEMPTS = 5

    private class PendingFrame {
        val latch = CountDownLatch(1)
        @Volatile var success: Boolean = false
    }

    private val pending = ConcurrentHashMap<String, PendingFrame>()

    /** Called by GATT callbacks: onNotificationSent / onCharacteristicWrite. */
    fun onFrameCompleted(address: String, success: Boolean) {
        val frame = pending.remove(address) ?: return
        frame.success = success
        frame.latch.countDown()
    }

    /** Release a waiting sender when the connection goes away. */
    fun onDisconnected(address: String) {
        val frame = pending.remove(address) ?: return
        frame.latch.countDown()
    }

    /**
     * Send one frame to [address] and wait until the GATT stack confirms it.
     * [send] must return false when the stack refuses the operation right away.
     */
    fun send(address: String, send: () -> Boolean): Boolean {
        for (attempt in 0 until MAX_ATTEMPTS) {
            val frame = PendingFrame()
            val previous = pending.put(address, frame)
            previous?.latch?.countDown()

            val accepted = try {
                send()
            } catch (_: Exception) {
                false
            }

            if (!accepted) {
                if (pending[address] === frame) pending.remove(address)
                sleep(RETRY_DELAY_MS)
                continue
            }

            val signalled = frame.latch.await(ACK_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            if (pending[address] === frame) pending.remove(address)
            if (signalled && frame.success) return true
            sleep(RETRY_DELAY_MS)
        }
        return false
    }

    private fun sleep(ms: Long) {
        try {
            Thread.sleep(ms)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }
}
