package com.example.toolbox.ui.result

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.toolbox.domain.model.VideoJob
import com.example.toolbox.domain.repository.JobRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@HiltViewModel
class ResultViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    repository: JobRepository,
) : ViewModel() {

    private val jobId: String = savedStateHandle.get<String>("jobId").orEmpty()

    val job: StateFlow<VideoJob?> = repository.jobs
        .map { jobs -> jobs.firstOrNull { it.id == jobId } }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = repository.job(jobId),
        )
}
