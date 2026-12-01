package fr.floriant4.compressit

import android.app.Application
import android.net.Uri
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import fr.floriant4.compressit.engine.FfmpegException
import fr.floriant4.compressit.engine.FfmpegRunner
import fr.floriant4.compressit.engine.MediaStoreSaver
import fr.floriant4.compressit.engine.Preset
import fr.floriant4.compressit.engine.VideoInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

sealed interface JobState {
    data object Idle : JobState

    data class Running(
        /** 0..1, ou null tant que la durée n'est pas connue. */
        val fraction: Float?,
        val speed: Float?,
        val outputBytes: Long,
        val elapsedMs: Long,
        val remainingMs: Long?,
    ) : JobState

    data object Saving : JobState

    data class Done(
        val outputUri: Uri,
        val sourceBytes: Long,
        val outputBytes: Long,
        val elapsedMs: Long,
    ) : JobState

    data class Failed(val message: String, val log: String?) : JobState
}

data class UiState(
    val video: VideoInfo? = null,
    val loadingVideo: Boolean = false,
    val preset: Preset = Preset.BALANCED,
    val job: JobState = JobState.Idle,
) {
    val isBusy: Boolean get() = job is JobState.Running || job is JobState.Saving
}

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private val runner = FfmpegRunner(app)
    private var job: Job? = null

    fun onVideoSelected(uri: Uri) {
        if (_state.value.isBusy) return
        _state.update { it.copy(loadingVideo = true, job = JobState.Idle) }
        viewModelScope.launch {
            val result = runCatching { withContext(Dispatchers.IO) { VideoInfo.read(getApplication(), uri) } }
            _state.update {
                result.fold(
                    onSuccess = { info -> it.copy(video = info, loadingVideo = false) },
                    onFailure = { e ->
                        it.copy(loadingVideo = false, job = JobState.Failed("Vidéo illisible : ${e.message}", null))
                    },
                )
            }
        }
    }

    fun onPresetSelected(preset: Preset) {
        if (!_state.value.isBusy) _state.update { it.copy(preset = preset, job = JobState.Idle) }
    }

    fun start() {
        val video = _state.value.video ?: return
        if (_state.value.isBusy) return
        val preset = _state.value.preset
        val app = getApplication<Application>()
        val tmp = File(app.cacheDir, "compress-output.mp4")
        val started = SystemClock.elapsedRealtime()
        _state.update { it.copy(job = JobState.Running(0f, null, 0, 0, null)) }

        job = viewModelScope.launch {
            try {
                tmp.delete()
                withContext(Dispatchers.IO) {
                    app.contentResolver.openFileDescriptor(video.uri, "r")!!.use { pfd ->
                        val args = runner.inputFdArgs(0) + preset.outputArgs(video) + listOf("-y", tmp.absolutePath)
                        runner.run(args, listOf(pfd)) { p ->
                            val elapsed = SystemClock.elapsedRealtime() - started
                            val fraction = if (video.durationMs > 0) {
                                (p.outTimeUs / 1000f / video.durationMs).coerceIn(0f, 1f)
                            } else null
                            val remaining = fraction?.takeIf { it > 0.02f }?.let { (elapsed * (1 - it) / it).toLong() }
                            _state.update {
                                it.copy(job = JobState.Running(fraction, p.speed, p.totalSizeBytes, elapsed, remaining))
                            }
                        }
                    }
                }
                _state.update { it.copy(job = JobState.Saving) }
                val outBytes = tmp.length()
                val uri = withContext(Dispatchers.IO) {
                    MediaStoreSaver.save(app, tmp, MediaStoreSaver.outputName(video.displayName))
                }
                _state.update {
                    it.copy(job = JobState.Done(uri, video.sizeBytes, outBytes, SystemClock.elapsedRealtime() - started))
                }
            } catch (e: CancellationException) {
                _state.update { it.copy(job = JobState.Idle) }
                throw e
            } catch (e: FfmpegException) {
                _state.update { it.copy(job = JobState.Failed(e.message ?: "Erreur FFmpeg", e.logTail)) }
            } catch (e: Exception) {
                _state.update { it.copy(job = JobState.Failed(e.message ?: e.toString(), null)) }
            } finally {
                tmp.delete()
            }
        }
    }

    fun cancel() {
        job?.cancel()
    }
}
