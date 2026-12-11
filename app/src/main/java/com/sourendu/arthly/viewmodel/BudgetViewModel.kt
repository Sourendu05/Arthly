package com.sourendu.arthly.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sourendu.arthly.model.domain.CategoryKey
import com.sourendu.arthly.model.domain.CycleDashboardState
import com.sourendu.arthly.model.domain.PlanSummary
import com.sourendu.arthly.model.domain.repository.CycleRepository
import com.sourendu.arthly.model.domain.repository.PlanRepository
import com.sourendu.arthly.model.domain.usecase.ArchiveSubcategory
import com.sourendu.arthly.model.domain.usecase.SetSubcategoryBudget
import com.sourendu.arthly.model.domain.usecase.UpdatePlan
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class BudgetUiState(
    /** Null while loading or when no cycle is open. */
    val dashboard: CycleDashboardState? = null,
    val plan: PlanSummary? = null
)

@HiltViewModel
class BudgetViewModel @Inject constructor(
    cycles: CycleRepository,
    plan: PlanRepository,
    private val archiveSubcategory: ArchiveSubcategory,
    private val updatePlan: UpdatePlan,
    private val setSubcategoryBudget: SetSubcategoryBudget,
    private val eventBus: UiEventBus
) : ViewModel() {

    val uiState: StateFlow<BudgetUiState> =
        combine(cycles.getActiveCycleDashboard(), plan.getPlan(), ::BudgetUiState)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), BudgetUiState())

    fun removeSubcategory(subcategoryId: String) {
        viewModelScope.launch { eventBus.report(archiveSubcategory(subcategoryId), "Subcategory removed.") }
    }

    fun setBudget(subcategoryId: String, paise: Long) {
        viewModelScope.launch {
            eventBus.report(setSubcategoryBudget(subcategoryId, paise), "Budget updated.")
        }
    }

    fun updatePlan(splitsBps: Map<CategoryKey, Int>, applyNow: Boolean) {
        viewModelScope.launch {
            eventBus.report(
                updatePlan.invoke(splitsBps, applyNow),
                if (applyNow) "Plan updated and applied to this cycle."
                else "Plan updated. It applies from your next salary."
            )
        }
    }
}
