package com.sourendu.arthly.view.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.sourendu.arthly.model.domain.AmountInput
import com.sourendu.arthly.model.domain.CategorySummary
import com.sourendu.arthly.model.domain.SubcategorySummary
import com.sourendu.arthly.model.domain.toFormattedRupees
import java.math.BigDecimal

/** A subcategory's budget, typed as rupees or as a share of its category. */
@Composable
fun EditBudgetDialog(
    category: CategorySummary,
    sub: SubcategorySummary,
    onSave: (paise: Long) -> Unit,
    /** Null when this subcategory can't be removed. */
    onRemove: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    var asPercent by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf(AmountInput.fromPaise(sub.allocatedPaise)) }
    val total = category.allocatedPaise

    // Percent is exact decimal arithmetic, then floored to whole paise.
    val paise: Long? = if (asPercent) {
        text.toBigDecimalOrNull()?.takeIf { it >= BigDecimal.ZERO && it <= BigDecimal(100) }
            ?.multiply(BigDecimal(total))?.divide(BigDecimal(100))?.toLong()
    } else {
        if (text.isEmpty()) 0L else AmountInput.toPaise(text)
    }
    val room = (category.subcategories.firstOrNull { it.isGeneral }?.allocatedPaise ?: 0L) + sub.allocatedPaise

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(sub.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !asPercent,
                        onClick = {
                            if (asPercent) {
                                text = AmountInput.fromPaise(paise ?: sub.allocatedPaise)
                                asPercent = false
                            }
                        },
                        label = { Text("₹") }
                    )
                    FilterChip(
                        selected = asPercent,
                        onClick = {
                            if (!asPercent) {
                                text = if (total > 0) {
                                    String.format(java.util.Locale.US, "%.1f", (paise ?: 0L) * 100.0 / total)
                                } else ""
                                asPercent = true
                            }
                        },
                        label = { Text("% of ${category.key.displayName}") }
                    )
                }
                OutlinedTextField(
                    value = text,
                    onValueChange = { input ->
                        text = if (asPercent) input.filter { it.isDigit() || it == '.' }.take(5)
                        else AmountInput.accept(text, input)
                    },
                    label = { Text(if (asPercent) "Percent" else "Budget (₹)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                val tooMuch = paise != null && paise > room && paise > sub.allocatedPaise
                Text(
                    text = when {
                        tooMuch -> "Only ${room.toFormattedRupees()} is available."
                        paise == null -> "Enter a number up to 100."
                        else -> "${paise.toFormattedRupees()} • ${(room - paise).toFormattedRupees()} stays unbudgeted"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (tooMuch || paise == null) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (onRemove != null) {
                    TextButton(onClick = {
                        onRemove()
                        onDismiss()
                    }) { Text("Remove subcategory", color = MaterialTheme.colorScheme.error) }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    paise?.let(onSave)
                    onDismiss()
                },
                enabled = paise != null && (paise <= room || paise <= sub.allocatedPaise)
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
