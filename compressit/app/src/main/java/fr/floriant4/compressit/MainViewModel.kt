package fr.floriant4.compressit

import android.app.Application
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import fr.floriant4.compressit.engine.JobState
import fr.floriant4.compressit.engine.MaxResolution
import fr.floriant4.compressit.engine.Preset
import fr.floriant4.compressit.engine.VideoInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class UiState(
    val video: VideoInfo? = null,
    val thumbnail: ImageBitmap? = null,
    val loadingVideo: Boolean = false,
    val videoError: String? = null,
    val preset: Preset = Preset.BALANCED,
    val resolution: MaxResolution = Preset.BALANCED.defaultResolution,
    val job: JobState = JobState.Idle,
) {
    val isBusy: Boolean get() = job.isBusy
}

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val manager = (app as CompressItApp).compression
    private val selection = MutableStateFlow(UiState())

    val state: StateFlow<UiState> = combine(selection, manager.state) { sel, job -> sel.copy(job = job) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), selection.value.copy(job = manager.state.value))

    fun onVideoSelected(uri: Uri) {
        if (manager.state.value.isBusy) return
        manager.clearResult()
        selection.update { it.copy(loadingVideo = true, videoError = null) }
        viewModelScope.launch {
            val app = getApplication<Application>()
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    VideoInfo.read(app, uri) to VideoInfo.loadThumbnail(app, uri)?.asImageBitmap()
                }
            }
            selection.update {
                result.fold(
                    onSuccess = { (info, thumb) -> it.copy(video = info, thumbnail = thumb, loadingVideo = false) },
                    onFailure = { e -> it.copy(loadingVideo = false, videoError = "Vidéo illisible : ${e.message}") },
                )
            }
        }
    }

    fun onPresetSelected(preset: Preset) {
        if (manager.state.value.isBusy) return
        manager.clearResult()
        selection.update { it.copy(preset = preset, resolution = preset.defaultResolution) }
    }

    fun onResolutionSelected(resolution: MaxResolution) {
        if (manager.state.value.isBusy) return
        manager.clearResult()
        selection.update { it.copy(resolution = resolution) }
    }

    fun start() {
        val sel = selection.value
        val video = sel.video ?: return
        manager.start(video, sel.preset, sel.resolution)
    }

    fun cancel() = manager.cancel()
}
