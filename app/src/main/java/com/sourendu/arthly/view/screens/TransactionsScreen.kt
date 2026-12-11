package com.sourendu.arthly.view.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.sourendu.arthly.model.domain.CategoryKey
import com.sourendu.arthly.model.domain.TransactionItem
import com.sourendu.arthly.model.domain.TransactionStatus
import com.sourendu.arthly.model.domain.TransactionType
import com.sourendu.arthly.model.domain.toFormattedRupees
import com.sourendu.arthly.view.components.Formats
import com.sourendu.arthly.view.components.TransactionRow
import com.sourendu.arthly.viewmodel.HistoryFilter
import com.sourendu.arthly.viewmodel.TransactionsUiState

private val typeNames = mapOf(
    TransactionType.EXPENSE to "Expense",
    TransactionType.REFUND to "Refund",
    TransactionType.INCOME to "Income",
    TransactionType.CONTRIBUTION to "Saved",
    TransactionType.WITHDRAWAL to "Withdrawal"
)

@Composable
fun TransactionsScreen(
    state: TransactionsUiState,
    onFilterChange: (HistoryFilter) -> Unit,
    onSelectCycle: (cycleId: String) -> Unit,
    onOpen: (id: String) -> Unit,
    onDeleteTransactions: (List<TransactionItem>) -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedIds by remember(state.selectedCycleId) { mutableStateOf<Set<String>>(emptySet()) }
    var confirmDelete by remember { mutableStateOf(false) }
    // Only what is on screen can be selected, so a filter never hides something about to be deleted.
    val visibleIds = state.transactions.map { it.id }.toSet()
    val selected = selectedIds intersect visibleIds
    val isSelectionMode = selected.isNotEmpty()
    val filter = state.filter
    val days = remember(state.transactions) {
        state.transactions.groupBy { Formats.localDate(it.dateMillis) }.toList()
    }

    BackHandler(enabled = isSelectionMode) { selectedIds = emptySet() }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(if (selected.size == 1) "Delete transaction?" else "Delete ${selected.size} transactions?") },
            text = { Text("Salary and bill entries are kept.") },
            confirmButton = {
                TextButton(onClick = {
                    val toDelete = state.transactions.filter { it.id in selected }
                    confirmDelete = false
                    selectedIds = emptySet()
                    onDeleteTransactions(toDelete)
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } }
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (isSelectionMode) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { selectedIds = emptySet() }) {
                        Icon(Icons.Default.Close, contentDescription = "Close selection")
                    }
                    Text(
                        "${selected.size} selected",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = {
                        selectedIds = if (selected.size == visibleIds.size) emptySet() else visibleIds
                    }) { Text(if (selected.size == visibleIds.size) "Deselect all" else "Select all") }
                    IconButton(onClick = { confirmDelete = true }) {
                        Icon(
                            Icons.Default.DeleteOutline,
                            contentDescription = "Delete selected",
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("History", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "${state.spentPaise.toFormattedRupees()} spent this cycle",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                CycleSwitcher(state, onSelectCycle)
            }
        }

        OutlinedTextField(
            value = filter.query,
            onValueChange = { onFilterChange(filter.copy(query = it)) },
            placeholder = { Text("Search transactions") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = {
                if (filter.query.isNotEmpty()) {
                    IconButton(onClick = { onFilterChange(filter.copy(query = "")) }) {
                        Icon(Icons.Default.Close, contentDescription = "Clear")
                    }
                }
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp)
        )

        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                FilterChip(
                    selected = filter.category == null,
                    onClick = { onFilterChange(filter.copy(category = null)) },
                    label = { Text("All categories") }
                )
            }
            items(CategoryKey.entries) { category ->
                FilterChip(
                    selected = filter.category == category,
                    onClick = {
                        onFilterChange(filter.copy(category = category.takeIf { filter.category != it }))
                    },
                    label = { Text(category.displayName) }
                )
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(typeNames.keys.toList()) { type ->
                FilterChip(
                    selected = filter.type == type,
                    onClick = { onFilterChange(filter.copy(type = type.takeIf { filter.type != it })) },
                    label = { Text(typeNames.getValue(type)) }
                )
            }
            items(TransactionStatus.entries) { status ->
                FilterChip(
                    selected = filter.status == status,
                    onClick = { onFilterChange(filter.copy(status = status.takeIf { filter.status != it })) },
                    label = { Text(status.name.lowercase().replaceFirstChar(Char::uppercase)) }
                )
            }
        }

        if (state.transactions.isEmpty()) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Text(
                    if (filter.isActive) "No matching transactions" else "No transactions in this cycle yet",
                    style = MaterialTheme.typography.titleMedium
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                days.forEach { (day, entries) ->
                    item(key = day.toString()) {
                        Text(
                            Formats.dayLabel(day),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    items(entries, key = { it.id }) { item ->
                        val isSelected = item.id in selected
                        TransactionRow(
                            item = item,
                            subtitle = listOfNotNull(
                                item.categoryKey?.displayName,
                                item.subcategoryName,
                                item.accountName
                            ).joinToString(" • "),
                            onClick = {
                                if (isSelectionMode) {
                                    selectedIds = if (isSelected) selected - item.id else selected + item.id
                                } else {
                                    onOpen(item.id)
                                }
                            },
                            onLongClick = { selectedIds = selected + item.id },
                            isSelected = if (isSelectionMode) isSelected else null
                        )
                    }
                }
                item { Spacer(Modifier.height(72.dp)) }
            }
        }
    }
}

@Composable
private fun CycleSwitcher(state: TransactionsUiState, onSelectCycle: (String) -> Unit) {
    val current = state.cycles.firstOrNull { it.id == state.selectedCycleId } ?: return
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }, shape = RoundedCornerShape(12.dp)) {
            Text(current.name, style = MaterialTheme.typography.labelMedium)
            Icon(Icons.Default.ArrowDropDown, contentDescription = "Change cycle", modifier = Modifier.size(18.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            state.cycles.forEach { cycle ->
                DropdownMenuItem(
                    text = { Text(if (cycle.isClosed) cycle.name else "${cycle.name} (current)") },
                    onClick = {
                        open = false
                        onSelectCycle(cycle.id)
                    }
                )
            }
        }
    }
}
