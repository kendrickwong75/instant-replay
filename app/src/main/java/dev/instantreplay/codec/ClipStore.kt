package dev.instantreplay.codec

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

data class SavedClip(val uri: Uri, val name: String)

/** The app's videos in the gallery folder Movies/InstantReplay. */
class ClipStore(private val context: Context) {
    private val resolver = context.contentResolver
    private val prefs = context.getSharedPreferences("clips", Context.MODE_PRIVATE)
    private val collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

    /** Creates an empty video that stays hidden from the gallery until publish(). */
    fun create(prefix: String = "Replay"): SavedClip {
        val name = "${prefix}_${time("yyyyMMdd_HHmmss")}.mp4"
        val uri = resolver.insert(collection, ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, FOLDER)
            put(MediaStore.Video.Media.IS_PENDING, 1)
        })
        return SavedClip(checkNotNull(uri) { "could not create the video file" }, name)
    }

    private fun time(pattern: String) = LocalDateTime.now().format(DateTimeFormatter.ofPattern(pattern, Locale.US))

    /** Saves a picture to the gallery folder Pictures/InstantReplay and returns its name. */
    fun savePhoto(picture: Bitmap): String {
        val name = "Frame_${time("yyyyMMdd_HHmmss_SSS")}.jpg"
        val uri = resolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, PHOTO_FOLDER)
            put(MediaStore.Images.Media.IS_PENDING, 1)
        })
        checkNotNull(uri) { "could not create the photo" }
        try {
            checkNotNull(resolver.openOutputStream(uri)).use {
                check(picture.compress(Bitmap.CompressFormat.JPEG, 95, it)) { "could not write the photo" }
            }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        return name
    }

    /** Shows the video in the gallery. [asLast] makes it the one that "Delete last" deletes. */
    fun publish(clip: SavedClip, asLast: Boolean = true) {
        resolver.update(clip.uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
        if (asLast) prefs.edit().putString(KEY_URI, clip.uri.toString()).putString(KEY_NAME, clip.name).apply()
    }

    /** Removes an unusable file. */
    fun discard(clip: SavedClip) {
        resolver.delete(clip.uri, null, null)
    }

    /** The clip saved most recently, or null if it was deleted, here or in another app. */
    fun lastSaved(): SavedClip? {
        val uri = Uri.parse(prefs.getString(KEY_URI, null) ?: return null)
        val exists = runCatching {
            resolver.query(uri, arrayOf(MediaStore.Video.Media._ID), null, null, null)?.use { it.count > 0 }
        }.getOrNull() ?: false
        return if (exists) SavedClip(uri, prefs.getString(KEY_NAME, null).orEmpty()) else null
    }

    /** Permanently deletes exactly this clip. Returns false if it was already gone. */
    fun delete(clip: SavedClip): Boolean {
        val deleted = resolver.delete(clip.uri, null, null) > 0
        if (prefs.getString(KEY_URI, null) == clip.uri.toString()) prefs.edit().clear().apply()
        return deleted
    }

    /**
     * Publishes videos left hidden because the app died while recording. Files that cannot be
     * played are left alone; Android removes hidden files by itself after about a week.
     * Never call this while a recording is being written.
     */
    fun recoverInterrupted(): List<SavedClip> = hiddenClips().filter { isPlayable(it.uri) }.onEach { publish(it) }

    private fun hiddenClips(): List<SavedClip> {
        val columns = arrayOf(MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME)
        val where = "${MediaStore.Video.Media.IS_PENDING} = 1 AND ${MediaStore.Video.Media.OWNER_PACKAGE_NAME} = ?"
        val owner = arrayOf(context.packageName)
        val rows = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            resolver.query(collection, columns, Bundle().apply {
                putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
                putString(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION, where)
                putStringArray(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, owner)
            }, null)
        } else {
            @Suppress("DEPRECATION") // the replacement needs Android 11
            resolver.query(MediaStore.setIncludePending(collection), columns, where, owner, null)
        }
        return rows?.use {
            buildList {
                while (it.moveToNext()) add(SavedClip(ContentUris.withAppendedId(collection, it.getLong(0)), it.getString(1)))
            }
        }.orEmpty()
    }

    private fun isPlayable(uri: Uri): Boolean = runCatching {
        val reader = MediaMetadataRetriever()
        try {
            resolver.openFileDescriptor(uri, "r")!!.use { reader.setDataSource(it.fileDescriptor) }
            (reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0) > 0
        } finally {
            reader.release()
        }
    }.getOrDefault(false)

    private companion object {
        const val FOLDER = "Movies/InstantReplay"
        const val PHOTO_FOLDER = "Pictures/InstantReplay"
        const val KEY_URI = "last_uri"
        const val KEY_NAME = "last_name"
    }
}
