package com.sourendu.arthly.viewmodel

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.sourendu.arthly.view.navigation.Screen
import com.sourendu.arthly.model.domain.TransactionDraft
import com.sourendu.arthly.model.domain.TransactionEdit
import com.sourendu.arthly.model.domain.TransactionItem
import com.sourendu.arthly.model.domain.repository.AccountRepository
import com.sourendu.arthly.model.domain.repository.CycleRepository
import com.sourendu.arthly.model.domain.repository.FundRepository
import com.sourendu.arthly.model.domain.repository.LedgerRepository
import com.sourendu.arthly.model.domain.usecase.DeleteTransactions
import com.sourendu.arthly.model.domain.usecase.EditTransaction
import com.sourendu.arthly.model.domain.usecase.Outcome
import com.sourendu.arthly.view.components.TransactionFormData
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class TransactionDetailUiState(
    val isLoading: Boolean = true,
    /** Null once deleted. */
    val item: TransactionItem? = null,
    val data: TransactionFormData = TransactionFormData(),
    val isCycleClosed: Boolean = false,
    val edits: List<TransactionEdit> = emptyList()
)

@HiltViewModel
class TransactionDetailViewModel @Inject constructor(
    savedState: SavedStateHandle,
    cycles: CycleRepository,
    accounts: AccountRepository,
    funds: FundRepository,
    ledger: LedgerRepository,
    private val editTransaction: EditTransaction,
    private val deleteTransactions: DeleteTransactions,
    private val eventBus: UiEventBus
) : ViewModel() {

    private val id: String = savedState.toRoute<Screen.TransactionDetail>().id

    private val choices = combine(
        cycles.getActiveCycleDashboard(),
        accounts.getAccounts(),
        funds.getFunds()
    ) { dashboard, accountList, fundList ->
        TransactionFormData(
            categories = dashboard?.categories.orEmpty(),
            accounts = accountList,
            funds = fundList
        )
    }

    val uiState: StateFlow<TransactionDetailUiState> = combine(
        ledger.getTransaction(id),
        ledger.getTransactionEdits(id),
        ledger.getCycles(),
        choices
    ) { item, edits, cycleList, data ->
        val cycle = cycleList.firstOrNull { it.id == item?.cycleId }
        TransactionDetailUiState(
            isLoading = false,
            item = item,
            data = data.copy(earliestDateMillis = cycle?.startDateMillis ?: 0L),
            isCycleClosed = cycle?.isClosed == true,
            edits = edits
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), TransactionDetailUiState())

    fun save(draft: TransactionDraft, onSaved: () -> Unit) {
        viewModelScope.launch {
            val outcome = editTransaction(id, draft)
            if (outcome is Outcome.Success) onSaved()
            eventBus.report(outcome, "Changes saved.")
        }
    }

    fun delete(onDeleted: () -> Unit) {
        viewModelScope.launch {
            when (val outcome = deleteTransactions(setOf(id))) {
                is Outcome.Success -> {
                    onDeleted()
                    eventBus.send(deletedEvent(requested = 1, deleted = outcome.value))
                }
                else -> eventBus.report(outcome)
            }
        }
    }
}
