package fr.floriant4.compressit.engine

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Size

/** Informations sur la vidéo source, lues sans décodage. */
data class VideoInfo(
    val uri: Uri,
    val displayName: String,
    val sizeBytes: Long,
    val durationMs: Long,
    /** Dimensions affichées (rotation appliquée). */
    val width: Int,
    val height: Int,
    val bitrate: Long?,
    val hasAudio: Boolean,
) {
    val shortSide: Int get() = minOf(width, height)

    companion object {
        fun read(context: Context, uri: Uri): VideoInfo {
            var name = uri.lastPathSegment ?: "video"
            var size = -1L
            context.contentResolver.query(
                uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null,
            )?.use { c ->
                if (c.moveToFirst()) {
                    c.getString(0)?.let { name = it }
                    if (!c.isNull(1)) size = c.getLong(1)
                }
            }
            if (size < 0) {
                size = context.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: 0L
            }

            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                fun key(k: Int) = retriever.extractMetadata(k)
                val rawW = key(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                val rawH = key(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                val rotation = key(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                val rotated = rotation == 90 || rotation == 270
                return VideoInfo(
                    uri = uri,
                    displayName = name,
                    sizeBytes = size,
                    durationMs = key(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L,
                    width = if (rotated) rawH else rawW,
                    height = if (rotated) rawW else rawH,
                    bitrate = key(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull(),
                    hasAudio = key(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes",
                )
            } finally {
                retriever.release()
            }
        }
    
        /** Miniature de la vidéo (MediaStore si possible, sinon image extraite à 1 s), ou null. */
        fun loadThumbnail(context: Context, uri: Uri, size: Int = 640): Bitmap? =
            runCatching { context.contentResolver.loadThumbnail(uri, Size(size, size), null) }.getOrNull()
                ?: runCatching {
                    val r = MediaMetadataRetriever()
                    try {
                        r.setDataSource(context, uri)
                        r.getScaledFrameAtTime(1_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, size, size)
                    } finally {
                        r.release()
                    }
                }.getOrNull()
    }
}
