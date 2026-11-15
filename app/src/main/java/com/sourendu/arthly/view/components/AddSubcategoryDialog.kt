package com.sourendu.arthly.view.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sourendu.arthly.model.domain.CategoryKey
import com.sourendu.arthly.model.domain.Money
import com.sourendu.arthly.model.domain.RolloverPolicy

@Composable
fun AddSubcategoryDialog(
    categoryKey: CategoryKey,
    categoryAllocationPaise: Long,
    onDismiss: () -> Unit,
    onConfirm: (name: String, plannedPaise: Long, rolloverPolicy: RolloverPolicy) -> Unit
) {
    var nameInput by remember { mutableStateOf("") }
    var amountInput by remember { mutableStateOf("") }
    var percentInput by remember { mutableStateOf("") }

    val catTotalPaise = if (categoryAllocationPaise > 0) categoryAllocationPaise else 1L

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Add to ${categoryKey.displayName}",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = "${categoryKey.displayName} budget: ${Money.format(categoryAllocationPaise)} (100% of category)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold
                )

                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    label = { Text("Subcategory Name") },
                    placeholder = { Text("e.g. WiFi, Gym, Netflix, SIP") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Amount Field
                    OutlinedTextField(
                        value = amountInput,
                        onValueChange = { input ->
                            val clean = input.filter { it.isDigit() }
                            amountInput = clean
                            val paise = (clean.toLongOrNull() ?: 0L) * 100L
                            val pct = if (catTotalPaise > 0) ((paise.toDouble() / catTotalPaise) * 100).toInt() else 0
                            percentInput = if (clean.isEmpty()) "" else pct.coerceIn(0, 100).toString()
                        },
                        label = { Text("Budget (₹)") },
                        placeholder = { Text("0") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    )

                    // Percentage Field (0 - 100% of category)
                    OutlinedTextField(
                        value = percentInput,
                        onValueChange = { input ->
                            val clean = input.filter { it.isDigit() }.take(3)
                            percentInput = clean
                            val pct = clean.toIntOrNull()?.coerceIn(0, 100) ?: 0
                            val paise = (catTotalPaise * pct) / 100
                            amountInput = if (clean.isEmpty()) "" else (paise / 100L).toString()
                        },
                        label = { Text("Share (%)") },
                        placeholder = { Text("0") },
                        suffix = { Text("%") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (nameInput.isNotBlank()) {
                        val paise = (amountInput.toLongOrNull() ?: 0L) * 100L
                        onConfirm(nameInput.trim(), paise, RolloverPolicy.RESET)
                        onDismiss()
                    }
                },
                enabled = nameInput.isNotBlank(),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary
                )
            ) {
                Text("Add Subcategory")
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = onDismiss,
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("Cancel")
            }
        }
    )
}
