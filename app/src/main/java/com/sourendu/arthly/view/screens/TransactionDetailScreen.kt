package com.sourendu.arthly.view.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sourendu.arthly.model.domain.TransactionDraft
import com.sourendu.arthly.model.domain.TransactionItem
import com.sourendu.arthly.model.domain.TransactionKind
import com.sourendu.arthly.model.domain.toFormattedRupees
import com.sourendu.arthly.view.components.Formats
import com.sourendu.arthly.view.components.TransactionForm
import com.sourendu.arthly.view.components.rememberTransactionFormState
import com.sourendu.arthly.view.components.statusLabel
import com.sourendu.arthly.view.components.title
import com.sourendu.arthly.viewmodel.TransactionDetailUiState

@Composable
fun TransactionDetailScreen(
    state: TransactionDetailUiState,
    onSave: (TransactionDraft) -> Unit,
    onDelete: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxSize()) {
        ScreenHeader(title = "Transaction", onBack = onBack)

        val item = state.item
        when {
            state.isLoading -> Unit
            item == null -> Text("This entry was deleted.", modifier = Modifier.padding(24.dp))
            // Salary and bill rows are owned by the app; they have their own undo.
            item.kind != TransactionKind.USER -> ReadOnlyEntry(item, state)
            else -> EditableEntry(item, state, onSave, onDelete)
        }
    }
}

@Composable
private fun EditableEntry(
    item: TransactionItem,
    state: TransactionDetailUiState,
    onSave: (TransactionDraft) -> Unit,
    onDelete: () -> Unit
) {
    val form = rememberTransactionFormState(item)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (state.isCycleClosed) {
            Text(
                "This entry is in a closed cycle. Changes are logged, and money already carried forward " +
                    "from that cycle stays as it was.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        TransactionForm(state = form, data = state.data, showStatus = true, optionsInitiallyOpen = true)

        val draft = form.draft(state.data)
        Button(
            onClick = { draft?.let(onSave) },
            enabled = draft != null,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(14.dp)
        ) { Text("Save changes", fontWeight = FontWeight.Bold) }
        TextButton(onClick = onDelete, modifier = Modifier.fillMaxWidth()) {
            Text("Delete", color = MaterialTheme.colorScheme.error)
        }
        EditLog(state)
    }
}

@Composable
private fun ReadOnlyEntry(item: TransactionItem, state: TransactionDetailUiState) {
    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(item.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text(item.amountPaise.toFormattedRupees(), style = MaterialTheme.typography.headlineMedium)
        listOfNotNull(
            item.categoryKey?.displayName,
            item.subcategoryName,
            item.accountName,
            Formats.date(item.dateMillis),
            statusLabel(item.status) ?: "Paid"
        ).forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
        Text(
            when (item.kind) {
                TransactionKind.SALARY -> "To change a salary credit, undo it from Home within 24 hours."
                TransactionKind.PLANNED -> "Pay, skip or edit this bill from the Activity tab."
                else -> "This was recorded automatically when a cycle closed."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        EditLog(state)
    }
}

@Composable
private fun EditLog(state: TransactionDetailUiState) {
    if (state.edits.isEmpty()) return
    Text("Edit log", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
    state.edits.forEach { edit ->
        Column {
            Text(Formats.dateTime(edit.editedAtMillis), style = MaterialTheme.typography.labelMedium)
            Text(
                edit.summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
