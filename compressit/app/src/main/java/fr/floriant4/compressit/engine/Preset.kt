package fr.floriant4.compressit.engine

import androidx.annotation.StringRes
import fr.floriant4.compressit.R

/** Résolution maximale de sortie, exprimée par le petit côté (portrait ou paysage). Jamais d'agrandissement. */
enum class MaxResolution(val shortSide: Int, val label: String) {
    P1080(1080, "1080p"),
    P720(720, "720p"),
    P480(480, "480p"),
    P360(360, "360p"),
}

/**
 * Préréglages de compression : codec et niveau de qualité. La résolution est choisie à part
 * ([MaxResolution]) ; chaque préréglage propose une résolution par défaut.
 *
 * Valeurs provisoires issues des premières mesures sur Galaxy S23 (voir compressit-docs/AVANCEMENT.md) ;
 * elles seront ajustées après les mesures de qualité (VMAF).
 *
 * Son en AAC et non en Opus : Opus dans un MP4 est lu avec un décalage son/image par le lecteur
 * du téléphone (constaté sur S23 ; le fichier lui-même est synchronisé).
 */
enum class Preset(
    @param:StringRes val label: Int,
    @param:StringRes val description: Int,
    val defaultResolution: MaxResolution,
) {
    /** AV1 logiciel, bonne qualité. */
    BALANCED(R.string.preset_balanced, R.string.preset_balanced_desc, MaxResolution.P1080),

    /** AV1 logiciel, réduction maximale. */
    SMALLEST(R.string.preset_smallest, R.string.preset_smallest_desc, MaxResolution.P720),

    /** HEVC logiciel (x265) : lisible presque partout. */
    COMPATIBLE(R.string.preset_compatible, R.string.preset_compatible_desc, MaxResolution.P1080),

    /** HEVC matériel : très rapide, moins efficace. */
    FAST(R.string.preset_fast, R.string.preset_fast_desc, MaxResolution.P1080);

    /** Arguments FFmpeg de sortie (après l'entrée), sans le fichier de sortie. */
    fun outputArgs(info: VideoInfo, resolution: MaxResolution): List<String> {
        val args = mutableListOf("-map", "0:v:0", "-map", "0:a:0?", "-map_chapters", "-1")
        val maxShortSide = resolution.shortSide
        when (this) {
            BALANCED -> {
                args += videoFilter(maxShortSide)
                args += listOf("-c:v", "libsvtav1", "-preset", "10", "-crf", "35", "-pix_fmt", "yuv420p")
                args += listOf("-c:a", "aac", "-b:a", "96k")
            }
            SMALLEST -> {
                args += videoFilter(maxShortSide)
                args += listOf("-c:v", "libsvtav1", "-preset", "10", "-crf", "42", "-pix_fmt", "yuv420p")
                args += listOf("-c:a", "aac", "-b:a", "48k", "-ac", "1")
            }
            COMPATIBLE -> {
                args += videoFilter(maxShortSide)
                args += listOf("-c:v", "libx265", "-preset", "fast", "-crf", "28", "-pix_fmt", "yuv420p", "-tag:v", "hvc1")
                args += listOf("-c:a", "aac", "-b:a", "96k")
            }
            FAST -> {
                args += videoFilter(maxShortSide, extra = ",format=nv12")
                args += listOf(
                    "-c:v", "hevc_mediacodec", "-b:v", hardwareBitrate(info, resolution).toString(), "-tag:v", "hvc1",
                )
                args += listOf("-c:a", "aac", "-b:a", "96k")
            }
        }
        args += listOf("-movflags", "+faststart")
        return args
    }

    /**
     * Débit de l'encodeur matériel (pas de mode qualité constante) : environ 45 % du débit vidéo
     * source, plafonné selon la résolution de sortie, pour ne jamais produire un fichier plus gros
     * que l'original (cas observé avec un débit fixe sur une source déjà compressée).
     */
    private fun hardwareBitrate(info: VideoInfo, resolution: MaxResolution): Long {
        val outShort = minOf(info.shortSide, resolution.shortSide)
        val ceiling = when {
            outShort >= 1080 -> 4_000_000L
            outShort >= 720 -> 2_000_000L
            outShort >= 480 -> 1_000_000L
            else -> 600_000L
        }
        val sourceVideo = ((info.bitrate ?: (ceiling * 2)) - AUDIO_ESTIMATE).coerceAtLeast(400_000L)
        return (sourceVideo * 45 / 100).coerceIn(200_000L, ceiling)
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
