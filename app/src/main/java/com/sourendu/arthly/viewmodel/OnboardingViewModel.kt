package com.sourendu.arthly.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sourendu.arthly.model.domain.usecase.CompleteOnboarding
import com.sourendu.arthly.model.domain.usecase.Outcome
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class OnboardingViewModel @Inject constructor(
    private val completeOnboarding: CompleteOnboarding,
    private val eventBus: UiEventBus
) : ViewModel() {

    /** [onResult] reports whether setup succeeded, so the screen only moves on when it did. */
    fun complete(salaryPaise: Long, salaryDay: Int, startDateMillis: Long?, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            val outcome = completeOnboarding(salaryPaise, salaryDay, startDateMillis)
            // Queued first: success moves the screen away, which ends this ViewModel.
            eventBus.report(outcome, "Welcome to Arthly! First salary cycle started.")
            onResult(outcome is Outcome.Success)
        }
    }
}
