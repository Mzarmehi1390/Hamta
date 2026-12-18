package app.hamta.messenger.mesh

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Serializes GATT notifications and characteristic writes so that only one frame
 * is in flight per connection.
 *
 * Android refuses (returns false) a notify/write that is issued while the
 * previous one is still pending, and for some stacks the completion callback is
 * never delivered. This helper:
 *  - waits for the GATT callback when it arrives,
 *  - retries while the stack refuses the operation (busy), and
 *  - treats an accepted frame with no callback as sent after a short wait,
 *    pacing the next frame instead of dropping data.
 *
 * A dropped fragment means a lost photo, so frames are never skipped.
 */
object BleFrameFlowControl {
    /** Max wait for the completion callback of one accepted frame. */
    private const val ACK_TIMEOUT_MS = 350L

    /** Pace between frames / retries. */
    private const val RETRY_DELAY_MS = 20L

    /** How many times a refused (busy) frame is retried (~800 ms). */
    private const val MAX_REFUSED_ATTEMPTS = 40

    /** How many times a failed callback status is retried. */
    private const val MAX_FAILED_RESPONSES = 3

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
     * Send one frame to [address]. [send] must return false when the stack
     * refuses the operation right away (busy / not connected).
     */
    fun send(address: String, send: () -> Boolean): Boolean {
        var refused = 0
        var failed = 0
        while (refused < MAX_REFUSED_ATTEMPTS && failed < MAX_FAILED_RESPONSES) {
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
                refused++
                sleep(RETRY_DELAY_MS)
                continue
            }

            val signalled = frame.latch.await(ACK_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            if (pending[address] === frame) pending.remove(address)
            if (signalled) {
                if (frame.success) return true
                failed++
                sleep(RETRY_DELAY_MS)
                continue
            }

            // Stack accepted the frame but no callback arrived. Assume it went
            // out and pace the next frame so the buffer does not overrun.
            sleep(RETRY_DELAY_MS)
            return true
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
