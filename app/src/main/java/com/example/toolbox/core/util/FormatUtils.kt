package com.example.toolbox.core.util

import java.util.Locale
import kotlin.math.roundToInt

/** Small formatting helpers shared by the UI and by the progress notification. */
object FormatUtils {

    /** 1_536 -> "1.5 KB", 73_400_320 -> "70.0 MB" */
    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        var value = bytes.toDouble()
        var unit = 0
        while (value >= 1024 && unit < units.size - 1) {
            value /= 1024
            unit++
        }
        val decimals = if (unit == 0) 0 else if (value >= 100) 0 else 1
        return String.format(Locale.US, "%,.${decimals}f %s", value, units[unit])
    }

    /** 83_500 -> "01:23" (mm:ss) or "1:03:45" (h:mm:ss) */
    fun formatDuration(millis: Long): String {
        val total = (millis.coerceAtLeast(0)) / 1000
        val hours = total / 3600
        val minutes = (total % 3600) / 60
        val seconds = total % 60
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    /** 83_540 -> "00:01:23.5" - used by the trimmer's exact timestamp fields. */
    fun formatDurationPrecise(millis: Long): String {
        val total = millis.coerceAtLeast(0)
        val hours = total / 3_600_000
        val minutes = (total % 3_600_000) / 60_000
        val seconds = (total % 60_000) / 1000
        val tenths = (total % 1000) / 100
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d.%d", hours, minutes, seconds, tenths)
        } else {
            String.format(Locale.US, "%02d:%02d.%d", minutes, seconds, tenths)
        }
    }

    /** Parses "12.4", "1:02.5" or "0:01:02.5" back to milliseconds. Returns null when invalid. */
    fun parseTimestamp(input: String): Long? {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return null
        val parts = trimmed.split(':')
        if (parts.size > 3) return null
        var multiplier = 1L
        var result = 0L
        for (i in parts.indices.reversed()) {
            val part = parts[i].trim()
            val value = part.toDoubleOrNull() ?: return null
            if (value < 0) return null
            result += (value * multiplier).toLong()
            multiplier *= 60
        }
        return result
    }

    /** 42_000 -> "~ 42 s left" */
    fun formatRemaining(millis: Long): String {
        if (millis <= 0) return "finishing up"
        val seconds = millis / 1000
        return when {
            seconds < 60 -> "~ $seconds s left"
            seconds < 3600 -> "~ ${seconds / 60} min left"
            else -> "~ ${seconds / 3600} h left"
        }
    }

    fun formatElapsed(millis: Long): String = formatDuration(millis)

    fun formatPercent(fraction: Float): String =
        "${(fraction.coerceIn(0f, 1f) * 100).roundToInt()}%"

    fun formatSpeed(speed: Float): String =
        if (speed % 1f == 0f) "${speed.toInt()}x" else String.format(Locale.US, "%.2fx", speed)

    /** 29.97 -> "29.97" */
    fun formatFps(fps: Float): String = String.format(Locale.US, "%.2f", fps)
}
