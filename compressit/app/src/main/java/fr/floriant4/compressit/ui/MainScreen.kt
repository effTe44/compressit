@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)

package fr.floriant4.compressit.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.graphics.shapes.RoundedPolygon
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.floriant4.compressit.MainViewModel
import fr.floriant4.compressit.R
import fr.floriant4.compressit.UiState
import fr.floriant4.compressit.engine.JobState
import fr.floriant4.compressit.engine.MaxResolution
import fr.floriant4.compressit.engine.Preset
import fr.floriant4.compressit.formatDuration
import java.util.Locale

@Composable
fun MainScreen(vm: MainViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.onVideoSelected(uri)
    }
    val pickVideo = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) }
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

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                subtitle = { Text(stringResource(R.string.tagline)) },
                scrollBehavior = scrollBehavior,
            )
        },
        bottomBar = {
            ActionBar(
                busy = state.isBusy,
                canCompress = state.video != null,
                onCompress = onCompress,
                onCancel = vm::cancel,
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            VideoSection(state, onPick = pickVideo)
            JobSection(state.job)
            Section(stringResource(R.string.section_preset)) {
                PresetGrid(state.preset, enabled = !state.isBusy, onSelect = vm::onPresetSelected)
            }
            Section(stringResource(R.string.section_resolution)) {
                ResolutionGroup(state.resolution, enabled = !state.isBusy, onSelect = vm::onResolutionSelected)
                val source = state.video?.shortSide
                if (source != null && source <= state.resolution.shortSide) {
                    Text(
                        stringResource(R.string.resolution_kept, source),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.size(8.dp))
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
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, style = MaterialTheme.typography.titleMediumEmphasized)
        content()
    }
}

// ---------------------------------------------------------------------------------------------
// Vidéo source
// ---------------------------------------------------------------------------------------------

@Composable
private fun VideoSection(state: UiState, onPick: () -> Unit) {
    val video = state.video
    if (video == null && !state.loadingVideo) {
        EmptyVideoCard(enabled = !state.isBusy, onPick = onPick, error = state.videoError)
        return
    }
    Card(
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .padding(8.dp)
                .clip(MaterialTheme.shapes.large)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
            contentAlignment = Alignment.Center,
        ) {
            state.thumbnail?.let {
                Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            if (state.loadingVideo) LoadingIndicator()
            if (video != null) {
                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.6f),
                    contentColor = Color.White,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(10.dp),
                ) {
                    Text(
                        formatDuration(video.durationMs),
                        style = MaterialTheme.typography.labelLargeEmphasized,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
        }
        if (video != null) {
            val context = LocalContext.current
            Row(
                modifier = Modifier.padding(start = 20.dp, end = 8.dp, bottom = 12.dp, top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        video.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        listOfNotNull(
                            Formatter.formatFileSize(context, video.sizeBytes),
                            "${video.width}×${video.height}",
                            video.bitrate?.let { String.format(Locale.FRANCE, "%.1f Mb/s", it / 1e6) },
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = onPick, enabled = !state.isBusy, shapes = ButtonDefaults.shapes()) {
                    Text(stringResource(R.string.action_change))
                }
            }
        }
        // Échec de lecture d'une nouvelle vidéo : la précédente reste sélectionnée, on signale l'erreur.
        state.videoError?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 16.dp),
            )
        }
    }
}

@Composable
private fun EmptyVideoCard(enabled: Boolean, onPick: () -> Unit, error: String?) {
    Card(
        onClick = onPick,
        enabled = enabled,
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ShapedIcon(
                polygon = MaterialShapes.Cookie9Sided,
                icon = AppIcons.Movie,
                container = MaterialTheme.colorScheme.primaryContainer,
                content = MaterialTheme.colorScheme.onPrimaryContainer,
                size = 112.dp,
                iconSize = 48.dp,
            )
            Text(stringResource(R.string.empty_title), style = MaterialTheme.typography.headlineSmallEmphasized)
            Text(
                stringResource(R.string.empty_text),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            error?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            FilledTonalButton(onClick = onPick, enabled = enabled, shapes = ButtonDefaults.shapes()) {
                Text(stringResource(R.string.action_browse))
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Préréglages et résolution
// ---------------------------------------------------------------------------------------------

private val Preset.polygon: RoundedPolygon
    get() = when (this) {
        Preset.BALANCED -> MaterialShapes.Clover4Leaf
        Preset.SMALLEST -> MaterialShapes.Cookie9Sided
        Preset.COMPATIBLE -> MaterialShapes.Pentagon
        Preset.FAST -> MaterialShapes.SoftBurst
    }

private val Preset.icon: ImageVector
    get() = when (this) {
        Preset.BALANCED -> AppIcons.Balance
        Preset.SMALLEST -> AppIcons.Compress
        Preset.COMPATIBLE -> AppIcons.Devices
        Preset.FAST -> AppIcons.Bolt
    }

@Composable
private fun PresetGrid(selected: Preset, enabled: Boolean, onSelect: (Preset) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Preset.entries.chunked(2).forEach { row ->
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { preset ->
                    PresetCard(
                        preset = preset,
                        selected = preset == selected,
                        enabled = enabled,
                        onClick = { onSelect(preset) },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                }
            }
        }
    }
}

@Composable
private fun PresetCard(
    preset: Preset,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    val container by animateColorAsState(
        if (selected) scheme.primaryContainer else scheme.surfaceContainerHigh, motion.defaultEffectsSpec(), label = "container",
    )
    val shapeColor by animateColorAsState(
        if (selected) scheme.primary else scheme.secondaryContainer, motion.defaultEffectsSpec(), label = "shape",
    )
    val iconColor by animateColorAsState(
        if (selected) scheme.onPrimary else scheme.onSecondaryContainer, motion.defaultEffectsSpec(), label = "icon",
    )
    // La carte sélectionnée s'arrondit davantage et sa forme pivote (animation « ressort »).
    val corner by animateDpAsState(if (selected) 32.dp else 16.dp, motion.defaultSpatialSpec(), label = "corner")
    val rotation by animateFloatAsState(if (selected) 45f else 0f, motion.defaultSpatialSpec(), label = "rotation")

    Card(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(corner),
        colors = CardDefaults.cardColors(containerColor = container, disabledContainerColor = container.copy(alpha = 0.6f)),
        modifier = modifier.semantics { role = Role.RadioButton },
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ShapedIcon(preset.polygon, preset.icon, shapeColor, iconColor, size = 44.dp, iconSize = 22.dp, rotation = rotation)
            Column {
                Text(
                    stringResource(preset.label),
                    style = if (selected) MaterialTheme.typography.titleMediumEmphasized else MaterialTheme.typography.titleMedium,
                )
                Text(
                    stringResource(preset.description),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** Icône posée sur une forme Material 3 Expressive ; seule la forme pivote, l'icône reste droite. */
@Composable
private fun ShapedIcon(
    polygon: RoundedPolygon,
    icon: ImageVector,
    container: Color,
    content: Color,
    size: Dp,
    iconSize: Dp,
    rotation: Float = 0f,
) {
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .fillMaxSize()
                .rotate(rotation)
                .clip(polygon.toShape())
                .background(container),
        )
        Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(iconSize))
    }
}

/** Groupe de boutons connectés (Material 3 Expressive) pour la résolution maximale. */
@Composable
private fun ResolutionGroup(selected: MaxResolution, enabled: Boolean, onSelect: (MaxResolution) -> Unit) {
    val options = MaxResolution.entries
    Row(horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
        options.forEachIndexed { index, res ->
            ToggleButton(
                checked = res == selected,
                onCheckedChange = { onSelect(res) },
                enabled = enabled,
                shapes = when (index) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                modifier = Modifier
                    .weight(1f)
                    .semantics { role = Role.RadioButton },
            ) {
                Text(res.label, maxLines = 1)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Compression : avancement, résultat, erreur
// ---------------------------------------------------------------------------------------------

@Composable
private fun JobSection(job: JobState) {
    val motion = MaterialTheme.motionScheme
    AnimatedContent(
        targetState = job,
        contentKey = { it::class },
        transitionSpec = {
            (fadeIn(motion.defaultEffectsSpec()) + scaleIn(motion.defaultSpatialSpec(), initialScale = 0.92f))
                .togetherWith(fadeOut(motion.fastEffectsSpec()))
        },
        label = "job",
    ) { state ->
        when (state) {
            JobState.Idle -> Box(Modifier.fillMaxWidth())
            is JobState.Running -> RunningCard(state)
            is JobState.Saving -> SavingCard()
            is JobState.Done -> DoneCard(state)
            is JobState.Failed -> FailedCard(state)
        }
    }
}

@Composable
private fun RunningCard(job: JobState.Running) {
    val context = LocalContext.current
    Card(
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                val fraction = job.fraction
                if (fraction != null) {
                    CircularWavyProgressIndicator(progress = { fraction }, modifier = Modifier.size(176.dp))
                } else {
                    CircularWavyProgressIndicator(modifier = Modifier.size(176.dp))
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        fraction?.let { "${(it * 100).toInt()} %" } ?: "…",
                        style = MaterialTheme.typography.displaySmallEmphasized,
                    )
                    job.speed?.let {
                        Text(
                            String.format(Locale.FRANCE, "%.1f×", it),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                job.remainingMs?.let { InfoPill(stringResource(R.string.remaining, formatDuration(it))) }
                InfoPill(stringResource(R.string.elapsed, formatDuration(job.elapsedMs)))
                InfoPill(Formatter.formatFileSize(context, job.outputBytes))
            }
        }
    }
}

@Composable
private fun InfoPill(text: String) {
    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer) {
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun SavingCard() {
    Card(
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            ContainedLoadingIndicator()
            Spacer(Modifier.size(16.dp))
            Text(stringResource(R.string.saving), style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
private fun DoneCard(job: JobState.Done) {
    val context = LocalContext.current
    Card(
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                String.format(Locale.FRANCE, "%+.0f %%", -job.gainPercent),
                style = MaterialTheme.typography.displayMediumEmphasized,
            )
            Text(
                "${Formatter.formatFileSize(context, job.sourceBytes)} → ${Formatter.formatFileSize(context, job.outputBytes)}",
                style = MaterialTheme.typography.titleLarge,
            )
            Text(stringResource(R.string.done_in, formatDuration(job.elapsedMs)), style = MaterialTheme.typography.bodyMedium)
            if (job.gainPercent < 0) {
                Text(stringResource(R.string.bigger_warning), style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.size(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { open(context, job.outputUri) }, shapes = ButtonDefaults.shapes()) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                    Spacer(Modifier.size(ButtonDefaults.IconSpacing))
                    Text(stringResource(R.string.action_open))
                }
                FilledTonalButton(onClick = { share(context, job.outputUri) }, shapes = ButtonDefaults.shapes()) {
                    Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                    Spacer(Modifier.size(ButtonDefaults.IconSpacing))
                    Text(stringResource(R.string.action_share))
                }
            }
        }
    }
}

@Composable
private fun FailedCard(job: JobState.Failed) {
    Card(
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Warning, contentDescription = null)
                Spacer(Modifier.size(8.dp))
                Text(job.message, style = MaterialTheme.typography.titleSmall)
            }
            job.log?.let {
                Text(it, fontFamily = FontFamily.Monospace, fontSize = 10.sp, lineHeight = 12.sp)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Barre d'action principale
// ---------------------------------------------------------------------------------------------

@Composable
private fun ActionBar(busy: Boolean, canCompress: Boolean, onCompress: () -> Unit, onCancel: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Box(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            val height = ButtonDefaults.MediumContainerHeight
            val modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = height)
            if (busy) {
                FilledTonalButton(
                    onClick = onCancel,
                    shapes = ButtonDefaults.shapesFor(height),
                    contentPadding = ButtonDefaults.contentPaddingFor(height),
                    modifier = modifier,
                ) {
                    Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(ButtonDefaults.iconSizeFor(height)))
                    Spacer(Modifier.size(ButtonDefaults.iconSpacingFor(height)))
                    Text(stringResource(R.string.action_cancel), style = ButtonDefaults.textStyleFor(height))
                }
            } else {
                Button(
                    onClick = onCompress,
                    enabled = canCompress,
                    shapes = ButtonDefaults.shapesFor(height),
                    contentPadding = ButtonDefaults.contentPaddingFor(height),
                    modifier = modifier,
                ) {
                    Icon(AppIcons.Compress, contentDescription = null, modifier = Modifier.size(ButtonDefaults.iconSizeFor(height)))
                    Spacer(Modifier.size(ButtonDefaults.iconSpacingFor(height)))
                    Text(stringResource(R.string.action_compress), style = ButtonDefaults.textStyleFor(height))
                }
            }
        }
    }
}

private fun open(context: Context, uri: Uri) {
    val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/mp4")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(intent, null))
}

private fun share(context: Context, uri: Uri) {
    val intent = Intent(Intent.ACTION_SEND).setType("video/mp4")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(intent, null))
}
