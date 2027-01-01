package dev.instantreplay.camera

import android.os.PowerManager

/** How hot Android says the phone is. */
enum class Heat {
    OK,

    /** Android is slowing the phone down, so the frame rate can drop. */
    HOT,

    /** Android may close the camera or shut down at any moment, so save the video now. */
    TOO_HOT;

    companion object {
        fun from(thermalStatus: Int) = when {
            thermalStatus >= PowerManager.THERMAL_STATUS_CRITICAL -> TOO_HOT
            thermalStatus >= PowerManager.THERMAL_STATUS_SEVERE -> HOT
            else -> OK
        }
    }
}
