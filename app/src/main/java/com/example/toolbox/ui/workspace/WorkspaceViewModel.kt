package com.example.toolbox.ui.workspace

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.toolbox.core.PendingInputStore
import com.example.toolbox.core.util.ProcessingException
import com.example.toolbox.data.storage.InputResolver
import com.example.toolbox.domain.engine.MediaAnalyzer
import com.example.toolbox.domain.model.AudioMode
import com.example.toolbox.domain.model.CropRectF
import com.example.toolbox.domain.model.ProcessingSpec
import com.example.toolbox.domain.model.SplitMode
import com.example.toolbox.domain.model.SubtitleMode
import com.example.toolbox.domain.model.Tool
import com.example.toolbox.domain.model.ToolId
import com.example.toolbox.domain.model.VideoInfo
import com.example.toolbox.domain.repository.JobRepository
import com.example.toolbox.domain.usecase.EstimateResult
import com.example.toolbox.domain.usecase.OutputEstimator
import com.example.toolbox.domain.usecase.SourceStats
import com.example.toolbox.domain.usecase.ToolCatalog
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Maximum number of files a multi input tool accepts. */
const val MAX_INPUTS = 10

data class WorkspaceUiState(
    val tool: Tool,
    val spec: ProcessingSpec,
    val inputs: List<VideoInfo> = emptyList(),
    val estimate: EstimateResult = EstimateResult.Unknown,
    val busy: Boolean = false,
    val error: String? = null,
) {
    val primary: VideoInfo? get() = inputs.firstOrNull()
    val maxInputs: Int get() = if (tool.multiInput) MAX_INPUTS else 1
    val canAddMore: Boolean get() = inputs.size < maxInputs
}

@HiltViewModel
class WorkspaceViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val analyzer: MediaAnalyzer,
    private val resolver: InputResolver,
    private val jobs: JobRepository,
    private val pendingInputs: PendingInputStore,
) : ViewModel() {

    private val tool: Tool = ToolCatalog.byId(savedStateHandle.get<String>(ARG_TOOL).orEmpty())
        ?: ToolCatalog.requireById(ToolId.COMPRESS)

    private val _state = MutableStateFlow(
        WorkspaceUiState(tool = tool, spec = defaultSpec(tool.id)),
    )
    val state: StateFlow<WorkspaceUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val pending = pendingInputs.take()
            if (pending.isNotEmpty()) addUris(pending)
        }
    }

    fun clearError() = _state.update { it.copy(error = null) }

    fun addUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        _state.update { it.copy(error = null) }
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            val capacity = (_state.value.maxInputs - _state.value.inputs.size).coerceAtLeast(0)
            val accepted = uris.take(capacity)
            val probed = mutableListOf<VideoInfo>()
            var failure: String? = null
            for (uri in accepted) {
                runCatching { analyzer.probe(uri) }
                    .onSuccess { probed += it }
                    .onFailure { failure = ProcessingException.userMessageOf(it) }
            }
            _state.update { current ->
                val combined = if (tool.multiInput) current.inputs + probed else probed
                val inputs = combined.take(MAX_INPUTS)
                current.copy(
                    inputs = inputs,
                    busy = false,
                    error = failure,
                    spec = withDefaults(current.spec, inputs),
                )
            }
            refreshEstimate()
        }
    }

    fun removeInput(index: Int) {
        _state.update { current ->
            current.copy(
                inputs = current.inputs.filterIndexed { i, _ -> i != index },
                spec = withDefaults(current.spec, current.inputs.filterIndexed { i, _ -> i != index }),
            )
        }
        refreshEstimate()
    }

    fun updateSpec(transform: (ProcessingSpec) -> ProcessingSpec) {
        _state.update { it.copy(spec = transform(it.spec)) }
        refreshEstimate()
    }

    /** Validates the current selection and queues one or more jobs. */
    fun start(onQueued: () -> Unit) {
        val current = _state.value
        val error = validate(current)
        if (error != null) {
            _state.update { it.copy(error = error) }
            return
        }
        val spec = current.spec
        val jobInputs = current.inputs
            .map { resolver.toJobInput(it.uri, it.mimeType) }
            .let { if (tool.multiInput) it else it.take(1) }

        if (tool.id == ToolId.BATCH && jobInputs.size > 1) {
            jobs.enqueueBatch(tool.id, tool.title, spec, jobInputs)
        } else {
            jobs.enqueue(tool.id, tool.title, spec, jobInputs)
        }
        onQueued()
    }

    // ------------------------------------------------------------------------------- internals

    private fun validate(state: WorkspaceUiState): String? {
        if (state.inputs.isEmpty()) {
            return if (tool.acceptsPhotos) "Pick a photo or video first." else "Pick a video first."
        }
        return when (val spec = state.spec) {
            is ProcessingSpec.Trim ->
                if (spec.durationMs < 200) "Keep at least 0.2 s of video." else null

            is ProcessingSpec.Split -> when (spec.mode) {
                SplitMode.EQUAL_PARTS ->
                    if (spec.parts < 2) "Split into at least 2 parts." else null

                SplitMode.CUSTOM_TIMESTAMPS ->
                    if (spec.timestampsMs.isEmpty()) "Add at least one cut point." else null

                SplitMode.FIXED_DURATION -> null
            }

            is ProcessingSpec.Merge ->
                if (state.inputs.size < 2) "Merging needs at least two clips." else null

            is ProcessingSpec.TextOverlay ->
                if (spec.text.isBlank()) "Type the caption first." else null

            is ProcessingSpec.Subtitles ->
                if (spec.mode != SubtitleMode.EXTRACT && spec.subtitleUri == null) {
                    "Pick a subtitle file first."
                } else null

            is ProcessingSpec.Audio ->
                if (spec.mode == AudioMode.REPLACE_MUSIC && spec.musicUri == null) {
                    "Pick a music file first."
                } else null

            is ProcessingSpec.Crop ->
                if (!CropRectF(spec.xFraction, spec.yFraction, spec.widthFraction, spec.heightFraction).isValid) {
                    "The crop area is empty."
                } else null

            else -> null
        }
    }

    private fun refreshEstimate() {
        val current = _state.value
        val source = current.primary?.let { info ->
            SourceStats(
                sizeBytes = info.sizeBytes,
                durationMs = info.durationMs,
                width = info.displayWidth,
                height = info.displayHeight,
                frameRate = info.frameRate,
                hasAudio = info.hasAudio,
            )
        }
        val estimate = OutputEstimator.estimate(current.spec, source)
        _state.update { it.copy(estimate = estimate) }
    }

    private fun defaultSpec(toolId: String): ProcessingSpec = when (toolId) {
        ToolId.COMPRESS -> ProcessingSpec.Compress()
        ToolId.CONVERT, ToolId.BATCH -> ProcessingSpec.Convert()
        ToolId.REMUX -> ProcessingSpec.Remux()
        ToolId.VIDEO_TO_GIF -> ProcessingSpec.VideoToGif()
        ToolId.GIF_TO_VIDEO -> ProcessingSpec.GifToVideo()
        ToolId.SLIDESHOW -> ProcessingSpec.Slideshow()
        ToolId.TRIM -> ProcessingSpec.Trim(startMs = 0, endMs = 0)
        ToolId.SPLIT -> ProcessingSpec.Split()
        ToolId.MERGE -> ProcessingSpec.Merge()
        ToolId.CROP -> ProcessingSpec.Crop()
        ToolId.SPEED -> ProcessingSpec.Speed()
        ToolId.FRAME_RATE -> ProcessingSpec.FrameRate()
        ToolId.AUDIO -> ProcessingSpec.Audio()
        ToolId.TEXT_WATERMARK -> ProcessingSpec.TextOverlay(text = "")
        ToolId.BLUR -> ProcessingSpec.Blur()
        ToolId.SUBTITLES -> ProcessingSpec.Subtitles()
        else -> ProcessingSpec.Convert()
    }

    /** Applies input dependent defaults (trim end, crop aspect...) after files are added. */
    private fun withDefaults(spec: ProcessingSpec, inputs: List<VideoInfo>): ProcessingSpec {
        val primary = inputs.firstOrNull() ?: return spec
        return when (spec) {
            is ProcessingSpec.Trim -> {
                val duration = primary.durationMs.coerceAtLeast(0)
                when {
                    duration <= 0 -> spec
                    spec.endMs <= spec.startMs || spec.endMs > duration ->
                        spec.copy(startMs = spec.startMs.coerceIn(0, duration), endMs = duration)

                    else -> spec
                }
            }

            else -> spec
        }
    }

    private companion object {
        const val ARG_TOOL = "toolId"
    }
}
