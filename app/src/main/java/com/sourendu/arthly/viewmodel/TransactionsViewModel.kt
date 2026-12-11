package com.sourendu.arthly.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sourendu.arthly.model.domain.CategoryKey
import com.sourendu.arthly.model.domain.CycleInfo
import com.sourendu.arthly.model.domain.TransactionItem
import com.sourendu.arthly.model.domain.TransactionStatus
import com.sourendu.arthly.model.domain.TransactionType
import com.sourendu.arthly.model.domain.repository.LedgerRepository
import com.sourendu.arthly.model.domain.usecase.DeleteTransactions
import com.sourendu.arthly.model.domain.usecase.Outcome
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class HistoryFilter(
    val query: String = "",
    val category: CategoryKey? = null,
    val type: TransactionType? = null,
    val status: TransactionStatus? = null
) {
    val isActive: Boolean get() = query.isNotBlank() || category != null || type != null || status != null

    fun matches(item: TransactionItem): Boolean {
        val matchesQuery = query.isBlank() ||
            item.note.contains(query, ignoreCase = true) ||
            item.subcategoryName.contains(query, ignoreCase = true) ||
            item.categoryKey?.displayName?.contains(query, ignoreCase = true) == true
        return matchesQuery &&
            (category == null || item.categoryKey == category) &&
            (type == null || item.type == type) &&
            (status == null || item.status == status)
    }
}

data class TransactionsUiState(
    /** The selected cycle's entries that pass the filter, newest first. */
    val transactions: List<TransactionItem> = emptyList(),
    val filter: HistoryFilter = HistoryFilter(),
    /** Newest first. */
    val cycles: List<CycleInfo> = emptyList(),
    val selectedCycleId: String? = null,
    /** Money spent from the selected cycle's budgets: paid expenses less refunds. */
    val spentPaise: Long = 0L
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class TransactionsViewModel @Inject constructor(
    ledger: LedgerRepository,
    private val deleteTransactions: DeleteTransactions,
    private val eventBus: UiEventBus
) : ViewModel() {

    private val filter = MutableStateFlow(HistoryFilter())

    /** Null follows the newest cycle, so a salary credit moves the screen along with it. */
    private val pickedCycleId = MutableStateFlow<String?>(null)

    private val cycles = ledger.getCycles()

    private val selectedCycleId = combine(cycles, pickedCycleId) { all, picked ->
        all.firstOrNull { it.id == picked }?.id ?: all.firstOrNull()?.id
    }.distinctUntilChanged()

    private val rows = selectedCycleId.flatMapLatest { id ->
        if (id == null) flowOf(null to emptyList())
        else ledger.getCycleTransactions(id).map { id to it }
    }

    val uiState: StateFlow<TransactionsUiState> = combine(rows, cycles, filter) { (cycleId, all), cycleList, current ->
        TransactionsUiState(
            transactions = all.filter(current::matches),
            filter = current,
            cycles = cycleList,
            selectedCycleId = cycleId,
            spentPaise = all
                .filter { it.status == TransactionStatus.PAID && !it.isFundFunded }
                .sumOf {
                    when (it.type) {
                        TransactionType.EXPENSE -> it.amountPaise
                        TransactionType.REFUND -> -it.amountPaise
                        else -> 0L
                    }
                }
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), TransactionsUiState())

    fun setFilter(value: HistoryFilter) {
        filter.value = value
    }

    fun setSearchQuery(query: String) {
        filter.value = filter.value.copy(query = query)
    }

    fun selectCycle(cycleId: String) {
        // Picking the newest goes back to following it.
        pickedCycleId.value = cycleId.takeIf { it != uiState.value.cycles.firstOrNull()?.id }
    }

    fun delete(items: List<TransactionItem>) {
        viewModelScope.launch {
            when (val outcome = deleteTransactions(items.map { it.id }.toSet())) {
                is Outcome.Success -> eventBus.send(deletedEvent(requested = items.size, deleted = outcome.value))
                else -> eventBus.report(outcome)
            }
        }
    }
}

internal fun deletedEvent(requested: Int, deleted: Set<String>): UiEvent {
    if (deleted.isEmpty()) return UiEvent.Message("Salary and bill entries can't be deleted here.")
    val kept = requested - deleted.size
    val keptNote = if (kept > 0) " $kept salary or bill entries were kept." else ""
    return UiEvent.TransactionsDeleted("${deleted.size} deleted.$keptNote", deleted)
}
