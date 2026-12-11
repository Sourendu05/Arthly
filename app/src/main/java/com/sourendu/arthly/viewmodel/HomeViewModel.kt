package com.sourendu.arthly.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sourendu.arthly.model.domain.SalaryPreview
import com.sourendu.arthly.model.domain.repository.AccountRepository
import com.sourendu.arthly.model.domain.repository.CycleRepository
import com.sourendu.arthly.model.domain.repository.FundRepository
import com.sourendu.arthly.model.domain.repository.PlanRepository
import com.sourendu.arthly.model.domain.usecase.CreditSalary
import com.sourendu.arthly.model.domain.usecase.SetBillPaid
import com.sourendu.arthly.model.domain.usecase.SkipBill
import com.sourendu.arthly.model.domain.usecase.UndoSalaryCredit
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val cycles: CycleRepository,
    plan: PlanRepository,
    funds: FundRepository,
    accounts: AccountRepository,
    private val creditSalary: CreditSalary,
    private val undoSalaryCredit: UndoSalaryCredit,
    private val setBillPaid: SetBillPaid,
    private val skipBill: SkipBill,
    private val eventBus: UiEventBus
) : ViewModel() {

    val uiState: StateFlow<HomeScreenState> = combine(
        cycles.getActiveCycleDashboard()
            .map { if (it == null) HomeUiState.NoCycle else HomeUiState.Ready(it) },
        plan.getPlan(),
        funds.getFunds(),
        accounts.getAccounts()
    ) { home, planSummary, fundList, accountList ->
        HomeScreenState(home, planSummary?.monthlySalaryPaise ?: 0L, fundList, accountList)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), HomeScreenState())

    suspend fun previewSalaryCredit(amountPaise: Long, dateMillis: Long?): SalaryPreview =
        cycles.previewSalaryCredit(amountPaise, dateMillis)

    /** The cycle, the salary and the ticked savings land together, or not at all. */
    fun creditSalary(amountPaise: Long, dateMillis: Long?, contributionFundIds: Set<String>) {
        viewModelScope.launch {
            eventBus.report(
                creditSalary.invoke(amountPaise, dateMillis, contributionFundIds),
                "Salary credited! New cycle created."
            )
        }
    }

    fun undoSalaryCredit() {
        viewModelScope.launch { eventBus.report(undoSalaryCredit.invoke(), "Salary credit undone.") }
    }

    fun payBill(billId: String, amountPaise: Long, accountId: String) {
        viewModelScope.launch {
            eventBus.report(setBillPaid.invoke(billId, true, amountPaise, accountId), billPaidMessage(true))
        }
    }

    fun unpayBill(billId: String) {
        viewModelScope.launch { eventBus.report(setBillPaid.invoke(billId, false), billPaidMessage(false)) }
    }

    fun skipBill(billId: String) {
        viewModelScope.launch { eventBus.report(skipBill.invoke(billId), BILL_SKIPPED_MESSAGE) }
    }
}

internal const val BILL_SKIPPED_MESSAGE = "Bill skipped for this cycle."

internal fun billPaidMessage(isPaid: Boolean) = if (isPaid) "Bill marked as paid." else "Bill marked as unpaid."
