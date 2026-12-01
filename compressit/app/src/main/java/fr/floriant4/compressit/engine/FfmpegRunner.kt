package fr.floriant4.compressit.engine

import android.content.Context
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import kotlin.concurrent.thread
import kotlin.coroutines.resume

/** Avancement brut lu sur la sortie `-progress` de FFmpeg. */
data class FfmpegProgress(
    val outTimeUs: Long,
    val totalSizeBytes: Long,
    val speed: Float?,
)

class FfmpegException(message: String, val exitCode: Int, val logTail: String) : Exception(message)

/**
 * Exécute l'exécutable FFmpeg embarqué (`libffmpeg.so`, extrait dans nativeLibraryDir)
 * dans un processus séparé. Une annulation de la coroutine tue le processus.
 */
class FfmpegRunner(context: Context) {

    private val executable = File(context.applicationInfo.nativeLibraryDir, "libffmpeg.so")

    /** Arguments passés à FFmpeg pour lire le n-ième descripteur hérité (`-fd N -i fd:`). */
    fun inputFdArgs(index: Int = 0): List<String> =
        listOf("-fd", (NativeProcess.FIRST_CHILD_FD + index).toString(), "-i", "fd:")

    /**
     * Lance FFmpeg avec [args] (sans le nom de l'exécutable). Les [inputFds] sont transmis
     * à l'enfant (voir [inputFdArgs]). Retourne normalement si FFmpeg se termine avec le code 0,
     * sinon lève [FfmpegException].
     */
    suspend fun run(
        args: List<String>,
        inputFds: List<ParcelFileDescriptor>,
        onProgress: (FfmpegProgress) -> Unit,
    ) = coroutineScope {
        check(executable.canExecute()) { "FFmpeg introuvable : $executable" }
        val fullArgs = listOf("-hide_banner", "-nostdin", "-nostats", "-progress", "pipe:1") + args
        val (pid, stdoutFd, stderrFd) = NativeProcess.spawn(
            executable.absolutePath,
            fullArgs.toTypedArray(),
            inputFds.map { it.fd }.toIntArray(),
        )

        val log = ArrayDeque<String>()
        launch(Dispatchers.IO) {
            ParcelFileDescriptor.AutoCloseInputStream(ParcelFileDescriptor.adoptFd(stderrFd))
                .bufferedReader().useLines { lines ->
                    lines.forEach { line ->
                        synchronized(log) {
                            log.addLast(line)
                            if (log.size > LOG_LINES) log.removeFirst()
                        }
                    }
                }
        }
        launch(Dispatchers.IO) {
            var outTimeUs = 0L
            var totalSize = 0L
            var speed: Float? = null
            ParcelFileDescriptor.AutoCloseInputStream(ParcelFileDescriptor.adoptFd(stdoutFd))
                .bufferedReader().useLines { lines ->
                    lines.forEach { line ->
                        val key = line.substringBefore('=')
                        val value = line.substringAfter('=').trim()
                        when (key) {
                            "out_time_us" -> value.toLongOrNull()?.let { outTimeUs = it }
                            "total_size" -> value.toLongOrNull()?.let { totalSize = it }
                            "speed" -> speed = value.removeSuffix("x").toFloatOrNull()
                            "progress" -> onProgress(FfmpegProgress(outTimeUs, totalSize, speed))
                        }
                    }
                }
        }

        val exitCode = waitForExit(pid)
        if (exitCode != 0) {
            val tail = synchronized(log) { log.joinToString("\n") }
            throw FfmpegException("FFmpeg a échoué (code $exitCode)", exitCode, tail)
        }
    }

    /**
     * Attend la fin du processus sur un thread dédié (waitpid n'est pas interruptible) ;
     * si la coroutine est annulée, le processus est tué et le thread le récupère quand même.
     */
    private suspend fun waitForExit(pid: Int): Int = suspendCancellableCoroutine { cont ->
        thread(name = "ffmpeg-wait-$pid", isDaemon = true) {
            val code = NativeProcess.waitFor(pid)
            if (cont.isActive) cont.resume(code)
        }
        cont.invokeOnCancellation { NativeProcess.signal(pid, NativeProcess.SIGKILL) }
    }

    private companion object {
        const val LOG_LINES = 40
    }
}
