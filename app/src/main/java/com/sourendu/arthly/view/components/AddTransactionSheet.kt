package com.sourendu.arthly.view.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sourendu.arthly.model.domain.CategoryKey
import com.sourendu.arthly.model.domain.TransactionDraft

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddTransactionSheet(
    data: TransactionFormData,
    onDismiss: () -> Unit,
    onAddNewSubcategory: (CategoryKey, name: String, paise: Long, onCreated: (String) -> Unit) -> Unit,
    /** Saves unless an identical entry was just made and [force] is false. */
    onSave: (
        draft: TransactionDraft,
        force: Boolean,
        onSaved: () -> Unit,
        onDuplicate: () -> Unit,
        onRejected: (String) -> Unit
    ) -> Unit
) {
    val state = rememberTransactionFormState()
    var error by remember { mutableStateOf<String?>(null) }
    var duplicate by remember { mutableStateOf<TransactionDraft?>(null) }
    var saving by remember { mutableStateOf(false) }

    fun save(draft: TransactionDraft, force: Boolean) {
        saving = true
        error = null
        onSave(
            draft,
            force,
            onDismiss,
            { saving = false; duplicate = draft },
            // The snackbar is hidden behind the sheet, so the reason is shown here.
            { saving = false; error = it }
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Record", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close")
                }
            }

            TransactionForm(
                state = state,
                data = data,
                onCreateSubcategory = onAddNewSubcategory,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 8.dp)
            )

            // Pinned below the fields, so saving never needs a scroll.
            val problem = state.fundShortfall(data) ?: error
            if (problem != null) {
                Text(problem, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            val draft = state.draft(data)
            Button(
                onClick = { draft?.let { save(it, force = false) } },
                enabled = draft != null && state.fundShortfall(data) == null && !saving,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp)
                    .height(52.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text("Save", fontWeight = FontWeight.Bold)
            }
        }
    }

    duplicate?.let { draft ->
        AlertDialog(
            onDismissRequest = { duplicate = null },
            title = { Text("Add again?") },
            text = { Text("You recorded the same entry less than a minute ago.") },
            confirmButton = {
                TextButton(onClick = {
                    duplicate = null
                    save(draft, force = true)
                }) { Text("Add again") }
            },
            dismissButton = { TextButton(onClick = { duplicate = null }) { Text("Cancel") } }
        )
    }
}
