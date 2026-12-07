package com.sourendu.arthly.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sourendu.arthly.model.domain.repository.PlanRepository
import com.sourendu.arthly.model.domain.usecase.RestoreTransactions
import com.sourendu.arthly.model.domain.usecase.SeedDefaults
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** What the app shell needs: where to start, and the shared snackbar queue. */
@HiltViewModel
class AppViewModel @Inject constructor(
    planRepository: PlanRepository,
    seedDefaults: SeedDefaults,
    private val restoreTransactions: RestoreTransactions,
    private val eventBus: UiEventBus
) : ViewModel() {

    /** Null until the database has answered. */
    val isSetupCompleted: StateFlow<Boolean?> = planRepository.isSetupCompleted()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), null)

    val events: Flow<UiEvent> = eventBus.events

    init {
        viewModelScope.launch { seedDefaults() }
    }

    fun undoDelete(ids: Set<String>) {
        viewModelScope.launch { eventBus.report(restoreTransactions(ids), "Restored.") }
    }
}

internal const val STOP_TIMEOUT_MILLIS = 5_000L
