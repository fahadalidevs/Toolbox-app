package com.example.toolbox.ui.batch

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.ListAlt
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.toolbox.core.util.FormatUtils
import com.example.toolbox.domain.model.JobStatus
import com.example.toolbox.domain.model.VideoJob
import com.example.toolbox.ui.components.EmptyState
import com.example.toolbox.ui.components.StatusDot

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BatchQueueScreen(
    onBack: () -> Unit,
    onOpenResult: (String) -> Unit,
    onOpenTool: (String) -> Unit,
    viewModel: BatchQueueViewModel = hiltViewModel(),
) {
    val jobs by viewModel.jobs.collectAsStateWithLifecycle()
    val activeCount = jobs.count { it.status.isRunningOrQueued }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("Processing queue") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (jobs.any { it.status.isFinished }) {
                        TextButton(onClick = viewModel::clearFinished) {
                            Text("Clear finished")
                        }
                    }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
            )
        },
    ) { padding ->
        if (jobs.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
            ) {
                EmptyState(
                    icon = Icons.Outlined.ListAlt,
                    title = "Nothing in the queue",
                    message = "Jobs you start from any tool show up here with live progress.",
                    actionLabel = "Browse tools",
                    onAction = onBack,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (activeCount > 0) {
                    item {
                        Text(
                            text = if (activeCount == 1) "1 active job" else "$activeCount active jobs",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                items(jobs, key = { it.id }) { job ->
                    JobCard(
                        job = job,
                        onCancel = { viewModel.cancel(job.id) },
                        onRetry = { viewModel.retry(job.id) },
                        onRemove = { viewModel.remove(job.id) },
                        onOpenResult = { onOpenResult(job.id) },
                        onOpenTool = { onOpenTool(job.toolId) },
                    )
                }
            }
        }
    }
}

@Composable
private fun JobCard(
    job: VideoJob,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onRemove: () -> Unit,
    onOpenResult: () -> Unit,
    onOpenTool: () -> Unit,
) {
    val clickable = job.status == JobStatus.COMPLETED
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (clickable) Modifier.clickable(onClick = onOpenResult) else Modifier),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = job.toolTitle,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                StatusDot(color = job.status.color(), label = job.status.label)
            }

            Text(
                text = job.input.displayName,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            if (job.batchSize > 1) {
                Text(
                    text = "Item ${job.batchIndex + 1} of ${job.batchSize}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            when (job.status) {
                JobStatus.RUNNING -> {
                    LinearProgressIndicator(
                        progress = { job.progress },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "${job.progressLabel} · ${job.summary}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        job.remainingMs?.let {
                            Text(
                                text = FormatUtils.formatRemaining(it),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                JobStatus.QUEUED -> Text(
                    text = "Waiting for its turn",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                JobStatus.COMPLETED -> Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        Icons.Outlined.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = job.summary + " · saved to your gallery",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                JobStatus.FAILED -> Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        Icons.Outlined.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = job.errorMessage ?: "Processing failed",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                JobStatus.CANCELLED -> Text(
                    text = "Cancelled",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (job.status.isRunningOrQueued) {
                    TextButton(onClick = onCancel) { Text("Cancel") }
                }
                if (job.status == JobStatus.FAILED || job.status == JobStatus.CANCELLED) {
                    TextButton(onClick = onRetry) { Text("Retry") }
                    TextButton(onClick = onOpenTool) { Text("Open tool") }
                }
                if (job.status == JobStatus.COMPLETED) {
                    TextButton(onClick = onOpenResult) {
                        Icon(
                            Icons.Outlined.PlayCircle,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Text("View")
                    }
                }
                if (job.status.isFinished) {
                    TextButton(onClick = onRemove) { Text("Remove") }
                }
            }
        }
    }
}

private fun JobStatus.color(): Color = when (this) {
    JobStatus.QUEUED -> Color(0xFFF9A825)
    JobStatus.RUNNING -> Color(0xFF00897B)
    JobStatus.COMPLETED -> Color(0xFF2E7D32)
    JobStatus.FAILED -> Color(0xFFC62828)
    JobStatus.CANCELLED -> Color(0xFF757575)
}
