package com.sourendu.arthly.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sourendu.arthly.model.domain.AppSettings
import com.sourendu.arthly.model.domain.CategoryKey
import com.sourendu.arthly.model.domain.PlanSummary
import com.sourendu.arthly.model.domain.SettingsStore
import com.sourendu.arthly.model.domain.ThemeMode
import com.sourendu.arthly.model.domain.repository.PlanRepository
import com.sourendu.arthly.model.domain.usecase.ExportTransactionsCsv
import com.sourendu.arthly.model.domain.usecase.Outcome
import com.sourendu.arthly.model.domain.usecase.UpdatePlan
import com.sourendu.arthly.model.domain.usecase.UpdateSalarySettings
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SettingsUiState(
    val plan: PlanSummary? = null,
    val settings: AppSettings = AppSettings()
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    plan: PlanRepository,
    private val store: SettingsStore,
    private val updateSalarySettings: UpdateSalarySettings,
    private val updatePlan: UpdatePlan,
    private val exportCsv: ExportTransactionsCsv,
    private val eventBus: UiEventBus
) : ViewModel() {

    val uiState: StateFlow<SettingsUiState> = combine(plan.getPlan(), store.settings, ::SettingsUiState)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), SettingsUiState())

    fun saveSalary(salaryPaise: Long, salaryDay: Int) {
        viewModelScope.launch {
            eventBus.report(updateSalarySettings(salaryPaise, salaryDay), "Saved. It applies from your next salary.")
        }
    }

    fun savePlan(splitsBps: Map<CategoryKey, Int>, applyNow: Boolean) {
        viewModelScope.launch {
            eventBus.report(updatePlan.invoke(splitsBps, applyNow), "Plan updated.")
        }
    }

    fun setAppLock(enabled: Boolean) {
        viewModelScope.launch { store.setAppLockEnabled(enabled) }
    }

    fun setHideInRecents(enabled: Boolean) {
        viewModelScope.launch { store.setHideInRecents(enabled) }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { store.setThemeMode(mode) }
    }

    fun message(text: String) {
        viewModelScope.launch { eventBus.message(text) }
    }

    /** [write] puts the text into the file the user chose. */
    fun export(write: suspend (String) -> Unit) {
        viewModelScope.launch {
            when (val outcome = exportCsv()) {
                is Outcome.Success -> try {
                    write(outcome.value)
                    eventBus.message("Transactions exported.")
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    Log.e("Arthly", "Export failed", failure)
                    eventBus.message("Couldn't write that file.")
                }
                else -> eventBus.report(outcome)
            }
        }
    }
}
