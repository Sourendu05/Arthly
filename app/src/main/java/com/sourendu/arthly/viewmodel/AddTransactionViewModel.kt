package com.sourendu.arthly.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sourendu.arthly.model.domain.CategoryKey
import com.sourendu.arthly.model.domain.TransactionDraft
import com.sourendu.arthly.model.domain.repository.AccountRepository
import com.sourendu.arthly.model.domain.repository.CycleRepository
import com.sourendu.arthly.model.domain.repository.FundRepository
import com.sourendu.arthly.model.domain.repository.LedgerRepository
import com.sourendu.arthly.model.domain.usecase.AddSubcategory
import com.sourendu.arthly.model.domain.usecase.AddTransaction
import com.sourendu.arthly.model.domain.usecase.Outcome
import com.sourendu.arthly.view.components.TransactionFormData
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The record-a-transaction sheet, which opens over any tab. */
@HiltViewModel
class AddTransactionViewModel @Inject constructor(
    cycles: CycleRepository,
    accounts: AccountRepository,
    funds: FundRepository,
    private val ledger: LedgerRepository,
    private val addTransaction: AddTransaction,
    private val addSubcategory: AddSubcategory,
    private val eventBus: UiEventBus
) : ViewModel() {

    val uiState: StateFlow<TransactionFormData> = combine(
        cycles.getActiveCycleDashboard(),
        accounts.getAccounts(),
        funds.getFunds(),
        ledger.getRecentEntries()
    ) { dashboard, accountList, fundList, recents ->
        TransactionFormData(
            categories = dashboard?.categories.orEmpty(),
            accounts = accountList,
            funds = fundList,
            recents = recents,
            earliestDateMillis = dashboard?.startDateMillis ?: 0L
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), TransactionFormData())

    fun save(
        draft: TransactionDraft,
        force: Boolean,
        onSaved: () -> Unit,
        onDuplicate: () -> Unit,
        onRejected: (String) -> Unit
    ) {
        viewModelScope.launch {
            if (!force && ledger.isRecentDuplicate(draft)) {
                onDuplicate()
                return@launch
            }
            when (val outcome = addTransaction(draft)) {
                is Outcome.Success -> {
                    onSaved()
                    eventBus.message("Transaction recorded.")
                }
                is Outcome.Rejected -> onRejected(outcome.reason)
                is Outcome.Failed -> {
                    onRejected(UiEventBus.FAILURE_MESSAGE)
                    eventBus.report(outcome)
                }
            }
        }
    }

    fun createSubcategory(categoryKey: CategoryKey, name: String, allocatedPaise: Long, onCreated: (String) -> Unit) {
        viewModelScope.launch {
            val outcome = addSubcategory(categoryKey, name, allocatedPaise)
            if (outcome is Outcome.Success) onCreated(outcome.value)
            eventBus.report(outcome, "Subcategory '$name' added to ${categoryKey.displayName}.")
        }
    }
}
