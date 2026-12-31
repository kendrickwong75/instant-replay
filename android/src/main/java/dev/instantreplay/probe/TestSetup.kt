package dev.instantreplay.probe

import android.media.MediaFormat

/** Settings that may decide whether a phone reaches its advertised frame rate. */
data class TestSetup(
    val label: String,
    val withPreview: Boolean = true,
    val mimeType: String = MediaFormat.MIMETYPE_VIDEO_AVC,
    /** Ask the encoder to reserve enough speed for this rate. */
    val requestEncoderSpeed: Boolean = true,
    /** Tell the encoder the rate the camera captures at. */
    val declareCaptureRate: Boolean = false,
    /** Tell the camera the frame rate while the session is being created. */
    val rateAtSessionSetup: Boolean = true,
) {
    companion object {
        val STANDARD = TestSetup("standard setup")

        /** Each entry changes one thing, except the last, which combines two. */
        val DIAGNOSIS = listOf(
            STANDARD,
            TestSetup("no preview", withPreview = false),
            TestSetup("HEVC encoder", mimeType = MediaFormat.MIMETYPE_VIDEO_HEVC),
            TestSetup("no encoder speed request", requestEncoderSpeed = false),
            TestSetup("capture rate declared", declareCaptureRate = true),
            TestSetup("frame rate not set at session setup", rateAtSessionSetup = false),
            TestSetup("no preview + HEVC", withPreview = false, mimeType = MediaFormat.MIMETYPE_VIDEO_HEVC),
        )
    }
}
