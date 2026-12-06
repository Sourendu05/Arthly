package com.sourendu.arthly.view.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.sourendu.arthly.model.domain.BudgetEngine
import com.sourendu.arthly.model.domain.CategoryKey
import com.sourendu.arthly.model.domain.Percent
import com.sourendu.arthly.ui.theme.SoftOverspend
import com.sourendu.arthly.ui.theme.SoftSuccess
import com.sourendu.arthly.ui.theme.getCategoryColor

/**
 * Percentages accept up to two decimals (12.5 is fine). Saved plans apply from the next salary;
 * the checkbox also rewrites the open cycle.
 */
@Composable
fun EditPlanSplitsDialog(
    initialSplitsBps: Map<CategoryKey, Int>,
    onDismiss: () -> Unit,
    onSaveSplits: (splitsBps: Map<CategoryKey, Int>, applyNow: Boolean) -> Unit
) {
    val splits = remember {
        mutableStateMapOf<CategoryKey, String>().apply {
            CategoryKey.entries.forEach { cat ->
                put(cat, Percent.format(initialSplitsBps[cat] ?: cat.defaultSplitBps))
            }
        }
    }
    var applyNow by remember { mutableStateOf(false) }

    val parsed = CategoryKey.entries.associateWith { Percent.parseToBps(splits[it].orEmpty()) }
    val totalBps = parsed.values.sumOf { it ?: 0 }
    val allValid = parsed.values.none { it == null }
    val isValid = allValid && totalBps == BudgetEngine.TOTAL_BPS

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Customize 5-Bucket Split",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Assign percentages of your salary to each bucket. Total must equal 100%.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                // Total indicator pill
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (isValid) SoftSuccess.copy(alpha = 0.15f) else SoftOverspend.copy(alpha = 0.15f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = when {
                            !allValid -> "Enter each share as a number, like 12 or 12.5"
                            isValid -> "Total: 100% ✓"
                            else -> "Total: ${Percent.format(totalBps)}% (Must equal 100%)"
                        },
                        color = if (isValid) SoftSuccess else SoftOverspend,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }

                CategoryKey.entries.forEach { cat ->
                    val catColor = getCategoryColor(cat)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(catColor)
                            )
                            Text(
                                text = cat.displayName,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        OutlinedTextField(
                            value = splits[cat].orEmpty(),
                            onValueChange = { input ->
                                splits[cat] = input.filter { it.isDigit() || it == '.' }.take(6)
                            },
                            singleLine = true,
                            isError = parsed[cat] == null,
                            suffix = { Text("%") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                            modifier = Modifier.width(110.dp),
                            shape = RoundedCornerShape(10.dp)
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Checkbox(checked = applyNow, onCheckedChange = { applyNow = it })
                    Column {
                        Text("Also apply to this cycle", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = if (applyNow) "This cycle's budgets change right away." else "Otherwise it applies from your next salary.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (isValid) {
                        onSaveSplits(parsed.mapValues { it.value ?: 0 }, applyNow)
                        onDismiss()
                    }
                },
                enabled = isValid,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary
                )
            ) {
                Text("Save Split")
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
