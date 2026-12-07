package com.sourendu.arthly.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sourendu.arthly.model.domain.Account
import com.sourendu.arthly.model.domain.CategoryKey
import com.sourendu.arthly.model.domain.CategorySummary
import com.sourendu.arthly.model.domain.FundSummary
import com.sourendu.arthly.model.domain.TransactionStatus
import com.sourendu.arthly.model.domain.TransactionType
import com.sourendu.arthly.model.domain.repository.AccountRepository
import com.sourendu.arthly.model.domain.repository.CycleRepository
import com.sourendu.arthly.model.domain.repository.FundRepository
import com.sourendu.arthly.model.domain.usecase.AddSubcategory
import com.sourendu.arthly.model.domain.usecase.AddTransaction
import com.sourendu.arthly.model.domain.usecase.Outcome
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AddTransactionUiState(
    val categories: List<CategorySummary> = emptyList(),
    val accounts: List<Account> = emptyList(),
    val funds: List<FundSummary> = emptyList(),
    /** The day the open cycle began; nothing can be recorded before it. */
    val earliestDateMillis: Long = 0L
)

/** The record-a-transaction sheet, which opens over any tab. */
@HiltViewModel
class AddTransactionViewModel @Inject constructor(
    cycles: CycleRepository,
    accounts: AccountRepository,
    funds: FundRepository,
    private val addTransaction: AddTransaction,
    private val addSubcategory: AddSubcategory,
    private val eventBus: UiEventBus
) : ViewModel() {

    val uiState: StateFlow<AddTransactionUiState> = combine(
        cycles.getActiveCycleDashboard(),
        accounts.getAccounts(),
        funds.getFunds()
    ) { dashboard, accountList, fundList ->
        AddTransactionUiState(
            categories = dashboard?.categories.orEmpty(),
            accounts = accountList,
            funds = fundList,
            earliestDateMillis = dashboard?.startDateMillis ?: 0L
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), AddTransactionUiState())

    fun save(
        type: TransactionType,
        amountPaise: Long,
        subcategoryId: String,
        accountId: String,
        status: TransactionStatus,
        note: String,
        fundingSourceId: String?,
        dateMillis: Long
    ) {
        viewModelScope.launch {
            eventBus.report(
                addTransaction(type, amountPaise, subcategoryId, accountId, status, dateMillis, note, fundingSourceId),
                "Transaction recorded."
            )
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
