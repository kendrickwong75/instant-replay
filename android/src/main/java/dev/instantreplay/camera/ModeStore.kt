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

    /** The user's choice is remembered for each lens. */
    fun chosen(ultrawide: Boolean): CameraMode? =
        prefs.getString(key(ultrawide), null)?.let(::decode)?.firstOrNull()

    fun choose(mode: CameraMode) =
        prefs.edit().putString(key(mode.isUltrawide), encode(listOf(mode))).apply()

    private fun key(ultrawide: Boolean) = if (ultrawide) KEY_CHOSEN_ULTRAWIDE else KEY_CHOSEN

    fun clear() = prefs.edit().clear().apply()

    companion object {
        /** Raise the number when the camera check itself changes, so every phone is checked again. */
        private val VALID_FOR = "3 ${Build.FINGERPRINT}"
        private const val KEY_BUILD = "build"
        private const val KEY_WORKING = "working"
        private const val KEY_CHOSEN = "chosen"
        private const val KEY_CHOSEN_ULTRAWIDE = "chosen_ultrawide"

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
