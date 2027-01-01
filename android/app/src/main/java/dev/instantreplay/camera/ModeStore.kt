package dev.instantreplay.camera

import android.content.Context
import android.os.Build

/** Remembers the calibration result. A system update can change the camera, so it expires then. */
class ModeStore(context: Context) {
    private val prefs = context.getSharedPreferences("camera_modes", Context.MODE_PRIVATE)

    fun loadWorking(): List<CameraMode>? {
        if (prefs.getString(KEY_BUILD, null) != VALID_FOR) return null
        return prefs.getString(KEY_WORKING, null)?.let(::decode)?.ifEmpty { null }
    }

    fun saveWorking(modes: List<CameraMode>) =
        prefs.edit().putString(KEY_BUILD, VALID_FOR).putString(KEY_WORKING, encode(modes)).apply()

    /** What the user picked in the menu. Never the mode that replaces it on the ultrawide lens. */
    var chosen: CameraMode?
        get() = prefs.getString(KEY_CHOSEN, null)?.let(::decode)?.firstOrNull()
        set(value) = prefs.edit().putString(KEY_CHOSEN, value?.let { encode(listOf(it)) }).apply()

    fun clear() = prefs.edit().clear().apply()

    companion object {
        /** Raise the number when the camera check itself changes, so every phone is checked again. */
        private val VALID_FOR = "5 ${Build.FINGERPRINT}"
        private const val KEY_BUILD = "build"
        private const val KEY_WORKING = "working"
        private const val KEY_CHOSEN = "chosen"

        fun encode(modes: List<CameraMode>): String =
            modes.joinToString(";") {
                listOf(it.width, it.height, it.fps, it.cameraFps, it.highSpeed, it.cameraId, it.view, it.zoomRatio, it.physicalId.orEmpty())
                    .joinToString(",")
            }

        /** Skips entries it cannot read. Versions before 0.9 saved only the first six values. */
        fun decode(text: String): List<CameraMode> = text.split(";").mapNotNull { entry ->
            val parts = entry.split(",")
            if (parts.size != 6 && parts.size != 9) return@mapNotNull null
            CameraMode(
                cameraId = parts[5],
                width = parts[0].toIntOrNull() ?: return@mapNotNull null,
                height = parts[1].toIntOrNull() ?: return@mapNotNull null,
                fps = parts[2].toIntOrNull() ?: return@mapNotNull null,
                cameraFps = parts[3].toIntOrNull() ?: return@mapNotNull null,
                highSpeed = parts[4].toBooleanStrictOrNull() ?: return@mapNotNull null,
                view = parts.getOrNull(6)?.toFloatOrNull() ?: 1f,
                zoomRatio = parts.getOrNull(7)?.toFloatOrNull() ?: 1f,
                physicalId = parts.getOrNull(8)?.ifEmpty { null },
            )
        }
    }
}
