package fr.floriant4.compressit.engine

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.IOException

/** Enregistre une vidéo produite dans Movies/CompressIt via MediaStore (aucune permission requise). */
object MediaStoreSaver {

    private val RELATIVE_PATH = "${Environment.DIRECTORY_MOVIES}/CompressIt"

    fun save(context: Context, file: File, displayName: String): Uri {
        val resolver = context.contentResolver
        val collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, RELATIVE_PATH)
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values) ?: throw IOException("Création impossible dans MediaStore")
        try {
            resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
                ?: throw IOException("Écriture impossible : $uri")
            resolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
            return uri
        } catch (e: Exception) {
            // Supprime uniquement l'entrée que l'on vient de créer.
            resolver.delete(uri, null, null)
            throw e
        }
    }

    /** « video.mp4 » -> « video_compressit.mp4 » */
    fun outputName(sourceName: String): String =
        sourceName.substringBeforeLast('.', sourceName) + "_compressit.mp4"
}
