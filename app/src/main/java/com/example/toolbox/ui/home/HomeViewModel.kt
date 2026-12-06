package com.example.toolbox.ui.home

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.toolbox.core.PendingInputStore
import com.example.toolbox.domain.model.Tool
import com.example.toolbox.domain.model.ToolCategory
import com.example.toolbox.domain.model.VideoJob
import com.example.toolbox.domain.repository.JobRepository
import com.example.toolbox.domain.usecase.ToolCatalog
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val jobRepository: JobRepository,
    private val pendingInputStore: PendingInputStore,
) : ViewModel() {

    val searchQuery = MutableStateFlow("")
    val selectedCategory = MutableStateFlow<ToolCategory?>(null)

    val tools: StateFlow<List<Tool>> = combine(
        searchQuery,
        selectedCategory,
    ) { query, category ->
        ToolCatalog.search(query, category)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ToolCatalog.all,
    )

    val pendingUris: StateFlow<List<Uri>> = pendingInputStore.uris

    val activeJobs: StateFlow<List<VideoJob>> = jobRepository.jobs

    fun setSearchQuery(query: String) {
        searchQuery.value = query
    }

    fun setCategory(category: ToolCategory?) {
        selectedCategory.value = category
    }

    fun clearPendingInputs() {
        pendingInputStore.take()
    }
}
