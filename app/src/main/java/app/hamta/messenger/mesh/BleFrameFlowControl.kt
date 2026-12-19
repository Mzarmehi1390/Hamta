package app.hamta.messenger.mesh

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Serializes GATT notifications and characteristic writes so that only one frame
 * is in flight per connection.
 *
 * Android refuses (returns false) a notify/write that is issued while the
 * previous one is still pending, and for some stacks the completion callback is
 * never delivered. This helper:
 *  - holds a per-connection lock so broadcasts and direct sends never interleave
 *    on the same link (an interleaved write is refused and its fragment is lost),
 *  - waits for the GATT callback when it arrives,
 *  - retries while the stack refuses the operation (busy), and
 *  - resends the same frame when the callback does not arrive in time.
 *
 * A dropped fragment means a lost photo, so frames are never skipped. Resending
 * a fragment is harmless because the receiver stores fragments by index.
 */
object BleFrameFlowControl {
    /** Max wait for the completion callback of one accepted frame. */
    private const val ACK_TIMEOUT_MS = 800L

    /** Pace between frames / retries. */
    private const val RETRY_DELAY_MS = 4L

    /** How many times a refused (busy) frame is retried. */
    private const val MAX_REFUSED_ATTEMPTS = 25

    /** How many times a frame without callback or with an error status is resent. */
    private const val MAX_FAILED_ATTEMPTS = 4

    private class PendingFrame {
        val latch = CountDownLatch(1)
        @Volatile var success: Boolean = false
    }

    private val pending = ConcurrentHashMap<String, PendingFrame>()
    private val locks = ConcurrentHashMap<String, ReentrantLock>()

    private fun lockFor(address: String): ReentrantLock =
        locks.getOrPut(address) { ReentrantLock() }

    /** Called by GATT callbacks: onNotificationSent / onCharacteristicWrite. */
    fun onFrameCompleted(address: String, success: Boolean) {
        val frame = pending.remove(address) ?: return
        frame.success = success
        frame.latch.countDown()
    }

    /** Release a waiting sender when the connection goes away. */
    fun onDisconnected(address: String) {
        locks.remove(address)
        val frame = pending.remove(address) ?: return
        frame.latch.countDown()
    }

    /**
     * Send one frame to [address]. [send] must return false when the stack
     * refuses the operation right away (busy / not connected). Everything
     * inside [send] runs under the per-connection lock.
     */
    fun send(address: String, send: () -> Boolean): Boolean {
        return lockFor(address).withLock {
            var refused = 0
            var failed = 0
            while (refused < MAX_REFUSED_ATTEMPTS && failed < MAX_FAILED_ATTEMPTS) {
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
                if (signalled && frame.success) {
                    return@withLock true
                }

                // No callback or an error status: resend the same frame instead
                // of assuming it went out. Assuming success lost fragments of a
                // large transfer, which made the whole photo fail to reassemble.
                failed++
                sleep(RETRY_DELAY_MS)
            }
            false
        }
    }

    private fun sleep(ms: Long) {
        try {
            Thread.sleep(ms)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }
}
