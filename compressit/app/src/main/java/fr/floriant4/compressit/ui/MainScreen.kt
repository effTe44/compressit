package fr.floriant4.compressit.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.floriant4.compressit.MainViewModel
import fr.floriant4.compressit.R
import fr.floriant4.compressit.UiState
import fr.floriant4.compressit.engine.JobState
import fr.floriant4.compressit.formatDuration
import fr.floriant4.compressit.engine.MaxResolution
import fr.floriant4.compressit.engine.Preset
import fr.floriant4.compressit.engine.VideoInfo
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(vm: MainViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.onVideoSelected(uri)
    }
    // Permission de notification (Android 13+) : demandée au premier lancement d'une compression.
    // La compression démarre quelle que soit la réponse ; seule la notification serait masquée.
    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { vm.start() }
    val onCompress = {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) vm.start() else notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    // Écran maintenu allumé tant que l'app est visible pendant une compression (plus rapide) ;
    // en arrière-plan ou écran éteint, CompressionService (wake lock) prend le relais.
    KeepScreenOn(state.isBusy)

    Scaffold(topBar = { TopAppBar(title = { Text(stringResource(R.string.app_name)) }) }) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            VideoCard(state, onPick = {
                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
            })
            PresetSelector(state.preset, enabled = !state.isBusy, onSelect = vm::onPresetSelected)
            ResolutionSelector(
                selected = state.resolution,
                sourceShortSide = state.video?.shortSide,
                enabled = !state.isBusy,
                onSelect = vm::onResolutionSelected,
            )
            Button(
                onClick = onCompress,
                enabled = state.video != null && !state.isBusy,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.action_compress)) }
            JobSection(state.job, onCancel = vm::cancel)
        }
    }
}

@Composable
private fun KeepScreenOn(enabled: Boolean) {
    val view = LocalView.current
    DisposableEffect(enabled) {
        view.keepScreenOn = enabled
        onDispose { view.keepScreenOn = false }
    }
}

@Composable
private fun VideoCard(state: UiState, onPick: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.section_video), style = MaterialTheme.typography.titleMedium)
            val video = state.video
            when {
                state.loadingVideo -> CircularProgressIndicator(Modifier.padding(4.dp))
                video == null -> Text(
                    stringResource(R.string.no_video),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                else -> VideoSummary(video)
            }
            state.videoError?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            OutlinedButton(onClick = onPick, enabled = !state.isBusy) {
                Text(stringResource(if (video == null) R.string.action_pick else R.string.action_change))
            }
        }
    }
}

@Composable
private fun VideoSummary(video: VideoInfo) {
    val context = LocalContext.current
    Text(video.displayName, style = MaterialTheme.typography.bodyLarge)
    Text(
        listOf(
            Formatter.formatFileSize(context, video.sizeBytes),
            formatDuration(video.durationMs),
            "${video.width}×${video.height}",
            video.bitrate?.let { String.format(Locale.FRANCE, "%.1f Mb/s", it / 1e6) },
        ).filterNotNull().joinToString(" · "),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun PresetSelector(selected: Preset, enabled: Boolean, onSelect: (Preset) -> Unit) {
    Column(Modifier.selectableGroup()) {
        Text(stringResource(R.string.section_preset), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.padding(top = 4.dp))
        Preset.entries.forEach { preset ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectable(
                        selected = preset == selected,
                        enabled = enabled,
                        role = Role.RadioButton,
                        onClick = { onSelect(preset) },
                    )
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = preset == selected, onClick = null, enabled = enabled)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(stringResource(preset.label), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        stringResource(preset.description),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun ResolutionSelector(
    selected: MaxResolution,
    sourceShortSide: Int?,
    enabled: Boolean,
    onSelect: (MaxResolution) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.section_resolution), style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MaxResolution.entries.forEach { res ->
                FilterChip(
                    selected = res == selected,
                    onClick = { onSelect(res) },
                    enabled = enabled,
                    label = { Text(res.label) },
                )
            }
        }
        // La vidéo n'est jamais agrandie : le signaler si la source est déjà plus petite.
        if (sourceShortSide != null && sourceShortSide <= selected.shortSide) {
            Text(
                stringResource(R.string.resolution_kept, sourceShortSide),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun JobSection(job: JobState, onCancel: () -> Unit) {
    val context = LocalContext.current
    when (job) {
        JobState.Idle -> Unit

        is JobState.Running -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (job.fraction != null) {
                LinearProgressIndicator(progress = { job.fraction }, modifier = Modifier.fillMaxWidth())
            } else {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            Text(
                listOfNotNull(
                    job.fraction?.let { "${(it * 100).toInt()} %" },
                    job.speed?.let { String.format(Locale.FRANCE, "%.1f×", it) },
                    stringResource(R.string.elapsed, formatDuration(job.elapsedMs)),
                    job.remainingMs?.let { stringResource(R.string.remaining, formatDuration(it)) },
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                stringResource(R.string.current_size, Formatter.formatFileSize(context, job.outputBytes)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel)) }
        }

        is JobState.Saving -> Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.padding(end = 12.dp))
            Text(stringResource(R.string.saving))
        }

        is JobState.Done -> Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val gain = job.gainPercent
                Text(
                    "${Formatter.formatFileSize(context, job.sourceBytes)} → " +
                        "${Formatter.formatFileSize(context, job.outputBytes)} " +
                        String.format(Locale.FRANCE, "(%+.0f %%)", -gain),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    stringResource(R.string.done_in, formatDuration(job.elapsedMs)),
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (gain < 0) {
                    Text(stringResource(R.string.bigger_warning), style = MaterialTheme.typography.bodySmall)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { open(context, job.outputUri) }) { Text(stringResource(R.string.action_open)) }
                    OutlinedButton(onClick = { share(context, job.outputUri) }) {
                        Text(stringResource(R.string.action_share))
                    }
                }
            }
        }

        is JobState.Failed -> Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(job.message, style = MaterialTheme.typography.titleSmall)
                job.log?.let {
                    Text(it, fontFamily = FontFamily.Monospace, fontSize = 10.sp, lineHeight = 12.sp)
                }
            }
        }
    }
}

private fun open(context: android.content.Context, uri: Uri) {
    val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/mp4")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(intent, null))
}

private fun share(context: android.content.Context, uri: Uri) {
    val intent = Intent(Intent.ACTION_SEND).setType("video/mp4")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(intent, null))
}
