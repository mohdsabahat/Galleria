package dev.sabahat.photos.data

import android.content.ContentResolver
import android.provider.MediaStore

class PhotoRepository(private val cr: ContentResolver) {

    /** Image IDs, oldest first, so the newest photo is last (shown at the bottom). */
    fun loadImageIds(): LongArray {
        val ids = ArrayList<Long>(8192)
        cr.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Images.Media._ID),
            null,
            null,
            "${MediaStore.Images.Media.DATE_TAKEN} ASC, ${MediaStore.Images.Media._ID} ASC",
        )?.use { c ->
            while (c.moveToNext()) ids.add(c.getLong(0))
        }
        return ids.toLongArray()
    }
}
