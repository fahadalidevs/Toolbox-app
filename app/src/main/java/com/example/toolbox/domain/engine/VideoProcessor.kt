package com.example.toolbox.domain.engine

import android.net.Uri
import com.example.toolbox.domain.model.OutputFile
import com.example.toolbox.domain.model.VideoInfo
import com.example.toolbox.domain.model.VideoJob

/** Reads container metadata without decoding (fast, used for previews and estimations). */
interface MediaAnalyzer {
    suspend fun probe(uri: Uri, fallbackName: String = "video"): VideoInfo
}

/**
 * Executes one [VideoJob].
 *
 * Implementations must honour coroutine cancellation (the service cancels the wrapping
 * coroutine when the user taps Cancel) and must report progress at least every second.
 */
interface VideoProcessor {

    /**
     * @param onProgress called with a 0..1 fraction and a short human readable stage label.
     * @return files written to the app cache directory; the caller publishes them to MediaStore.
     */
    suspend fun process(
        job: VideoJob,
        onProgress: (fraction: Float, stage: String) -> Unit,
    ): List<OutputFile>
}
