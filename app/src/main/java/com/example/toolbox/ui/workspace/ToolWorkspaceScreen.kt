package com.example.toolbox.ui.workspace

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.toolbox.core.util.FormatUtils
import com.example.toolbox.domain.model.AspectRatio
import com.example.toolbox.domain.model.AudioFormat
import com.example.toolbox.domain.model.AudioMode
import com.example.toolbox.domain.model.BlurStyle
import com.example.toolbox.domain.model.Container
import com.example.toolbox.domain.model.ProcessingSpec
import com.example.toolbox.domain.model.QualityPreset
import com.example.toolbox.domain.model.SplitMode
import com.example.toolbox.domain.model.SubtitleMode
import com.example.toolbox.domain.model.SubtitleStyle
import com.example.toolbox.domain.model.VideoCodec
import com.example.toolbox.domain.model.VideoInfo
import com.example.toolbox.domain.model.describe
import com.example.toolbox.ui.components.SectionHeader
import com.example.toolbox.ui.components.StatChip
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolWorkspaceScreen(
    toolId: String,
    onBack: () -> Unit,
    onJobQueued: () -> Unit,
    viewModel: WorkspaceViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHost = remember { SnackbarHostState() }

    LaunchedEffect(state.error) {
        state.error?.let {
            snackbarHost.showSnackbar(it)
            viewModel.clearError()
        }
    }

    val pickMultiple = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(MAX_INPUTS),
    ) { uris -> viewModel.addUris(uris) }
    val pickSingle = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri -> uri?.let { viewModel.addUris(listOf(it)) } }

    val mediaType = if (state.tool.acceptsPhotos) {
        ActivityResultContracts.PickVisualMedia.ImageOnly
    } else {
        ActivityResultContracts.PickVisualMedia.VideoOnly
    }

    val openMediaPicker = {
        if (state.tool.multiInput) {
            pickMultiple.launch(PickVisualMediaRequest(mediaType))
        } else {
            pickSingle.launch(PickVisualMediaRequest(mediaType))
        }
    }

    val pickMusic = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) viewModel.updateSpec { (it as ProcessingSpec.Audio).copy(musicUri = uri) } }

    val pickSubtitle = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) viewModel.updateSpec { (it as ProcessingSpec.Subtitles).copy(subtitleUri = uri) } }

    val pickWatermark = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) viewModel.updateSpec { (it as ProcessingSpec.ImageWatermark).copy(imageUri = uri) } }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(state.tool.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
            )
        },
        snackbarHost = { SnackbarHost(snackbarHost) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = state.tool.description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            InputSection(
                state = state,
                onAdd = openMediaPicker,
                onRemove = viewModel::removeInput,
            )

            SectionCard(title = "Settings") {
                SpecEditor(
                    spec = state.spec,
                    durationMs = state.primary?.durationMs ?: 0L,
                    onChange = { viewModel.updateSpec(it) },
                    onPickMusic = { pickMusic.launch(arrayOf("audio/*")) },
                    onPickSubtitle = { pickSubtitle.launch(arrayOf("application/x-subrip", "text/vtt", "text/plain", "*/*")) },
                    onPickWatermark = { pickWatermark.launch(arrayOf("image/*")) },
                )
            }

            EstimateCard(state)

            Button(
                onClick = { viewModel.start(onJobQueued) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                enabled = state.inputs.isNotEmpty() && !state.busy,
            ) {
                Text(if (state.tool.multiInput && state.inputs.size > 1) {
                    "Add ${state.inputs.size} jobs to the queue"
                } else {
                    "Add to queue"
                })
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun InputSection(
    state: WorkspaceUiState,
    onAdd: () -> Unit,
    onRemove: (Int) -> Unit,
) {
    SectionCard(title = if (state.tool.multiInput) "Files" else "Video") {
        if (state.inputs.isEmpty()) {
            Text(
                text = if (state.tool.acceptsPhotos) {
                    "Pick photos to turn into a slideshow."
                } else {
                    "Pick a video to start."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        state.inputs.forEachIndexed { index, info ->
            InputRow(
                info = info,
                index = index,
                showOrder = state.tool.multiInput,
                onRemove = { onRemove(index) },
            )
        }
        state.primary?.let { primary ->
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item { StatChip(label = FormatUtils.formatBytes(primary.sizeBytes)) }
                if (primary.durationMs > 0) {
                    item { StatChip(label = FormatUtils.formatDuration(primary.durationMs)) }
                }
                if (primary.width > 0) {
                    item { StatChip(label = primary.displaySize) }
                }
                if (primary.frameRate > 0f) {
                    item { StatChip(label = "${FormatUtils.formatFps(primary.frameRate)} fps") }
                }
            }
        }
        if (state.canAddMore) {
            OutlinedButton(onClick = onAdd, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(6.dp))
                Text(
                    when {
                        !state.tool.multiInput -> "Choose video"
                        state.tool.acceptsPhotos -> "Add photos"
                        else -> "Add videos"
                    },
                )
            }
        }
    }
}

@Composable
private fun InputRow(
    info: VideoInfo,
    index: Int,
    showOrder: Boolean,
    onRemove: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = if (showOrder) "${index + 1}" else "•",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(22.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = info.displayName,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = buildString {
                    append(FormatUtils.formatBytes(info.sizeBytes))
                    if (info.durationMs > 0) {
                        append(" · ")
                        append(FormatUtils.formatDuration(info.durationMs))
                    }
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = onRemove) {
            Icon(Icons.Filled.Delete, contentDescription = "Remove file")
        }
    }
}

@Composable
private fun EstimateCard(state: WorkspaceUiState) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Estimated output", style = MaterialTheme.typography.titleSmall)
                Text(
                    text = if (state.estimate.sizeBytes > 0) state.estimate.formatted else "—",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Text(
                text = state.estimate.note,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = state.spec.describe(),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SpecEditor(
    spec: ProcessingSpec,
    durationMs: Long,
    onChange: ((ProcessingSpec) -> ProcessingSpec) -> Unit,
    onPickMusic: () -> Unit,
    onPickSubtitle: () -> Unit,
    onPickWatermark: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        when (spec) {
            is ProcessingSpec.Compress -> CompressEditor(spec, onChange)
            is ProcessingSpec.Convert -> ConvertEditor(spec, onChange)
            is ProcessingSpec.Remux -> RemuxEditor(spec, onChange)
            is ProcessingSpec.VideoToGif -> GifEditor(spec, onChange)
            is ProcessingSpec.GifToVideo -> GifToVideoEditor(spec, onChange)
            is ProcessingSpec.Slideshow -> SlideshowEditor(spec, onChange)
            is ProcessingSpec.Trim -> TrimEditor(spec, durationMs, onChange)
            is ProcessingSpec.Split -> SplitEditor(spec, onChange)
            is ProcessingSpec.Merge -> MergeEditor(spec, onChange)
            is ProcessingSpec.Crop -> CropEditor(spec, onChange)
            is ProcessingSpec.Speed -> SpeedEditor(spec, onChange)
            is ProcessingSpec.FrameRate -> FrameRateEditor(spec, onChange)
            is ProcessingSpec.Audio -> AudioEditor(spec, onChange, onPickMusic)
            is ProcessingSpec.TextOverlay -> TextEditor(spec, onChange)
            is ProcessingSpec.ImageWatermark -> WatermarkEditor(spec, onChange, onPickWatermark)
            is ProcessingSpec.Blur -> BlurEditor(spec, onChange)
            is ProcessingSpec.Subtitles -> SubtitlesEditor(spec, onChange, onPickSubtitle)
        }
    }
}

// ------------------------------------------------------------------ per tool editors

@Composable
private fun CompressEditor(
    spec: ProcessingSpec.Compress,
    onChange: ((ProcessingSpec) -> ProcessingSpec) -> Unit,
) {
    var targetMb by remember(spec.targetBytes) {
        mutableStateOf(((spec.targetBytes ?: (50L * 1024 * 1024)) / (1024 * 1024)).toInt())
    }
    LabeledToggle(
        label = "Target a file size",
        checked = spec.targetBytes != null,
        onCheckedChange = { enabled ->
            onChange {
                (it as ProcessingSpec.Compress).copy(
                    targetBytes = if (enabled) targetMb.toLong() * 1024 * 1024 else null,
                )
            }
        },
    )
    if (spec.targetBytes != null) {
        SliderField(
            label = "Target size",
            valueText = "$targetMb MB",
            value = targetMb.toFloat(),
            range = 5f..500f,
            steps = 49,
            onChange = {
                targetMb = it.roundToInt()
                onChange { s -> (s as ProcessingSpec.Compress).copy(targetBytes = targetMb.toLong() * 1024 * 1024) }
            },
        )
    } else {
        ChoiceChips(
            items = QualityPreset.entries,
            selected = spec.preset,
            label = { it.label },
            onSelect = { preset -> onChange { (it as ProcessingSpec.Compress).copy(preset = preset) } },
        )
        Text(
            text = spec.preset.description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    ChoiceChips(
        items = listOf(Container.MP4, Container.MOV, Container.MKV),
        selected = spec.container,
        label = { it.label },
        onSelect = { container -> onChange { (it as ProcessingSpec.Compress).copy(container = container) } },
    )
}

@Composable
private fun ConvertEditor(
    spec: ProcessingSpec.Convert,
    onChange: ((ProcessingSpec) -> ProcessingSpec) -> Unit,
) {
    FieldLabel("Container")
    ChoiceChips(
        items = listOf(Container.MP4, Container.MOV, Container.WEBM, Container.MKV, Container.AVI),
        selected = spec.container,
        label = { it.label },
        onSelect = { c -> onChange { (it as ProcessingSpec.Convert).copy(container = c) } },
    )
    FieldLabel("Video codec")
    ChoiceChips(
        items = VideoCodec.entries,
        selected = spec.videoCodec,
        label = { it.label },
        onSelect = { c -> onChange { (it as ProcessingSpec.Convert).copy(videoCodec = c) } },
    )
    FieldLabel("Audio codec")
    ChoiceChips(
        items = listOf(
            com.example.toolbox.domain.model.AudioCodec.AAC,
            com.example.toolbox.domain.model.AudioCodec.OPUS,
            com.example.toolbox.domain.model.AudioCodec.MP3,
            com.example.toolbox.domain.model.AudioCodec.COPY,
        ),
        selected = spec.audioCodec,
        label = { it.label },
        onSelect = { c -> onChange { (it as ProcessingSpec.Convert).copy(audioCodec = c) } },
    )
    FieldLabel("Maximum width")
    val widths = listOf<Int?>(null, 1920, 1280, 854)
    ChoiceChips(
        items = widths,
        selected = spec.maxWidth,
        label = { it?.let { w -> "${w}px" } ?: "Original" },
        onSelect = { w -> onChange { (it as ProcessingSpec.Convert).copy(maxWidth = w) } },
    )
    LabeledToggle(
        label = "Remove audio",
        checked = spec.removeAudio,
        onCheckedChange = { checked -> onChange { (it as ProcessingSpec.Convert).copy(removeAudio = checked) } },
    )
}

@Composable
private fun RemuxEditor(
    spec: ProcessingSpec.Remux,
    onChange: ((ProcessingSpec) -> ProcessingSpec) -> Unit,
) {
    FieldLabel("New container")
    ChoiceChips(
        items = listOf(Container.MP4, Container.MOV, Container.MKV),
        selected = spec.container,
        label = { it.label },
        onSelect = { c -> onChange { (it as ProcessingSpec.Remux).copy(container = c) } },
    )
    Text(
        text = "Streams are copied untouched - this is instant and lossless.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun GifEditor(
    spec: ProcessingSpec.VideoToGif,
    onChange: ((ProcessingSpec) -> ProcessingSpec) -> Unit,
) {
    SliderField(
        label = "Frame rate",
        valueText = "${spec.fps} fps",
        value = spec.fps.toFloat(),
        range = 5f..30f,
        steps = 24,
        onChange = { v -> onChange { (it as ProcessingSpec.VideoToGif).copy(fps = v.roundToInt()) } },
    )
    FieldLabel("Width")
    ChoiceChips(
        items = listOf(240, 320, 480, 640),
        selected = spec.width,
        label = { "${it}px" },
        onSelect = { w -> onChange { (it as ProcessingSpec.VideoToGif).copy(width = w) } },
    )
    LabeledToggle(
        label = "Loop forever",
        checked = spec.loop,
        onCheckedChange = { loop -> onChange { (it as ProcessingSpec.VideoToGif).copy(loop = loop) } },
    )
}

@Composable
private fun GifToVideoEditor(
    spec: ProcessingSpec.GifToVideo,
    onChange: ((ProcessingSpec) -> ProcessingSpec) -> Unit,
) {
    SliderField(
        label = "Output frame rate",
        valueText = "${spec.fps} fps",
        value = spec.fps.toFloat(),
        range = 10f..30f,
        steps = 19,
        onChange = { v -> onChange { (it as ProcessingSpec.GifToVideo).copy(fps = v.roundToInt()) } },
    )
    ChoiceChips(
        items = listOf(Container.MP4, Container.WEBM),
        selected = spec.container,
        label = { it.label },
        onSelect = { c -> onChange { (it as ProcessingSpec.GifToVideo).copy(container = c) } },
    )
}

@Composable
private fun SlideshowEditor(
    spec: ProcessingSpec.Slideshow,
    onChange: ((ProcessingSpec) -> ProcessingSpec) -> Unit,
) {
    SliderField(
        label = "Time per photo",
        valueText = String.format(java.util.Locale.US, "%.1f s", spec.frameDurationMs / 1000f),
        value = (spec.frameDurationMs / 1000f).coerceIn(0.5f, 10f),
        range = 0.5f..10f,
        steps = 18,
        onChange = { v -> onChange { (it as ProcessingSpec.Slideshow).copy(frameDurationMs = (v * 1000).toLong()) } },
    )
    FieldLabel("Width")
    ChoiceChips(
        items = listOf(854, 1280, 1920),
        selected = spec.width,
        label = { "${it}px" },
        onSelect = { w -> onChange { (it as ProcessingSpec.Slideshow).copy(width = w) } },
    )
    FieldLabel("Frame rate")
    ChoiceChips(
        items = listOf(24, 30),
        selected = spec.fps,
        label = { "$it fps" },
        onSelect = { f -> onChange { (it as ProcessingSpec.Slideshow).copy(fps = f) } },
    )
    LabeledToggle(
        label = "Export as GIF",
        checked = spec.outputGif,
        onCheckedChange = { gif -> onChange { (it as ProcessingSpec.Slideshow).copy(outputGif = gif) } },
    )
}

@Composable
private fun TrimEditor(
    spec: ProcessingSpec.Trim,
    durationMs: Long,
    onChange: ((ProcessingSpec) -> ProcessingSpec) -> Unit,
) {
    val max = durationMs.coerceAtLeast(1).toFloat()
    SliderField(
        label = "Start",
        valueText = FormatUtils.formatDurationPrecise(spec.startMs),
        value = spec.startMs.toFloat().coerceIn(0f, max),
        range = 0f..max,
        onChange = { v ->
            val start = v.toLong().coerceIn(0, (spec.endMs - 200).coerceAtLeast(0))
            onChange { (it as ProcessingSpec.Trim).copy(startMs = start) }
        },
    )
    SliderField(
        label = "End",
        valueText = FormatUtils.formatDurationPrecise(spec.endMs),
        value = spec.endMs.toFloat().coerceIn(0f, max),
        range = 0f..max,
        onChange = { v ->
            val end = v.toLong().coerceIn(spec.startMs + 200, durationMs.coerceAtLeast(spec.startMs + 200))
            onChange { (it as ProcessingSpec.Trim).copy(endMs = end) }
        },
    )
    Text(
        text = "Keeping ${FormatUtils.formatDurationPrecise(spec.durationMs)}",
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun SplitEditor(
    spec: ProcessingSpec.Split,
    onChange: ((ProcessingSpec) -> ProcessingSpec) -> Unit,
) {
    ChoiceChips(
        items = listOf(SplitMode.EQUAL_PARTS, SplitMode.CUSTOM_TIMESTAMPS),
        selected = spec.mode,
        label = { it.label },
        onSelect = { m -> onChange { (it as ProcessingSpec.Split).copy(mode = m) } },
    )
    if (spec.mode == SplitMode.EQUAL_PARTS) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Parts", style = MaterialTheme.typography.bodyLarge)
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(
                    onClick = { onChange { (it as ProcessingSpec.Split).copy(parts = (spec.parts - 1).coerceAtLeast(2)) } },
                    enabled = spec.parts > 2,
                ) { Text("−") }
                Text(
                    text = "${spec.parts}",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                OutlinedButton(
                    onClick = { onChange { (it as ProcessingSpec.Split).copy(parts = (spec.parts + 1).coerceAtMost(20)) } },
                    enabled = spec.parts < 20,
                ) { Text("+") }
            }
        }
    } else {
        var text by remember(spec.timestampsMs) {
            mutableStateOf(spec.timestampsMs.joinToString(", ") { String.format(java.util.Locale.US, "%.1f", it / 1000.0) })
        }
        OutlinedTextField(
            value = text,
            onValueChange = { value ->
                text = value
                val stamps = value.split(',')
                    .mapNotNull { it.trim().toDoubleOrNull() }
                    .filter { it > 0 }
                    .map { (it * 1000).toLong() }
                    .distinct()
                    .sorted()
                onChange { (it as ProcessingSpec.Split).copy(timestampsMs = stamps) }
            },
            label = { Text("Cut points (seconds, comma separated)") },
            placeholder = { Text("e.g. 10, 25.5, 40") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
        )
    }
}

@Composable
private fun MergeEditor(
    spec: ProcessingSpec.Merge,
    onChange: ((ProcessingSpec) -> ProcessingSpec) -> Unit,
) {
    LabeledToggle(
        label = "Re-encode for maximum compatibility",
        checked = spec.reEncode,
        onCheckedChange = { v -> onChange { (it as ProcessingSpec.Merge).copy(reEncode = v) } },
    )
    Text(
        text = "Clips are joined in the order shown above.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun CropEditor(
    spec: ProcessingSpec.Crop,
    onChange: ((ProcessingSpec) -> ProcessingSpec) -> Unit,
) {
    FieldLabel("Aspect ratio")
    ChoiceChips(
        items = AspectRatio.entries,
        selected = spec.aspect,
        label = { it.label },
        onSelect = { a -> onChange { (it as ProcessingSpec.Crop).copy(aspect = a) } },
    )
    FieldLabel("Rotation")
    ChoiceChips(
        items = listOf(0, 90, 180, 270),
        selected = spec.rotationDegrees,
        label = { "$it°" },
        onSelect = { r -> onChange { (it as ProcessingSpec.Crop).copy(rotationDegrees = r) } },
    )
    LabeledToggle(
        label = "Flip horizontally",
        checked = spec.flipHorizontal,
        onCheckedChange = { v -> onChange { (it as ProcessingSpec.Crop).copy(flipHorizontal = v) } },
    )
    LabeledToggle(
        label = "Flip vertically",
        checked = spec.flipVertical,
        onCheckedChange = { v -> onChange { (it as ProcessingSpec.Crop).copy(flipVertical = v) } },
    )
    FieldLabel("Output width")
    ChoiceChips(
        items = listOf<Int?>(null, 1920, 1280, 854),
        selected = spec.targetWidth,
        label = { it?.let { w -> "${w}px" } ?: "Original" },
        onSelect = { w -> onChange { (it as ProcessingSpec.Crop).copy(targetWidth = w) } },
    )
}

@Composable
private fun SpeedEditor(
    spec: ProcessingSpec.Speed,
    onChange: ((ProcessingSpec) -> ProcessingSpec) -> Unit,
) {
    SliderField(
        label = "Speed",
        valueText = FormatUtils.formatSpeed(spec.speed),
        value = spec.speed.coerceIn(0.25f, 4f),
        range = 0.25f..4f,
        onChange = { v -> onChange { (it as ProcessingSpec.Speed).copy(speed = (v * 100).roundToInt() / 100f) } },
    )
    FieldLabel("Presets")
    ChoiceChips(
        items = listOf(0.25f, 0.5f, 1f, 1.5f, 2f, 4f),
        selected = spec.speed,
        label = { FormatUtils.formatSpeed(it) },
        onSelect = { v -> onChange { (it as ProcessingSpec.Speed).copy(speed = v) } },
    )
    LabeledToggle(
        label = "Reverse playback",
        checked = spec.reverse,
        onCheckedChange = { v -> onChange { (it as ProcessingSpec.Speed).copy(reverse = v) } },
    )
}

@Composable
private fun FrameRateEditor(
    spec: ProcessingSpec.FrameRate,
    onChange: ((ProcessingSpec) -> ProcessingSpec) -> Unit,
) {
    FieldLabel("Frame rate")
    ChoiceChips(
        items = listOf(24, 30, 60),
        selected = spec.fps,
        label = { "$it fps" },
        onSelect = { f -> onChange { (it as ProcessingSpec.FrameRate).copy(fps = f) } },
    )
    SliderField(
        label = "Brightness",
        valueText = String.format(java.util.Locale.US, "%+.2f", spec.brightness),
        value = spec.brightness,
        range = -1f..1f,
        onChange = { v -> onChange { (it as ProcessingSpec.FrameRate).copy(brightness = v) } },
    )
    SliderField(
        label = "Contrast",
        valueText = String.format(java.util.Locale.US, "%.2f", spec.contrast),
        value = spec.contrast,
        range = 0.5f..2f,
        onChange = { v -> onChange { (it as ProcessingSpec.FrameRate).copy(contrast = v) } },
    )
    SliderField(
        label = "Saturation",
        valueText = String.format(java.util.Locale.US, "%.2f", spec.saturation),
        value = spec.saturation,
        range = 0f..2f,
        onChange = { v -> onChange { (it as ProcessingSpec.FrameRate).copy(saturation = v) } },
    )
}

@Composable
private fun AudioEditor(
    spec: ProcessingSpec.Audio,
    onChange: ((ProcessingSpec) -> ProcessingSpec) -> Unit,
    onPickMusic: () -> Unit,
) {
    ChoiceChips(
        items = AudioMode.entries,
        selected = spec.mode,
        label = { it.label },
        onSelect = { m -> onChange { (it as ProcessingSpec.Audio).copy(mode = m) } },
    )
    when (spec.mode) {
        AudioMode.EXTRACT -> {
            FieldLabel("Format")
            ChoiceChips(
                items = AudioFormat.entries,
                selected = spec.format,
                label = { it.label },
                onSelect = { f -> onChange { (it as ProcessingSpec.Audio).copy(format = f) } },
            )
        }

        AudioMode.REPLACE_MUSIC -> {
            PickedFileRow(
                icon = Icons.Outlined.MusicNote,
                name = spec.musicUri?.lastPathSegment ?: "No music selected",
                actionLabel = if (spec.musicUri == null) "Pick music" else "Change",
                onAction = onPickMusic,
            )
            SliderField(
                label = "Music volume",
                valueText = "${(spec.musicVolume * 100).roundToInt()}%",
                value = spec.musicVolume,
                range = 0f..1f,
                onChange = { v -> onChange { (it as ProcessingSpec.Audio).copy(musicVolume = v) } },
            )
            LabeledToggle(
                label = "Replace original audio",
                checked = spec.replaceOriginalAudio,
                onCheckedChange = { v -> onChange { (it as ProcessingSpec.Audio).copy(replaceOriginalAudio = v) } },
            )
        }

        AudioMode.VOLUME -> {
            SliderField(
                label = "Volume",
                valueText = "${(spec.volume * 100).roundToInt()}%",
                value = spec.volume.coerceIn(0f, 2f),
                range = 0f..2f,
                onChange = { v -> onChange { (it as ProcessingSpec.Audio).copy(volume = v) } },
            )
        }

        AudioMode.MUTE -> Text(
            text = "The soundtrack will be removed from the output.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun TextEditor(
    spec: ProcessingSpec.TextOverlay,
    onChange: ((ProcessingSpec) -> ProcessingSpec) -> Unit,
) {
    OutlinedTextField(
        value = spec.text,
        onValueChange = { v -> onChange { (it as ProcessingSpec.TextOverlay).copy(text = v) } },
        label = { Text("Caption") },
        modifier = Modifier.fillMaxWidth(),
        minLines = 2,
        maxLines = 4,
    )
    SliderField(
        label = "Text size",
        valueText = "${(spec.textFraction * 100).roundToInt()}% of height",
        value = spec.textFraction.coerceIn(0.03f, 0.2f),
        range = 0.03f..0.2f,
        onChange = { v -> onChange { (it as ProcessingSpec.TextOverlay).copy(textFraction = v) } },
    )
    FieldLabel("Position")
    val positions = listOf(0.1f to "Top", 0.5f to "Center", 0.88f to "Bottom")
    val selectedY = positions.minByOrNull { kotlin.math.abs(it.first - spec.yFraction) }?.first ?: 0.88f
    ChoiceChips(
        items = positions,
        selected = positions.first { it.first == selectedY },
        label = { it.second },
        onSelect = { p -> onChange { (it as ProcessingSpec.TextOverlay).copy(yFraction = p.first) } },
    )
}

@Composable
private fun WatermarkEditor(
    spec: ProcessingSpec.ImageWatermark,
    onChange: ((ProcessingSpec) -> ProcessingSpec) -> Unit,
    onPickWatermark: () -> Unit,
) {
    PickedFileRow(
        icon = Icons.Outlined.Image,
        name = spec.imageUri.lastPathSegment ?: "Watermark image",
        actionLabel = "Change",
        onAction = onPickWatermark,
    )
    SliderField(
        label = "Size",
        valueText = "${(spec.sizeFraction * 100).roundToInt()}% of width",
        value = spec.sizeFraction,
        range = 0.1f..0.5f,
        onChange = { v -> onChange { (it as ProcessingSpec.ImageWatermark).copy(sizeFraction = v) } },
    )
    SliderField(
        label = "Opacity",
        valueText = "${(spec.opacity * 100).roundToInt()}%",
        value = spec.opacity,
        range = 0.2f..1f,
        onChange = { v -> onChange { (it as ProcessingSpec.ImageWatermark).copy(opacity = v) } },
    )
}

@Composable
private fun BlurEditor(
    spec: ProcessingSpec.Blur,
    onChange: ((ProcessingSpec) -> ProcessingSpec) -> Unit,
) {
    ChoiceChips(
        items = BlurStyle.entries,
        selected = spec.style,
        label = { it.label },
        onSelect = { s -> onChange { (it as ProcessingSpec.Blur).copy(style = s) } },
    )
    SliderField(
        label = "Strength",
        valueText = "${spec.strength}",
        value = spec.strength.toFloat(),
        range = 5f..50f,
        steps = 44,
        onChange = { v -> onChange { (it as ProcessingSpec.Blur).copy(strength = v.roundToInt()) } },
    )
    FractionSlider("X", spec.xFraction) { v -> onChange { (it as ProcessingSpec.Blur).copy(xFraction = v) } }
    FractionSlider("Y", spec.yFraction) { v -> onChange { (it as ProcessingSpec.Blur).copy(yFraction = v) } }
    FractionSlider("Width", spec.widthFraction) { v -> onChange { (it as ProcessingSpec.Blur).copy(widthFraction = v) } }
    FractionSlider("Height", spec.heightFraction) { v -> onChange { (it as ProcessingSpec.Blur).copy(heightFraction = v) } }
}

@Composable
private fun SubtitlesEditor(
    spec: ProcessingSpec.Subtitles,
    onChange: ((ProcessingSpec) -> ProcessingSpec) -> Unit,
    onPickSubtitle: () -> Unit,
) {
    ChoiceChips(
        items = SubtitleMode.entries,
        selected = spec.mode,
        label = { it.label },
        onSelect = { m -> onChange { (it as ProcessingSpec.Subtitles).copy(mode = m) } },
    )
    if (spec.mode != SubtitleMode.EXTRACT) {
        PickedFileRow(
            icon = Icons.Outlined.ClosedCaption,
            name = spec.subtitleUri?.lastPathSegment ?: "No subtitle file",
            actionLabel = if (spec.subtitleUri == null) "Pick .srt / .vtt" else "Change",
            onAction = onPickSubtitle,
        )
    }
    if (spec.mode == SubtitleMode.BURN_IN) {
        SliderField(
            label = "Font size",
            valueText = "${(spec.fontSizeFraction * 100).roundToInt()}% of height",
            value = spec.fontSizeFraction,
            range = 0.03f..0.12f,
            onChange = { v -> onChange { (it as ProcessingSpec.Subtitles).copy(fontSizeFraction = v) } },
        )
        FieldLabel("Style")
        ChoiceChips(
            items = SubtitleStyle.entries,
            selected = spec.style,
            label = { it.label },
            onSelect = { s -> onChange { (it as ProcessingSpec.Subtitles).copy(style = s) } },
        )
    }
}

// ------------------------------------------------------------------------------ primitives

@Composable
private fun SectionCard(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionHeader(title)
            content()
        }
    }
}

@Composable
private fun FieldLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun <T> ChoiceChips(
    items: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
) {
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(0.dp),
    ) {
        items(items) { item ->
            FilterChip(
                selected = item == selected,
                onClick = { onSelect(item) },
                label = { Text(label(item)) },
            )
        }
    }
}

@Composable
private fun SliderField(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    onChange: (Float) -> Unit,
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text(
                valueText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Slider(value = value, onValueChange = onChange, valueRange = range, steps = steps)
    }
}

@Composable
private fun FractionSlider(
    label: String,
    value: Float,
    onChange: (Float) -> Unit,
) {
    SliderField(
        label = label,
        valueText = "${(value * 100).roundToInt()}%",
        value = value,
        range = 0f..0.95f,
        onChange = onChange,
    )
}

@Composable
private fun LabeledToggle(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun PickedFileRow(
    icon: ImageVector,
    name: String,
    actionLabel: String,
    onAction: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Text(
            text = name,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        OutlinedButton(onClick = onAction) { Text(actionLabel) }
    }
}
