package dev.instantreplay.camera

import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** Hands the on-screen preview surface to camera code running on a worker thread. */
class PreviewHost(
    private val onReady: () -> Unit = {},
    /** Runs on the main thread. The camera must stop using the surface before this returns. */
    private val onLost: () -> Unit = {},
) {
    private val lock = ReentrantLock()
    private val changed = lock.newCondition()
    private var view: SurfaceView? = null
    private var width = 0
    private var height = 0
    @Volatile var isReady = false
        private set

    /** Call on the main thread. */
    fun attach(surfaceView: SurfaceView) {
        lock.withLock { view = surfaceView }
        surfaceView.holder.addCallback(object : SurfaceHolder.Callback {
            // A replaced view can report late, so ignore any view that is not the current one.
            private val isCurrent get() = view === surfaceView

            override fun surfaceCreated(holder: SurfaceHolder) {
                if (!isCurrent) return
                isReady = true
                onReady()
            }

            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                if (isCurrent) setSize(width, height)
            }

            override fun surfaceDestroyed(holder: SurfaceHolder) {
                if (!isCurrent) return
                isReady = false
                setSize(0, 0)
                onLost()
            }
        })
    }

    /** Resizes the surface buffer and waits until it is ready. Never call on the main thread. */
    fun surfaceOfSize(width: Int, height: Int): Surface {
        val target = checkNotNull(lock.withLock { view }) { "preview is not on screen" }
        target.post { target.holder.setFixedSize(width, height) }
        lock.withLock {
            var waitNs = TimeUnit.SECONDS.toNanos(5)
            while (this.width != width || this.height != height) {
                check(waitNs > 0) { "preview surface was not ready" }
                waitNs = changed.awaitNanos(waitNs)
            }
        }
        return target.holder.surface
    }

    private fun setSize(width: Int, height: Int) = lock.withLock {
        this.width = width
        this.height = height
        changed.signalAll()
    }
}
