package com.example.toolbox.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Animation
import androidx.compose.material.icons.outlined.BlurOn
import androidx.compose.material.icons.outlined.CallSplit
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.Compress
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Crop
import androidx.compose.material.icons.outlined.GifBox
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.MergeType
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Slideshow
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.SyncAlt
import androidx.compose.material.icons.outlined.Title
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.toolbox.domain.model.ToolIcon

/** Maps the engine agnostic catalog icon to a Material vector. */
fun ToolIcon.toImageVector(): ImageVector = when (this) {
    ToolIcon.COMPRESS -> Icons.Outlined.Compress
    ToolIcon.CONVERT -> Icons.Outlined.SwapHoriz
    ToolIcon.BATCH -> Icons.Outlined.Layers
    ToolIcon.REMUX -> Icons.Outlined.SyncAlt
    ToolIcon.GIF -> Icons.Outlined.GifBox
    ToolIcon.GIF_TO_VIDEO -> Icons.Outlined.PlayArrow
    ToolIcon.SLIDESHOW -> Icons.Outlined.Slideshow
    ToolIcon.TRIM -> Icons.Outlined.ContentCut
    ToolIcon.SPLIT -> Icons.Outlined.CallSplit
    ToolIcon.MERGE -> Icons.Outlined.MergeType
    ToolIcon.CROP -> Icons.Outlined.Crop
    ToolIcon.SPEED -> Icons.Outlined.Speed
    ToolIcon.FRAME_RATE -> Icons.Outlined.Animation
    ToolIcon.AUDIO -> Icons.Outlined.MusicNote
    ToolIcon.TEXT -> Icons.Outlined.Title
    ToolIcon.BLUR -> Icons.Outlined.BlurOn
    ToolIcon.SUBTITLES -> Icons.Outlined.ClosedCaption
}
