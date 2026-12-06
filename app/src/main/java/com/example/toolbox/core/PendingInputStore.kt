package com.example.toolbox.core

import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Holds files that arrived through the share sheet until the workspace screen claims them.
 *
 * Sending URIs through the navigation graph would mean string encoding and route explosion;
 * a process-scoped holder keeps the deep link logic in two lines.
 */
@Singleton
class PendingInputStore @Inject constructor() {

    private val _uris = MutableStateFlow<List<Uri>>(emptyList())

    /** Non empty while the app waits for the user to pick a tool for shared files. */
    val uris: StateFlow<List<Uri>> = _uris.asStateFlow()

    fun publish(uris: List<Uri>) {
        if (uris.isNotEmpty()) _uris.value = uris.distinct()
    }

    /** Removes and returns whatever is pending (one workspace screen consumes it). */
    fun take(): List<Uri> {
        val current = _uris.value
        _uris.value = emptyList()
        return current
    }
}
