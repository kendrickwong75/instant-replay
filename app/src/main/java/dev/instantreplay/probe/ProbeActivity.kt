package dev.instantreplay.probe

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.SurfaceView
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import dev.instantreplay.camera.PreviewHost
import kotlin.concurrent.thread

/** One screen: small live preview, Start and Share buttons, and the report. */
class ProbeActivity : Activity() {
    private val previewHost = PreviewHost()
    private lateinit var startButton: Button
    private lateinit var shareButton: Button
    private lateinit var scroll: ScrollView
    private lateinit var output: TextView
    private var worker: Thread? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(buildLayout())
    }

    private fun buildLayout(): LinearLayout {
        val dp = resources.displayMetrics.density
        fun px(value: Int) = (value * dp).toInt()

        val preview = SurfaceView(this).also(previewHost::attach)
        startButton = Button(this).apply { text = "Start test"; setOnClickListener { startOrAsk() } }
        shareButton = Button(this).apply {
            text = "Share report"
            isEnabled = false
            setOnClickListener { share() }
        }
        output = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            textSize = 11f
            setTextIsSelectable(true)
            text = "Point the camera at a bright scene and keep this app open.\n" +
                "Each camera mode takes about 7 seconds. No video is saved."
        }
        scroll = ScrollView(this).apply { addView(output) }

        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            val previewRow = FrameLayout(context)
            previewRow.addView(preview, FrameLayout.LayoutParams(px(135), px(240), Gravity.CENTER))
            addView(previewRow, LinearLayout.LayoutParams.MATCH_PARENT, px(248))
            addView(LinearLayout(context).apply {
                addView(startButton, LinearLayout.LayoutParams(0, px(56), 1f))
                addView(shareButton, LinearLayout.LayoutParams(0, px(56), 1f))
            })
            addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
                .apply { setMargins(px(12), 0, px(12), px(12)) })
        }
    }

    private fun startOrAsk() {
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startProbe()
        } else {
            requestPermissions(arrayOf(Manifest.permission.CAMERA), CAMERA_REQUEST)
        }
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        if (code != CAMERA_REQUEST) return
        if (results.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            startProbe()
        } else {
            output.text = "The test needs camera permission. Allow it in Settings > Apps > Instant Replay."
        }
    }

    private fun startProbe() {
        if (worker != null) return
        output.text = ""
        startButton.isEnabled = false
        shareButton.isEnabled = false
        worker = thread(name = "probe") {
            try {
                DeviceProbe(this, previewHost, ::append).run()
            } catch (e: InterruptedException) {
                append("\nStopped because the app left the screen. Press Start to run it again.")
            } catch (e: Exception) {
                append("\nProbe stopped: $e")
            } finally {
                runOnUiThread {
                    worker = null
                    startButton.isEnabled = true
                    shareButton.isEnabled = true
                }
            }
        }
    }

    /** Android cuts off camera access in the background, so results would be meaningless. */
    override fun onStop() {
        worker?.interrupt()
        super.onStop()
    }

    private fun append(line: String) = runOnUiThread {
        output.append(line + "\n")
        scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    private fun share() {
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, "Camera probe report")
            .putExtra(Intent.EXTRA_TEXT, output.text.toString())
        startActivity(Intent.createChooser(send, "Share report"))
    }

    private companion object {
        const val CAMERA_REQUEST = 1
    }
}
