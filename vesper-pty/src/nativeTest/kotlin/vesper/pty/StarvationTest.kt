package vesper.pty

import vesper.pty.PtyLimits.MAX_LOCKED_BYTES
import kotlin.test.Test
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** A 60 Hz frame budget is 16 ms; a frame read may wait for at most one hold plus scheduling noise. */
private val MAX_FRAME_WAIT = 250.milliseconds
private val FRAME_INTERVAL = 2.milliseconds

/**
 * Frame reads that must find output fed since the previous read. Each one took the lock between two
 * holds of a live flood, which is what starvation would prevent. Counting them instead of bytes
 * keeps the test independent of how fast the runner's child and console can write.
 */
private const val MIN_RACED_FRAMES = 100
private val FLOOD_AT_LEAST = 2.seconds
private val FLOOD_AT_MOST = 30.seconds

/** Counts what each hold feeds, as the UI's terminal would parse it. */
private class FloodSink : Sink {
    var fed = 0L
    var thisHold = 0
    var worstHold = 0

    override fun feed(bytes: ByteArray) {
        fed += bytes.size
        thisHold += bytes.size
    }

    override fun drainReplies(limit: Int): ByteArray? = null

    override fun childExited(status: ExitStatus) = Unit

    override fun wantsWakeup(now: Instant): Boolean {
        worstHold = maxOf(worstHold, thisHold)
        thisHold = 0
        return true
    }
}

class StarvationTest {
    @Test
    fun aFloodingChildCannotStarveAFrameRead() {
        val lock = FairLock()
        val sink = FloodSink()
        var frames = 0
        var raced = 0
        var worstWait = Duration.ZERO
        var fed = 0L
        spawn(flood(), sink, lock).use { pty ->
            val start = now()
            while (true) {
                val asked = now()
                // The frame read: what the UI does under the same lock every frame.
                val nowFed = lock.withLock { sink.fed }
                worstWait = maxOf(worstWait, asked.elapsedNow())
                frames++
                if (nowFed > fed) raced++
                fed = nowFed
                val elapsed = start.elapsedNow()
                if (elapsed >= FLOOD_AT_LEAST && raced >= MIN_RACED_FRAMES) break
                if (elapsed >= FLOOD_AT_MOST) break
                sleep(FRAME_INTERVAL)
            }
            assertNull(pty.failure)
        }
        val worstHold = lock.withLock { sink.worstHold }
        println(
            "starvation: $frames frames, $raced raced the flood, $fed bytes fed, worst frame wait $worstWait, worst hold $worstHold bytes",
        )
        assertTrue(
            raced >= MIN_RACED_FRAMES,
            "only $raced of $frames frames found new output, fed $fed, worst wait $worstWait, worst hold $worstHold",
        )
        assertTrue(
            worstWait <= MAX_FRAME_WAIT,
            "a frame read waited $worstWait, fed $fed, frames $frames",
        )
        assertTrue(
            worstHold <= MAX_LOCKED_BYTES,
            "a hold fed $worstHold bytes, fed $fed, worst wait $worstWait",
        )
    }
}
