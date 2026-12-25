package com.team.phytoy.camera

import android.app.RecoverableSecurityException
import android.content.ContentUris
import android.content.Context
import android.content.IntentSender
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Size
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException

/**
 * Private + MediaStore index for 8mm vintage MP4 clips saved under Movies/PhyToy.
 * Mirrors PhotoLibrary so 8mm clips appear directly inside the in-app gallery.
 */
internal class VideoLibrary(context: Context) {
    sealed class DeleteResult {
        data object Deleted : DeleteResult()
        data class ConsentRequired(val intentSender: IntentSender) : DeleteResult()
        data object Failed : DeleteResult()
    }

    data class Entry(
        val uri: Uri,
        val displayName: String,
        val durationSeconds: Int,
        val capturedAtMillis: Long,
    )

    private val appContext = context.applicationContext
    private val resolver = appContext.contentResolver
    private val prefs = appContext.getSharedPreferences("phytoy_video_library", Context.MODE_PRIVATE)

    fun record(uri: Uri, displayName: String, durationSeconds: Int, capturedAtMillis: Long = System.currentTimeMillis()) {
        synchronized(LOCK) {
            val map = readLocal().associateBy { it.uri.toString() }.toMutableMap()
            map[uri.toString()] = Entry(uri, displayName, durationSeconds.coerceAtLeast(1), capturedAtMillis)
            writeLocal(map.values.toList())
        }
    }

    fun remove(uri: Uri) {
        synchronized(LOCK) {
            val current = readLocal()
            val updated = current.filterNot { it.uri == uri }
            if (updated.size != current.size) writeLocal(updated)
        }
    }

    /** Call off the UI thread after app confirmation; platform consent is returned to the activity. */
    fun delete(entry: Entry): DeleteResult {
        if (!isVideoUri(entry.uri)) return DeleteResult.Failed
        return try {
            // Zero rows also means success after a confirmed Android 11+ delete request.
            if (resolver.delete(entry.uri, null, null) < 0) DeleteResult.Failed
            else {
                remove(entry.uri)
                DeleteResult.Deleted
            }
        } catch (exception: SecurityException) {
            try {
                when {
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> DeleteResult.ConsentRequired(
                        MediaStore.createDeleteRequest(resolver, listOf(entry.uri)).intentSender,
                    )
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && exception is RecoverableSecurityException ->
                        DeleteResult.ConsentRequired(exception.userAction.actionIntent.intentSender)
                    else -> DeleteResult.Failed
                }
            } catch (_: Exception) { DeleteResult.Failed }
        } catch (_: Exception) { DeleteResult.Failed }
    }

    private fun isVideoUri(uri: Uri): Boolean = uri.scheme == "content" && uri.authority == MediaStore.AUTHORITY &&
        uri.pathSegments.let { parts ->
            parts.size == 4 && parts[1] == "video" && parts[2] == "media" && parts[3].toLongOrNull() != null
        }

    fun entries(): List<Entry> {
        // Perform MediaStore discovery and FD liveness checks outside LOCK.
        val snapshot = synchronized(LOCK) { readLocal() }
        val discovered = discoverOwnVideos()
        val mergedSnapshot = linkedMapOf<String, Entry>()
        snapshot.forEach { mergedSnapshot[it.uri.toString()] = it }
        val hadNewDiscovered = discovered.any { it.uri.toString() !in mergedSnapshot }
        discovered.forEach { entry -> mergedSnapshot.putIfAbsent(entry.uri.toString(), entry) }

        val deadKeys = mutableSetOf<String>()
        mergedSnapshot.forEach { (key, entry) ->
            val alive = try {
                resolver.openFileDescriptor(entry.uri, "r").use { it != null }
            } catch (_: FileNotFoundException) {
                false
            } catch (_: SecurityException) {
                false
            } catch (_: Exception) {
                true
            }
            if (!alive) deadKeys.add(key)
        }

        return synchronized(LOCK) {
            val latest = readLocal()
            val finalMap = linkedMapOf<String, Entry>()
            latest.forEach { finalMap[it.uri.toString()] = it }
            val addedOnMerge = discovered.any { it.uri.toString() !in finalMap }
            discovered.forEach { entry -> finalMap.putIfAbsent(entry.uri.toString(), entry) }
            val removedDead = finalMap.keys.removeAll(deadKeys)
            val sorted = finalMap.values.sortedByDescending { it.capturedAtMillis }
            if (hadNewDiscovered || addedOnMerge || removedDead) {
                writeLocal(sorted)
            }
            sorted
        }
    }

    fun loadThumbnail(uri: Uri): Bitmap? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching { resolver.loadThumbnail(uri, Size(360, 360), null) }.getOrNull()?.let { return it }
        }
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(appContext, uri)
            val raw = retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return null
            val scale = minOf(360f / raw.width, 360f / raw.height, 1f)
            if (scale < 1f) {
                Bitmap.createScaledBitmap(raw, (raw.width * scale).toInt().coerceAtLeast(32), (raw.height * scale).toInt().coerceAtLeast(32), true)
                    .also { if (it !== raw) raw.recycle() }
            } else raw
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun discoverOwnVideos(): List<Entry> {
        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.DURATION,
            MediaStore.Video.Media.DATE_TAKEN,
            MediaStore.Video.Media.DATE_MODIFIED,
        )
        val selection: String
        val args: Array<String>
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            selection = "${MediaStore.Video.Media.RELATIVE_PATH} = ? AND ${MediaStore.Video.Media.DISPLAY_NAME} LIKE ?" +
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) " AND ${MediaStore.MediaColumns.OWNER_PACKAGE_NAME} = ?" else ""
            args = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                arrayOf("Movies/PhyToy/", "PT_%", appContext.packageName)
            } else arrayOf("Movies/PhyToy/", "PT_%")
        } else {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "PhyToy")
            @Suppress("DEPRECATION")
            selection = "${MediaStore.Video.Media.DATA} LIKE ? AND ${MediaStore.Video.Media.DISPLAY_NAME} LIKE ?"
            args = arrayOf(dir.absolutePath + "/%", "PT_%")
        }
        return try {
            val found = mutableListOf<Entry>()
            resolver.query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, projection, selection, args, null)?.use { cursor ->
                while (cursor.moveToNext()) {
                    val name = cursor.getString(1).orEmpty()
                    if (!name.startsWith("PT_")) continue
                    val uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cursor.getLong(0))
                    val durationSec = ((cursor.getLong(2) + 500L) / 1_000L).toInt().coerceAtLeast(1)
                    val taken = cursor.getLong(3).takeIf { it > 0 } ?: (cursor.getLong(4) * 1_000L)
                    found.add(Entry(uri, name, durationSec, taken))
                }
            }
            found
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun readLocal(): List<Entry> {
        val raw = prefs.getString("videos_v1", null) ?: return emptyList()
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            runCatching {
                val obj = array.getJSONObject(i)
                val uri = Uri.parse(obj.getString("uri"))
                Entry(uri, obj.optString("name"), obj.optInt("duration", 1), obj.optLong("capturedAt"))
            }.getOrNull()
        }
    }

    private fun writeLocal(list: List<Entry>) {
        val array = JSONArray()
        list.sortedByDescending { it.capturedAtMillis }.take(512).forEach { e ->
            array.put(JSONObject().apply {
                put("uri", e.uri.toString())
                put("name", e.displayName)
                put("duration", e.durationSeconds)
                put("capturedAt", e.capturedAtMillis)
            })
        }
        prefs.edit().putString("videos_v1", array.toString()).apply()
    }

    companion object {
        private val LOCK = Any()
    }
}
