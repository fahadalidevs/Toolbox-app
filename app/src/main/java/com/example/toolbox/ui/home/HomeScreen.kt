package com.example.toolbox.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.ListAlt
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.toolbox.domain.model.JobStatus
import com.example.toolbox.domain.model.ToolCategory
import com.example.toolbox.domain.model.VideoJob
import com.example.toolbox.ui.components.EmptyState
import com.example.toolbox.ui.components.SectionHeader
import com.example.toolbox.ui.components.ToolCard

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onOpenTool: (String) -> Unit,
    onOpenQueue: () -> Unit,
    onOpenResult: (String) -> Unit,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val tools by viewModel.tools.collectAsStateWithLifecycle()
    val query by viewModel.searchQuery.collectAsStateWithLifecycle()
    val category by viewModel.selectedCategory.collectAsStateWithLifecycle()
    val pending by viewModel.pendingUris.collectAsStateWithLifecycle()
    val jobs by viewModel.activeJobs.collectAsStateWithLifecycle()

    val activeJobs = jobs.filter { it.status.isRunningOrQueued }
    val recentResults = jobs.filter { it.status == JobStatus.COMPLETED }.take(3)

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("Video Toolkit") },
                actions = {
                    IconButton(onClick = onOpenQueue) {
                        BadgedBox(
                            badge = {
                                if (activeJobs.isNotEmpty()) {
                                    Badge { Text("${activeJobs.size}") }
                                }
                            },
                        ) {
                            Icon(Icons.Outlined.ListAlt, contentDescription = "Processing queue")
                        }
                    }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
            )
        },
    ) { padding ->
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                OutlinedTextField(
                    value = query,
                    onValueChange = viewModel::setSearchQuery,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    placeholder = { Text("Search tools: gif, trim, compress…") },
                )
            }

            if (pending.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    SharedInputBanner(count = pending.size)
                }
            }

            item(span = { GridItemSpan(maxLineSpan) }) {
                CategoryRow(selected = category, onSelect = viewModel::setCategory)
            }

            if (activeJobs.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    ActiveJobsCard(
                        jobs = activeJobs,
                        onOpenQueue = onOpenQueue,
                    )
                }
            }

            if (recentResults.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        SectionHeader("Recent results")
                        recentResults.forEach { job ->
                            ResultRow(job = job, onClick = { onOpenResult(job.id) })
                        }
                    }
                }
            }

            item(span = { GridItemSpan(maxLineSpan) }) {
                SectionHeader(if (category == null) "All tools" else category!!.title)
            }

            if (tools.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    EmptyState(
                        icon = Icons.Outlined.VideoLibrary,
                        title = "No tools match",
                        message = "Try a different word, or clear the search to browse everything.",
                    )
                }
            }

            items(tools, key = { it.id }) { tool ->
                ToolCard(tool = tool, onClick = { onOpenTool(tool.id) })
            }
        }
    }
}

@Composable
private fun SharedInputBanner(count: Int) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = if (count == 1) "1 shared file is waiting" else "$count shared files are waiting",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Text(
                text = "Pick a tool below and it will open with your files already attached.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}

@Composable
private fun CategoryRow(
    selected: ToolCategory?,
    onSelect: (ToolCategory?) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FilterChip(
            selected = selected == null,
            onClick = { onSelect(null) },
            label = { Text("All") },
        )
        ToolCategory.entries.forEach { cat ->
            FilterChip(
                selected = selected == cat,
                onClick = { onSelect(if (selected == cat) null else cat) },
                label = {
                    Text(
                        when (cat) {
                            ToolCategory.CONVERT -> "Convert"
                            ToolCategory.EDIT -> "Edit"
                            ToolCategory.PRIVACY -> "Privacy"
                            ToolCategory.TEXT -> "Text"
                        },
                    )
                },
            )
        }
    }
}

@Composable
private fun ActiveJobsCard(
    jobs: List<VideoJob>,
    onOpenQueue: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenQueue),
        color = MaterialTheme.colorScheme.primaryContainer,
        shape = MaterialTheme.shapes.medium,
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (jobs.size == 1) "1 job in progress" else "${jobs.size} jobs in progress",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Text(
                    text = jobs.first().let { "${it.toolTitle} · ${it.summary}" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = "Open queue ›",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
    }
}

@Composable
private fun ResultRow(job: VideoJob, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = Icons.Outlined.VideoLibrary,
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = job.outputs.firstOrNull()?.displayName ?: job.toolTitle,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${job.toolTitle} · ${job.summary}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = "View",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}
