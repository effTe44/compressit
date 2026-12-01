package fr.floriant4.compressit.engine

import android.app.Application
import android.net.Uri
import android.os.SystemClock
import androidx.annotation.MainThread
import fr.floriant4.compressit.CompressionService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** État de la compression en cours (une seule à la fois). */
sealed interface JobState {
    data object Idle : JobState

    data class Running(
        val sourceName: String,
        /** 0..1, ou null tant que la durée n'est pas connue. */
        val fraction: Float?,
        val speed: Float?,
        val outputBytes: Long,
        val elapsedMs: Long,
        val remainingMs: Long?,
    ) : JobState

    data class Saving(val sourceName: String) : JobState

    data class Done(
        val sourceName: String,
        val outputUri: Uri,
        val sourceBytes: Long,
        val outputBytes: Long,
        val elapsedMs: Long,
    ) : JobState {
        val gainPercent: Double
            get() = if (sourceBytes > 0) 100.0 * (1 - outputBytes.toDouble() / sourceBytes) else 0.0
    }

    data class Failed(val message: String, val log: String?) : JobState

    val isBusy: Boolean get() = this is Running || this is Saving
}

/**
 * Exécute les compressions à l'échelle de l'application (indépendamment de l'écran) et
 * démarre [CompressionService] pour rester actif en arrière-plan, écran éteint.
 */
class CompressionManager(private val app: Application) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val runner = FfmpegRunner(app)
    private var job: Job? = null

    private val _state = MutableStateFlow<JobState>(JobState.Idle)
    val state: StateFlow<JobState> = _state.asStateFlow()

    @MainThread
    fun start(video: VideoInfo, preset: Preset, resolution: MaxResolution) {
        if (_state.value.isBusy) return
        val tmp = File(app.cacheDir, "compress-output.mp4")
        val started = SystemClock.elapsedRealtime()
        _state.value = JobState.Running(video.displayName, 0f, null, 0, 0, null)

        job = scope.launch {
            try {
                tmp.delete()
                withContext(Dispatchers.IO) {
                    val pfd = app.contentResolver.openFileDescriptor(video.uri, "r")
                        ?: error("Impossible d'ouvrir la vidéo")
                    pfd.use {
                        val args = runner.inputFdArgs(0) + preset.outputArgs(video, resolution) + listOf("-y", tmp.absolutePath)
                        runner.run(args, listOf(it)) { p ->
                            val elapsed = SystemClock.elapsedRealtime() - started
                            val fraction = if (video.durationMs > 0) {
                                (p.outTimeUs / 1000f / video.durationMs).coerceIn(0f, 1f)
                            } else null
                            val remaining = fraction?.takeIf { f -> f > 0.02f }
                                ?.let { f -> (elapsed * (1 - f) / f).toLong() }
                            _state.value = JobState.Running(
                                video.displayName, fraction, p.speed, p.totalSizeBytes, elapsed, remaining,
                            )
                        }
                    }
                }
                _state.value = JobState.Saving(video.displayName)
                val outBytes = tmp.length()
                val uri = withContext(Dispatchers.IO) {
                    MediaStoreSaver.save(app, tmp, MediaStoreSaver.outputName(video.displayName))
                }
                _state.value = JobState.Done(
                    video.displayName, uri, video.sizeBytes, outBytes, SystemClock.elapsedRealtime() - started,
                )
            } catch (e: CancellationException) {
                _state.value = JobState.Idle
                throw e
            } catch (e: FfmpegException) {
                _state.value = JobState.Failed(e.message ?: "Erreur FFmpeg", e.logTail)
            } catch (e: Exception) {
                _state.value = JobState.Failed(e.message ?: e.toString(), null)
            } finally {
                tmp.delete()
            }
        }
        CompressionService.start(app)
    }

    fun cancel() {
        job?.cancel()
    }

    /** Efface le résultat affiché (si aucune compression n'est en cours). */
    fun clearResult() {
        if (!_state.value.isBusy) _state.value = JobState.Idle
    }
}
