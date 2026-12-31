package dev.instantreplay.replay

import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.thread
import kotlin.concurrent.withLock

/**
 * Moves through one clip. Decoding runs on its own thread; every method returns at once,
 * except close(). If requests arrive faster than frames can be shown, the newest one wins.
 */
class ReplayPlayer(
    private val clip: ReplayClip,
    startIndex: Int,
    speed: Float,
    private val openStepper: () -> FrameStepper,
    /** Called on the player's thread or the caller's thread. */
    private val onState: (State) -> Unit,
) {
    data class State(
        /** Frame on screen, or -1 before the first one. */
        val index: Int,
        val playing: Boolean = false,
        /** Time taken to show the latest frame. */
        val stepMs: Long = 0,
        val error: String? = null,
        val busy: Boolean = false,
    )

    private val lock = ReentrantLock()
    private val wake = lock.newCondition()
    private var target = startIndex
    private var shown = -1
    private var playing = false
    private var speed = speed
    private var nextDueNs = 0L
    private var stepMs = 0L
    private var error: String? = null
    private var closed = false
    @Volatile private var stepper: FrameStepper? = null
    private val worker = thread(name = "replay") { run() }

    /** Moves by single frames and stops playback. */
    fun step(frames: Int) = change {
        playing = false
        target = (target + frames).coerceIn(clip.firstVisible, clip.lastIndex)
    }

    fun seek(index: Int) = change {
        playing = false
        target = index.coerceIn(clip.firstVisible, clip.lastIndex)
    }

    /** Playing from the last frame starts again at the beginning. */
    fun togglePlay() = change {
        playing = !playing
        if (playing && target == clip.lastIndex) target = clip.firstVisible
        nextDueNs = 0
    }

    fun setSpeed(value: Float) = change {
        speed = value
        nextDueNs = 0
    }

    /** Waits until the decoder has let go of the screen surface. */
    fun close() {
        lock.withLock {
            closed = true
            wake.signalAll()
        }
        stepper?.cancel()
        worker.join(2_000)
    }

    private fun change(edit: () -> Unit) {
        lock.withLock {
            if (closed || error != null) return
            edit()
            wake.signalAll()
            onState(state())
        }
    }

    private fun state() = State(shown, playing, stepMs, error, busy = target != shown)

    private fun run() {
        var opened: FrameStepper? = null
        try {
            opened = openStepper()
            stepper = opened
            while (true) {
                val index = waitForNext() ?: return
                val startNs = System.nanoTime()
                val ok = opened.show(index)
                lock.withLock {
                    if (closed) return
                    check(ok) { "the video decoder stopped responding" }
                    shown = index
                    stepMs = (System.nanoTime() - startNs) / 1_000_000
                    onState(state())
                }
            }
        } catch (e: Exception) {
            lock.withLock {
                if (closed) return
                error = "Replay failed: ${e.message ?: e.javaClass.simpleName}"
                playing = false
                onState(state())
            }
        } finally {
            opened?.let { runCatching { it.close() } }
        }
    }

    /** Waits for a request, or for the next frame during playback. Null when closed. */
    private fun waitForNext(): Int? = lock.withLock {
        while (!closed) {
            if (target != shown) return target
            if (!playing) {
                wake.await()
            } else if (shown >= clip.lastIndex) {
                playing = false
                onState(state())
            } else {
                val now = System.nanoTime()
                if (nextDueNs == 0L) nextDueNs = now + gapNs(shown)
                val waitNs = nextDueNs - now
                if (waitNs > 0) {
                    wake.await(waitNs, TimeUnit.NANOSECONDS)
                } else {
                    target = shown + 1
                    // Keep a steady pace, but do not race to catch up after a long delay.
                    val base = if (waitNs < -MAX_LAG_NS) now else nextDueNs
                    nextDueNs = base + if (target < clip.lastIndex) gapNs(target) else 0
                }
            }
        }
        null
    }

    private fun gapNs(index: Int): Long =
        ((clip.frames[index + 1].timeUs - clip.frames[index].timeUs) * 1000 / speed).toLong()

    private companion object {
        const val MAX_LAG_NS = 100_000_000L
    }
}
