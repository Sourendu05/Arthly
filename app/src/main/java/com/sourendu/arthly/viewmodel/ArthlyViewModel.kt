package com.sourendu.arthly.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sourendu.arthly.model.database.AccountEntity
import com.sourendu.arthly.model.domain.AccountType
import com.sourendu.arthly.model.domain.BillItem
import com.sourendu.arthly.model.domain.BudgetRuleException
import com.sourendu.arthly.model.domain.CategoryKey
import com.sourendu.arthly.model.domain.CycleDashboardState
import com.sourendu.arthly.model.domain.FundSummary
import com.sourendu.arthly.model.domain.PlanSummary
import com.sourendu.arthly.model.domain.SalaryPreview
import com.sourendu.arthly.model.domain.RolloverPolicy
import com.sourendu.arthly.model.domain.TransactionItem
import com.sourendu.arthly.model.domain.TransactionStatus
import com.sourendu.arthly.model.domain.TransactionType
import com.sourendu.arthly.model.repository.ArthlyRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class ArthlyViewModel @Inject constructor(
    private val repo: ArthlyRepository
) : ViewModel() {

    init {
        viewModelScope.launch {
            repo.ensureSeeded()
        }
    }

    val isSetupCompleted: StateFlow<Boolean?> = repo.isSetupCompleted()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val homeState: StateFlow<HomeUiState> = repo.getActiveCycleDashboard()
        .map { if (it == null) HomeUiState.NoCycle else HomeUiState.Ready(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), HomeUiState.Loading)

    val dashboardState: StateFlow<CycleDashboardState?> = homeState
        .map { (it as? HomeUiState.Ready)?.dashboard }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val plan: StateFlow<PlanSummary?> = repo.getPlan()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val allTransactions: StateFlow<List<TransactionItem>> = repo.getAllTransactions()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val plannedItems: StateFlow<List<BillItem>> = repo.getPlannedItems()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val funds: StateFlow<List<FundSummary>> = repo.getFunds()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val accounts: StateFlow<List<AccountEntity>> = repo.getAccounts()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val isAppLockEnabled: StateFlow<Boolean> = repo.isAppLockEnabled()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    // History Search and Filters
    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _selectedFilterCategory = MutableStateFlow<CategoryKey?>(null)
    val selectedFilterCategory: StateFlow<CategoryKey?> = _selectedFilterCategory.asStateFlow()

    private val _selectedFilterType = MutableStateFlow<TransactionType?>(null)
    val selectedFilterType: StateFlow<TransactionType?> = _selectedFilterType.asStateFlow()

    // Activity Screen active tab (0: Planned Bills, 1: Funds & Goals)
    private val _activityTabIndex = MutableStateFlow(0)
    val activityTabIndex: StateFlow<Int> = _activityTabIndex.asStateFlow()

    fun setActivityTabIndex(index: Int) {
        _activityTabIndex.value = index
    }

    val filteredTransactions: StateFlow<List<TransactionItem>> = combine(
        allTransactions,
        _searchQuery,
        _selectedFilterCategory,
        _selectedFilterType
    ) { txs, query, cat, type ->
        txs.filter { tx ->
            val matchesQuery = query.isBlank() ||
                    tx.note.contains(query, ignoreCase = true) ||
                    tx.subcategoryName.contains(query, ignoreCase = true) ||
                    tx.categoryKey?.displayName?.contains(query, ignoreCase = true) == true
            val matchesCat = cat == null || tx.categoryKey == cat
            val matchesType = type == null || tx.type == type
            matchesQuery && matchesCat && matchesType
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _snackbarMessage = MutableSharedFlow<String>()
    val snackbarMessage = _snackbarMessage.asSharedFlow()

    private var lastDeletedIds: Set<String> = emptySet()

    /** Runs a write and tells the user why it was rejected instead of crashing. */
    private fun launchReporting(action: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                action()
            } catch (e: BudgetRuleException) {
                _snackbarMessage.emit(e.message.orEmpty())
            }
        }
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun setFilterCategory(category: CategoryKey?) {
        _selectedFilterCategory.value = category
    }

    fun setFilterType(type: TransactionType?) {
        _selectedFilterType.value = type
    }

    /** [onResult] reports whether setup succeeded, so the screen only moves on when it did. */
    fun completeOnboarding(
        monthlySalaryPaise: Long,
        salaryDay: Int,
        startDateMillis: Long? = null,
        customCategorySplitsBps: Map<CategoryKey, Int>? = null,
        onResult: (Boolean) -> Unit = {}
    ) {
        viewModelScope.launch {
            try {
                repo.completeOnboarding(monthlySalaryPaise, salaryDay, customCategorySplitsBps, startDateMillis)
                onResult(true)
                _snackbarMessage.emit("Welcome to Arthly! First salary cycle started.")
            } catch (e: BudgetRuleException) {
                onResult(false)
                _snackbarMessage.emit(e.message.orEmpty())
            }
        }
    }

    suspend fun previewSalaryCredit(amountPaise: Long, dateMillis: Long?): SalaryPreview =
        repo.previewSalaryCredit(amountPaise, dateMillis)

    fun undoSalaryCredit() {
        launchReporting {
            repo.undoSalaryCredit()
            _snackbarMessage.emit("Salary credit undone.")
        }
    }

    /** The cycle, the salary and the ticked savings land together, or not at all. */
    fun creditSalary(amountPaise: Long, dateMillis: Long? = null, contributionFundIds: Set<String> = emptySet()) {
        launchReporting {
            repo.creditSalary(amountPaise, dateMillis, contributionFundIds)
            _snackbarMessage.emit("Salary credited! New cycle created.")
        }
    }

    fun addTransaction(
        type: TransactionType,
        amountPaise: Long,
        subcategoryId: String,
        accountId: String,
        status: TransactionStatus = TransactionStatus.PAID,
        dateMillis: Long = System.currentTimeMillis(),
        note: String = "",
        fundingSourceId: String? = null,
        plannedItemId: String? = null
    ) {
        viewModelScope.launch {
            try {
                repo.addTransaction(
                    type = type,
                    amountPaise = amountPaise,
                    subcategoryId = subcategoryId,
                    accountId = accountId,
                    status = status,
                    dateMillis = dateMillis,
                    note = note,
                    fundingSourceId = fundingSourceId,
                    plannedItemId = plannedItemId
                )
                _snackbarMessage.emit("Transaction recorded.")
            } catch (e: Exception) {
                _snackbarMessage.emit("Error: ${e.message}")
            }
        }
    }

    fun deleteTransactions(items: List<TransactionItem>) {
        launchReporting {
            val deleted = repo.deleteTransactions(items.map { it.id }.toSet())
            lastDeletedIds = deleted
            val kept = items.size - deleted.size
            val keptNote = if (kept > 0) " $kept salary or bill entries were kept." else ""
            _snackbarMessage.emit(
                if (deleted.isEmpty()) "Salary and bill entries can't be deleted here."
                else "${deleted.size} deleted.$keptNote $UNDO_HINT"
            )
        }
    }

    fun undoDelete() {
        val ids = lastDeletedIds
        if (ids.isEmpty()) return
        lastDeletedIds = emptySet()
        launchReporting {
            repo.restoreTransactions(ids)
            _snackbarMessage.emit("Restored.")
        }
    }

    fun moveMoney(
        fromSubcategoryId: String,
        toSubcategoryId: String,
        amountPaise: Long,
        reason: String
    ) {
        viewModelScope.launch {
            try {
                repo.moveMoney(fromSubcategoryId, toSubcategoryId, amountPaise, reason)
                _snackbarMessage.emit("Reallocated budget successfully.")
            } catch (e: Exception) {
                _snackbarMessage.emit("Reallocation failed: ${e.message}")
            }
        }
    }

    fun skipBill(billId: String) {
        launchReporting {
            repo.skipBill(billId)
            _snackbarMessage.emit("Bill skipped for this cycle.")
        }
    }

    fun addPlannedItem(
        name: String,
        amountPaise: Long,
        subcategoryId: String,
        dueDayOfMonth: Int,
        isAutoDebit: Boolean
    ) {
        launchReporting {
            repo.addPlannedItem(name, amountPaise, subcategoryId, dueDayOfMonth, isAutoDebit)
            _snackbarMessage.emit("Planned bill added.")
        }
    }

    fun updatePlannedItem(
        id: String,
        name: String,
        amountPaise: Long,
        subcategoryId: String,
        dueDayOfMonth: Int,
        isAutoDebit: Boolean
    ) {
        launchReporting {
            repo.updatePlannedItem(id, name, amountPaise, subcategoryId, dueDayOfMonth, isAutoDebit)
            _snackbarMessage.emit("Planned bill updated.")
        }
    }

    fun markBillPaid(billId: String, paidAmountPaise: Long? = null, accountId: String? = null) {
        launchReporting {
            repo.markBillPaid(billId, paidAmountPaise, accountId)
            _snackbarMessage.emit("Bill marked as paid.")
        }
    }

    fun markBillUnpaid(billId: String) {
        launchReporting {
            repo.markBillUnpaid(billId)
            _snackbarMessage.emit("Bill marked as unpaid.")
        }
    }

    fun addPlannedBillDirect(
        categoryKey: CategoryKey,
        name: String,
        amountPaise: Long,
        dueDayOfMonth: Int
    ) {
        viewModelScope.launch {
            try {
                repo.addPlannedBillDirect(categoryKey, name, amountPaise, dueDayOfMonth)
                _snackbarMessage.emit("Bill '$name' added under ${categoryKey.displayName}.")
            } catch (e: Exception) {
                _snackbarMessage.emit("Failed to add bill: ${e.message}")
            }
        }
    }

    fun updatePlannedBillDirect(
        id: String,
        categoryKey: CategoryKey,
        name: String,
        amountPaise: Long,
        dueDayOfMonth: Int
    ) {
        viewModelScope.launch {
            try {
                repo.updatePlannedBillDirect(id, categoryKey, name, amountPaise, dueDayOfMonth)
                _snackbarMessage.emit("Bill '$name' updated.")
            } catch (e: Exception) {
                _snackbarMessage.emit("Failed to update bill: ${e.message}")
            }
        }
    }

    fun addGoalDirect(
        categoryKey: CategoryKey,
        name: String,
        monthlyAmountPaise: Long,
        targetAmountPaise: Long?
    ) {
        viewModelScope.launch {
            try {
                repo.addGoalDirect(categoryKey, name, monthlyAmountPaise, targetAmountPaise)
                _snackbarMessage.emit("Goal '$name' added under ${categoryKey.displayName}.")
            } catch (e: Exception) {
                _snackbarMessage.emit("Failed to add goal: ${e.message}")
            }
        }
    }

    fun updateGoalDirect(
        id: String,
        categoryKey: CategoryKey,
        name: String,
        monthlyAmountPaise: Long,
        targetAmountPaise: Long?
    ) {
        viewModelScope.launch {
            try {
                repo.updateGoalDirect(id, categoryKey, name, monthlyAmountPaise, targetAmountPaise)
                _snackbarMessage.emit("Goal '$name' updated.")
            } catch (e: Exception) {
                _snackbarMessage.emit("Failed to update goal: ${e.message}")
            }
        }
    }

    fun addSubcategory(
        categoryKey: CategoryKey,
        name: String,
        allocatedPaise: Long = 0L,
        rolloverPolicy: RolloverPolicy = RolloverPolicy.RESET,
        isRecurring: Boolean = true,
        onCreated: ((subId: String) -> Unit)? = null
    ) {
        viewModelScope.launch {
            try {
                val newId = repo.addSubcategory(categoryKey, name, allocatedPaise, rolloverPolicy, isRecurring)
                onCreated?.invoke(newId)
                _snackbarMessage.emit("Subcategory '$name' added to ${categoryKey.displayName}.")
            } catch (e: Exception) {
                _snackbarMessage.emit("Failed to add subcategory: ${e.message}")
            }
        }
    }

    fun removeSubcategory(subcategoryId: String) {
        viewModelScope.launch {
            try {
                repo.removeSubcategory(subcategoryId)
                _snackbarMessage.emit("Subcategory removed.")
            } catch (e: Exception) {
                _snackbarMessage.emit("Failed to remove: ${e.message}")
            }
        }
    }

    fun addGoalOrReserve(
        name: String,
        monthlyAmountPaise: Long,
        targetAmountPaise: Long?,
        subcategoryId: String
    ) {
        viewModelScope.launch {
            try {
                repo.addGoalOrReserve(name, monthlyAmountPaise, targetAmountPaise, subcategoryId)
                _snackbarMessage.emit("Goal / Reserve added.")
            } catch (e: Exception) {
                _snackbarMessage.emit("Failed to add goal: ${e.message}")
            }
        }
    }

    fun removeGoalOrReserve(fundId: String) {
        launchReporting {
            repo.removeGoalOrReserve(fundId)
            _snackbarMessage.emit("Goal / Reserve removed.")
        }
    }

    fun markGoalPaid(fundId: String) {
        launchReporting {
            repo.markGoalPaid(fundId)
            _snackbarMessage.emit("Goal contribution marked as paid.")
        }
    }

    fun markGoalUnpaid(fundId: String) {
        launchReporting {
            repo.markGoalUnpaid(fundId)
            _snackbarMessage.emit("Goal contribution reverted.")
        }
    }

    fun updatePlanCategorySplits(splitsBps: Map<CategoryKey, Int>, applyNow: Boolean = false) {
        viewModelScope.launch {
            try {
                repo.updatePlanCategorySplits(splitsBps, applyNow)
                _snackbarMessage.emit(
                    if (applyNow) "Plan updated and applied to this cycle." else "Plan updated. It applies from your next salary."
                )
            } catch (e: Exception) {
                _snackbarMessage.emit("Failed to update split: ${e.message}")
            }
        }
    }

    fun deletePlannedItem(billId: String) {
        launchReporting {
            repo.deletePlannedItem(billId)
            _snackbarMessage.emit("Planned item removed.")
        }
    }

    fun recordContribution(fundId: String, amountPaise: Long, accountId: String) {
        launchReporting {
            repo.recordContribution(fundId, amountPaise, accountId)
            _snackbarMessage.emit("Contribution saved to fund.")
        }
    }

    fun recordWithdrawal(fundId: String, amountPaise: Long, accountId: String, reason: String) {
        launchReporting {
            repo.recordWithdrawal(fundId, amountPaise, accountId, reason)
            _snackbarMessage.emit("Withdrawal recorded.")
        }
    }

    fun addAccount(name: String, type: AccountType, initialBalancePaise: Long) {
        viewModelScope.launch {
            repo.addAccount(name, type, initialBalancePaise)
            _snackbarMessage.emit("Account added.")
        }
    }

    fun setAppLockEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repo.setAppLockEnabled(enabled)
            _snackbarMessage.emit(if (enabled) "App lock enabled." else "App lock disabled.")
        }
    }

    companion object {
        /** Messages ending with this get an Undo button. */
        const val UNDO_HINT = "Tap undo to restore."
    }

    fun exportCsv(onResult: (String) -> Unit) {
        viewModelScope.launch {
            val csv = repo.exportTransactionsCsv()
            onResult(csv)
        }
    }
}
