package com.sourendu.arthly.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sourendu.arthly.model.domain.CategoryKey
import com.sourendu.arthly.model.domain.TransactionItem
import com.sourendu.arthly.model.domain.repository.LedgerRepository
import com.sourendu.arthly.model.domain.usecase.DeleteTransactions
import com.sourendu.arthly.model.domain.usecase.Outcome
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class TransactionsUiState(
    /** What the search and category filter leave. */
    val transactions: List<TransactionItem> = emptyList(),
    val searchQuery: String = "",
    val selectedCategory: CategoryKey? = null
)

@HiltViewModel
class TransactionsViewModel @Inject constructor(
    ledger: LedgerRepository,
    private val deleteTransactions: DeleteTransactions,
    private val eventBus: UiEventBus
) : ViewModel() {

    private val searchQuery = MutableStateFlow("")
    private val selectedCategory = MutableStateFlow<CategoryKey?>(null)

    val uiState: StateFlow<TransactionsUiState> = combine(
        ledger.getAllTransactions(),
        searchQuery,
        selectedCategory
    ) { all, query, category ->
        TransactionsUiState(all.filter { it.matches(query, category) }, query, category)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), TransactionsUiState())

    fun setSearchQuery(query: String) {
        searchQuery.value = query
    }

    fun setCategory(category: CategoryKey?) {
        selectedCategory.value = category
    }

    fun delete(items: List<TransactionItem>) {
        viewModelScope.launch {
            when (val outcome = deleteTransactions(items.map { it.id }.toSet())) {
                is Outcome.Success -> eventBus.send(deletedEvent(requested = items.size, deleted = outcome.value))
                else -> eventBus.report(outcome)
            }
        }
    }

    private fun deletedEvent(requested: Int, deleted: Set<String>): UiEvent {
        if (deleted.isEmpty()) return UiEvent.Message("Salary and bill entries can't be deleted here.")
        val kept = requested - deleted.size
        val keptNote = if (kept > 0) " $kept salary or bill entries were kept." else ""
        return UiEvent.TransactionsDeleted("${deleted.size} deleted.$keptNote", deleted)
    }

    private fun TransactionItem.matches(query: String, category: CategoryKey?): Boolean {
        val matchesQuery = query.isBlank() ||
            note.contains(query, ignoreCase = true) ||
            subcategoryName.contains(query, ignoreCase = true) ||
            categoryKey?.displayName?.contains(query, ignoreCase = true) == true
        return matchesQuery && (category == null || categoryKey == category)
    }
}
