package com.sourendu.arthly.viewmodel

import com.sourendu.arthly.model.domain.CycleDashboardState

/** What Home should show. "No cycle" is a real state, not an endless spinner. */
sealed interface HomeUiState {
    data object Loading : HomeUiState

    /** Setup is done but no salary cycle is open, for example after undoing the first credit. */
    data object NoCycle : HomeUiState

    data class Ready(val dashboard: CycleDashboardState) : HomeUiState
}
