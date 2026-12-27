package com.team.phytoy.camera

import android.content.Context
import android.net.Uri

/** Keep the v1 URI set. Either member may have been favorited before grouping. */
internal class PhotoFavorites(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("tovicam_photo_ui", Context.MODE_PRIVATE)

    private fun save(key: String, values: Set<String>) {
        prefs.edit().putStringSet(key, values.toSet()).apply()
    }

    fun pinnedStyles(): Set<String> = prefs.getStringSet("pinned_styles", emptySet()).orEmpty()

    fun savePinnedStyles(styles: Set<String>) = save("pinned_styles", styles)

    fun snapshot(): Set<String> = prefs.getStringSet("favorite_uris", emptySet()).orEmpty()

    fun contains(photo: PhotoStore.SavedPhoto, values: Set<String> = snapshot()) =
        photo.uri.toString() in values || photo.original?.uri?.toString() in values

    fun toggle(photo: PhotoStore.SavedPhoto): Boolean {
        val values = snapshot().toMutableSet()
        val added = !contains(photo, values)
        if (added) values.add(photo.uri.toString()) else {
            values.remove(photo.uri.toString())
            photo.original?.let { values.remove(it.uri.toString()) }
        }
        save("favorite_uris", values)
        return added
    }

    fun onDeleted(uri: Uri, survivor: Uri?) {
        val values = snapshot().toMutableSet()
        if (!values.remove(uri.toString())) return
        if (survivor != null) values.add(survivor.toString())
        save("favorite_uris", values)
    }
}
