package com.rea.contentcam.gallery

import android.content.ContentUris
import android.content.Context
import android.content.IntentSender
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import com.rea.contentcam.model.GalleryPairGroup
import com.rea.contentcam.model.GalleryVideoItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Queries Movies/REA ContentCam via Scoped Storage MediaStore and groups
 * REA_yyyyMMdd_HHmm_portrait.mp4 + REA_yyyyMMdd_HHmm_landscape.mp4 pairs together.
 */
class GalleryRepository(private val context: Context) {

    suspend fun loadGroupedRecordings(): List<GalleryPairGroup> = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.DURATION,
            MediaStore.Video.Media.SIZE,
            MediaStore.Video.Media.DATE_ADDED,
            MediaStore.Video.Media.RELATIVE_PATH
        )
        val selection = "${MediaStore.Video.Media.RELATIVE_PATH} LIKE ?"
        val selectionArgs = arrayOf("%${Environment.DIRECTORY_MOVIES}/REA ContentCam%")
        val sortOrder = "${MediaStore.Video.Media.DATE_ADDED} DESC"

        val items = mutableListOf<GalleryVideoItem>()
        resolver.query(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            projection,
            selection,
            selectionArgs,
            sortOrder
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
            val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
            val durCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
            val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
            val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)

            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                val uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)
                items += GalleryVideoItem(
                    uri = uri,
                    displayName = cursor.getString(nameCol) ?: "REA_video.mp4",
                    durationMs = cursor.getLong(durCol),
                    sizeBytes = cursor.getLong(sizeCol),
                    dateAddedSec = cursor.getLong(dateCol)
                )
            }
        }

        // Group by timestamp prefix: REA_20261201_1430
        val grouped = linkedMapOf<String, MutableList<GalleryVideoItem>>()
        for (item in items) {
            val key = extractGroupKey(item.displayName)
            grouped.getOrPut(key) { mutableListOf() }.add(item)
        }

        val dateFmt = SimpleDateFormat("MMM d, yyyy · HH:mm", Locale.US)
        grouped.map { (key, groupItems) ->
            val portrait = groupItems.firstOrNull { it.displayName.contains("_portrait") }
            val landscape = groupItems.firstOrNull { it.displayName.contains("_landscape") }
            val raws = groupItems.filter { it.displayName.contains("_raw_") }
            val newestSec = groupItems.maxOfOrNull { it.dateAddedSec } ?: 0L
            GalleryPairGroup(
                timestampKey = key,
                formattedDate = dateFmt.format(Date(newestSec * 1000L)),
                portrait = portrait,
                landscape = landscape,
                rawStreams = raws
            )
        }
    }

    fun buildDeleteIntentSender(uris: List<Uri>): IntentSender {
        return MediaStore.createDeleteRequest(context.contentResolver, uris).intentSender
    }

    private fun extractGroupKey(fileName: String): String {
        val parts = fileName.removeSuffix(".mp4").split("_")
        return if (parts.size >= 3 && parts[0] == "REA") {
            "${parts[0]}_${parts[1]}_${parts[2]}"
        } else {
            fileName.removeSuffix(".mp4")
        }
    }
}
