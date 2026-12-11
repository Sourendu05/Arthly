package com.sourendu.arthly.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sourendu.arthly.model.domain.Account
import com.sourendu.arthly.model.domain.BillItem
import com.sourendu.arthly.model.domain.CategoryKey
import com.sourendu.arthly.model.domain.CategorySummary
import com.sourendu.arthly.model.domain.FundSummary
import com.sourendu.arthly.model.domain.repository.AccountRepository
import com.sourendu.arthly.model.domain.repository.BillRepository
import com.sourendu.arthly.model.domain.repository.CycleRepository
import com.sourendu.arthly.model.domain.repository.FundRepository
import com.sourendu.arthly.model.domain.usecase.DeleteBill
import com.sourendu.arthly.model.domain.usecase.DeleteGoal
import com.sourendu.arthly.model.domain.usecase.SetBillPaid
import com.sourendu.arthly.model.domain.usecase.SetGoalContributed
import com.sourendu.arthly.model.domain.usecase.SkipBill
import com.sourendu.arthly.model.domain.usecase.UpsertBill
import com.sourendu.arthly.model.domain.usecase.UpsertGoal
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ActivityUiState(
    val bills: List<BillItem> = emptyList(),
    val funds: List<FundSummary> = emptyList(),
    val categories: List<CategorySummary> = emptyList(),
    val accounts: List<Account> = emptyList()
)

/** Planned bills and goals. */
@HiltViewModel
class ActivityViewModel @Inject constructor(
    cycles: CycleRepository,
    bills: BillRepository,
    funds: FundRepository,
    accounts: AccountRepository,
    private val upsertBill: UpsertBill,
    private val setBillPaid: SetBillPaid,
    private val skipBill: SkipBill,
    private val deleteBill: DeleteBill,
    private val upsertGoal: UpsertGoal,
    private val setGoalContributed: SetGoalContributed,
    private val deleteGoal: DeleteGoal,
    private val eventBus: UiEventBus
) : ViewModel() {

    val uiState: StateFlow<ActivityUiState> = combine(
        bills.getPlannedItems(),
        funds.getFunds(),
        cycles.getActiveCycleDashboard(),
        accounts.getAccounts()
    ) { billItems, fundList, dashboard, accountList ->
        ActivityUiState(billItems, fundList, dashboard?.categories.orEmpty(), accountList)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), ActivityUiState())

    fun saveBill(id: String?, categoryKey: CategoryKey, name: String, amountPaise: Long, dueDayOfMonth: Int) {
        viewModelScope.launch {
            eventBus.report(
                upsertBill(id, categoryKey, name, amountPaise, dueDayOfMonth),
                if (id == null) "Bill '$name' added under ${categoryKey.displayName}." else "Bill '$name' updated."
            )
        }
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

    fun deleteBill(billId: String) {
        viewModelScope.launch { eventBus.report(deleteBill.invoke(billId), "Planned item removed.") }
    }

    fun saveGoal(id: String?, categoryKey: CategoryKey, name: String, monthlyPaise: Long, targetPaise: Long?) {
        viewModelScope.launch {
            eventBus.report(
                upsertGoal(id, categoryKey, name, monthlyPaise, targetPaise),
                if (id == null) "Goal '$name' added under ${categoryKey.displayName}." else "Goal '$name' updated."
            )
        }
    }

    fun setGoalContributed(fundId: String, isContributed: Boolean) {
        viewModelScope.launch {
            eventBus.report(
                setGoalContributed.invoke(fundId, isContributed),
                if (isContributed) "Goal contribution marked as paid." else "Goal contribution reverted."
            )
        }
    }

    fun deleteGoal(fundId: String) {
        viewModelScope.launch { eventBus.report(deleteGoal.invoke(fundId), "Goal / Reserve removed.") }
    }
}
