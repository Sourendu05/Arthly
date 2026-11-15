package com.sourendu.arthly.view.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sourendu.arthly.model.domain.CategoryKey
import com.sourendu.arthly.ui.theme.SoftOverspend
import com.sourendu.arthly.ui.theme.SoftSuccess
import com.sourendu.arthly.ui.theme.getCategoryColor

@Composable
fun EditPlanSplitsDialog(
    initialSplitsBps: Map<CategoryKey, Int>,
    onDismiss: () -> Unit,
    onSaveSplits: (Map<CategoryKey, Int>) -> Unit
) {
    val splits = remember {
        mutableStateMapOf<CategoryKey, String>().apply {
            CategoryKey.entries.forEach { cat ->
                val currentBps = initialSplitsBps[cat] ?: cat.defaultSplitBps
                put(cat, (currentBps / 100).toString())
            }
        }
    }

    val totalPercent = splits.values.sumOf { it.toIntOrNull() ?: 0 }
    val isValid = totalPercent == 100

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
                        text = if (isValid) "Total: 100% ✓" else "Total: $totalPercent% (Must equal 100%)",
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
                            value = splits[cat] ?: "",
                            onValueChange = { input ->
                                val clean = input.filter { it.isDigit() }.take(3)
                                splits[cat] = clean
                            },
                            singleLine = true,
                            suffix = { Text("%") },
                            modifier = Modifier.size(width = 90.dp, height = 54.dp),
                            shape = RoundedCornerShape(10.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (isValid) {
                        val resultBps = CategoryKey.entries.associateWith {
                            (splits[it]?.toIntOrNull() ?: 0) * 100
                        }
                        onSaveSplits(resultBps)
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
