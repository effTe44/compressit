package fr.floriant4.compressit.engine

import androidx.annotation.StringRes
import fr.floriant4.compressit.R

/**
 * Préréglages de compression. Valeurs provisoires issues des premières mesures sur Galaxy S23
 * (voir compressit-docs/AVANCEMENT.md) ; elles seront ajustées après les mesures de qualité (VMAF).
 *
 * Son en AAC et non en Opus : Opus dans un MP4 est lu avec un décalage son/image par le lecteur
 * du téléphone (constaté sur S23 ; le fichier lui-même est synchronisé).
 */
enum class Preset(
    @param:StringRes val label: Int,
    @param:StringRes val description: Int,
) {
    /** AV1 logiciel, bonne qualité. */
    BALANCED(R.string.preset_balanced, R.string.preset_balanced_desc),

    /** AV1 logiciel, réduction maximale. */
    SMALLEST(R.string.preset_smallest, R.string.preset_smallest_desc),

    /** HEVC logiciel (x265) : lisible presque partout. */
    COMPATIBLE(R.string.preset_compatible, R.string.preset_compatible_desc),

    /** HEVC matériel : très rapide, moins efficace. */
    FAST(R.string.preset_fast, R.string.preset_fast_desc);

    /** Arguments FFmpeg de sortie (après l'entrée), sans le fichier de sortie. */
    fun outputArgs(info: VideoInfo): List<String> {
        val args = mutableListOf("-map", "0:v:0", "-map", "0:a:0?", "-map_chapters", "-1")
        when (this) {
            BALANCED -> {
                args += videoFilter(maxShortSide = 1080)
                args += listOf("-c:v", "libsvtav1", "-preset", "10", "-crf", "35", "-pix_fmt", "yuv420p")
                args += listOf("-c:a", "aac", "-b:a", "96k")
            }
            SMALLEST -> {
                args += videoFilter(maxShortSide = 720)
                args += listOf("-c:v", "libsvtav1", "-preset", "10", "-crf", "42", "-pix_fmt", "yuv420p")
                args += listOf("-c:a", "aac", "-b:a", "48k", "-ac", "1")
            }
            COMPATIBLE -> {
                args += videoFilter(maxShortSide = 1080)
                args += listOf("-c:v", "libx265", "-preset", "fast", "-crf", "28", "-pix_fmt", "yuv420p", "-tag:v", "hvc1")
                args += listOf("-c:a", "aac", "-b:a", "96k")
            }
            FAST -> {
                args += videoFilter(maxShortSide = 1080, extra = ",format=nv12")
                args += listOf("-c:v", "hevc_mediacodec", "-b:v", hardwareBitrate(info).toString(), "-tag:v", "hvc1")
                args += listOf("-c:a", "aac", "-b:a", "96k")
            }
        }
        args += listOf("-movflags", "+faststart")
        return args
    }

    /**
     * Débit de l'encodeur matériel : environ 45 % du débit vidéo source (sans dépasser un
     * plafond qui dépend de la résolution de sortie), pour ne jamais produire un fichier
     * plus gros que l'original (cas observé avec un débit fixe sur une source déjà compressée).
     */
    private fun hardwareBitrate(info: VideoInfo): Long {
        val outShort = minOf(info.shortSide, 1080).coerceAtLeast(1)
        val ceiling = if (outShort >= 1080) 4_000_000L else 2_500_000L
        val sourceVideo = ((info.bitrate ?: ceiling * 2) - AUDIO_ESTIMATE).coerceAtLeast(400_000L)
        return (sourceVideo * 45 / 100).coerceIn(300_000L, ceiling)
    }

    private companion object {
        const val AUDIO_ESTIMATE = 128_000L

        /** Réduit le petit côté à [maxShortSide] (portrait ou paysage) et plafonne à 30 i/s. */
        fun videoFilter(maxShortSide: Int, extra: String = ""): List<String> {
            val s = maxShortSide
            val scale = "scale=w='if(gt(iw,ih),-2,min($s,iw))':h='if(gt(iw,ih),min($s,ih),-2)':flags=bicubic"
            return listOf("-vf", "$scale,fps='min(30,source_fps)'$extra")
        }
    }
}
