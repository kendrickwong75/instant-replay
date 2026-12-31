package dev.instantreplay.replay

import android.content.Context

/** How many seconds the user wants to review. Remembered between launches. */
class ReplayLength(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var seconds: Int
        get() = prefs.getInt(KEY, DEFAULT).coerceIn(RANGE)
        set(value) = prefs.edit().putInt(KEY, value.coerceIn(RANGE)).apply()

    companion object {
        private const val KEY = "replay_seconds"
        const val DEFAULT = 5
        const val MAX = 30
        val RANGE = 1..MAX
    }
}
