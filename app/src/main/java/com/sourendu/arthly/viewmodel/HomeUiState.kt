package com.sourendu.arthly.viewmodel

import com.sourendu.arthly.model.domain.CycleDashboardState
import com.sourendu.arthly.model.domain.FundSummary

/** What Home should show. "No cycle" is a real state, not an endless spinner. */
sealed interface HomeUiState {
    data object Loading : HomeUiState

    /** Setup is done but no salary cycle is open, for example after undoing the first credit. */
    data object NoCycle : HomeUiState

    data class Ready(val dashboard: CycleDashboardState) : HomeUiState
}

/** Home plus what its salary dialog needs, which must exist even when no cycle is open. */
data class HomeScreenState(
    val home: HomeUiState = HomeUiState.Loading,
    val plannedSalaryPaise: Long = 0L,
    val funds: List<FundSummary> = emptyList(),
    /** For paying a bill from Home. */
    val accounts: List<com.sourendu.arthly.model.domain.Account> = emptyList()
)
