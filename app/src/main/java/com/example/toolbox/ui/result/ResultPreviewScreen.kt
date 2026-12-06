package com.example.toolbox.ui.result

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.example.toolbox.core.util.FormatUtils
import com.example.toolbox.domain.model.OutputFile
import com.example.toolbox.domain.model.VideoJob
import com.example.toolbox.ui.components.EmptyState
import com.example.toolbox.ui.components.StatChip
import com.example.toolbox.ui.components.StatusDot

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ResultPreviewScreen(
    jobId: String,
    onBack: () -> Unit,
    onOpenTool: (String) -> Unit,
    viewModel: ResultViewModel = hiltViewModel(),
) {
    val job by viewModel.job.collectAsStateWithLifecycle()
    val current = job

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(current?.toolTitle ?: "Result") },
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
    ) { padding ->
        if (current == null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
            ) {
                EmptyState(
                    icon = Icons.Outlined.ErrorOutline,
                    title = "Result not available",
                    message = "This job is no longer in the queue. Finished files stay in your gallery.",
                    actionLabel = "Back",
                    onAction = onBack,
                )
            }
            return@Scaffold
        }

        // Content below the top bar
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            ResultBody(job = current, onOpenTool = onOpenTool)
        }
    }
}

@Composable
private fun ResultBody(job: VideoJob, onOpenTool: (String) -> Unit) {
    val context = LocalContext.current
    val primary = job.outputs.firstOrNull()

    if (primary == null) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("No output files", style = MaterialTheme.typography.titleSmall)
                Text(
                    text = job.errorMessage ?: "This job has not produced any files yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    } else {
        if (primary.mimeType.startsWith("video/") || primary.mimeType.startsWith("audio/")) {
            PlayerCard(primary)
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    Icons.Outlined.Movie,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp),
                )
                Text(primary.displayName, style = MaterialTheme.typography.titleSmall)
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            StatChip(label = FormatUtils.formatBytes(primary.sizeBytes), highlight = true)
            StatChip(label = primary.mimeType.substringAfter('/').uppercase())
            if (job.batchSize > 1) {
                StatChip(label = "Item ${job.batchIndex + 1}/${job.batchSize}")
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                onClick = { share(context, primary) },
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                Text("  Share")
            }
            OutlinedButton(
                onClick = { open(context, primary) },
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                Text("  Open")
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(
                Icons.Outlined.Download,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = "Also saved to your gallery under Movies/Video Toolkit.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (job.outputs.size > 1) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("All files (${job.outputs.size})", style = MaterialTheme.typography.titleSmall)
                    job.outputs.forEach { output ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = output.displayName,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = FormatUtils.formatBytes(output.sizeBytes),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            IconButton(onClick = { share(context, output) }) {
                                Icon(Icons.Outlined.Share, contentDescription = "Share ${output.displayName}")
                            }
                        }
                    }
                }
            }
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        StatusDot(color = MaterialTheme.colorScheme.primary, label = "Job ${job.id.takeLast(6)}")
        OutlinedButton(onClick = { onOpenTool(job.toolId) }) {
            Text("Use ${job.toolTitle} again")
        }
    }
}

@Composable
private fun PlayerCard(output: OutputFile) {
    val context = LocalContext.current
    val player = remember(output.uri) { ExoPlayer.Builder(context).build() }

    DisposableEffect(output.uri) {
        player.setMediaItem(MediaItem.fromUri(output.uri))
        player.prepare()
        onDispose { player.release() }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    this.player = player
                    useController = true
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f),
        )
    }
}

private fun share(context: Context, output: OutputFile) {
    if (output.uri.scheme != "content") return
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = output.mimeType
        putExtra(Intent.EXTRA_STREAM, output.uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, "Share ${output.displayName}"))
}

private fun open(context: Context, output: OutputFile) {
    if (output.uri.scheme != "content") return
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(output.uri, output.mimeType)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching { context.startActivity(intent) }
}
