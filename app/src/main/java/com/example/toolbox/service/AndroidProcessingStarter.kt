package com.example.toolbox.service

import android.content.Context
import com.example.toolbox.domain.repository.ProcessingStarter

/**
 * Android side of [ProcessingStarter]: all it does is poke the foreground service, which owns
 * the queue loop and stops itself when there is nothing left to do.
 */
class AndroidProcessingStarter(
    private val context: Context,
) : ProcessingStarter {

    override fun ensureStarted() {
        runCatching { ProcessingService.start(context) }
    }

    override fun stopIfIdle() {
        runCatching { ProcessingService.stop(context) }
    }
}
