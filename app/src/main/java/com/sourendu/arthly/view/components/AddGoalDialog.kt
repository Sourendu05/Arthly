package com.sourendu.arthly.view.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.sourendu.arthly.model.domain.AmountInput
import com.sourendu.arthly.model.domain.CategoryBehaviour
import com.sourendu.arthly.model.domain.CategoryKey
import com.sourendu.arthly.model.domain.CategorySummary
import com.sourendu.arthly.model.domain.FundSummary
import com.sourendu.arthly.model.domain.toFormattedRupees
import com.sourendu.arthly.ui.theme.getCategoryColor
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AddGoalDialog(
    initialGoal: FundSummary? = null,
    categories: List<CategorySummary>,
    onDismiss: () -> Unit,
    onSave: (id: String?, categoryKey: CategoryKey, name: String, monthlyContributionPaise: Long, targetAmountPaise: Long?) -> Unit
) {
    var selectedCategoryKey by remember {
        mutableStateOf(initialGoal?.categoryKey ?: CategoryKey.WEALTH_BUILDING)
    }
    var name by remember { mutableStateOf(initialGoal?.name ?: "") }
    var monthlyText by remember {
        mutableStateOf(AmountInput.fromPaise(initialGoal?.monthlyContributionPaise ?: 0L))
    }

    var targetAmountText by remember {
        mutableStateOf(AmountInput.fromPaise(initialGoal?.targetAmountPaise ?: 0L))
    }
    var targetMonthsText by remember {
        val monthly = initialGoal?.monthlyContributionPaise ?: 0L
        val target = initialGoal?.targetAmountPaise ?: 0L
        val months = if (monthly > 0) (target + monthly - 1) / monthly else 0L
        mutableStateOf(if (months > 0) months.toString() else "")
    }

    // Active edit focus: true = user is typing amount, false = user is typing months
    var isEditingAmount by remember { mutableStateOf(true) }

    val monthlyPaise = AmountInput.toPaise(monthlyText)

    // Date computation
    val completionDateStr = remember(targetMonthsText) {
        val months = targetMonthsText.toIntOrNull() ?: 0
        if (months in 1..1200) {
            LocalDate.now().plusMonths(months.toLong()).format(DateTimeFormatter.ofPattern("MMM yyyy"))
        } else null
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (initialGoal == null) "Add Goal / Reserve Fund" else "Edit Goal / Reserve",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // 1. Category Selector at Top
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "1. Select Category",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // Goals save money up; an older goal elsewhere keeps its category.
                        CategoryKey.entries.filter {
                            it.behaviour != CategoryBehaviour.SPEND || it == initialGoal?.categoryKey
                        }.forEach { catKey ->
                            val isSelected = selectedCategoryKey == catKey
                            val catColor = getCategoryColor(catKey)
                            val catSummary = categories.firstOrNull { it.key == catKey }
                            val leftText = catSummary?.leftPaise?.toFormattedRupees() ?: "₹0"

                            FilterChip(
                                selected = isSelected,
                                onClick = { selectedCategoryKey = catKey },
                                label = {
                                    Column(modifier = Modifier.padding(vertical = 2.dp)) {
                                        Text(
                                            text = catKey.displayName,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                        )
                                        Text(
                                            text = "Left: $leftText",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (isSelected) catColor else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                },
                                leadingIcon = {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(catColor)
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = catColor.copy(alpha = 0.15f),
                                    selectedLabelColor = catColor
                                )
                            )
                        }
                    }
                }

                // 2. Goal Name
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Goal or Fund Name") },
                        placeholder = { Text("e.g. Emergency Fund, Gold SIP, MacBook") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Next),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    )
                    Text(
                        text = "Added as a subcategory under ${selectedCategoryKey.displayName}.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // 3. Monthly Contribution
                OutlinedTextField(
                    value = monthlyText,
                    onValueChange = { input ->
                        monthlyText = AmountInput.accept(monthlyText, input)
                        val m = AmountInput.toPaise(monthlyText)
                        if (m > 0) {
                            if (isEditingAmount) {
                                val target = AmountInput.toPaise(targetAmountText)
                                if (target > 0) targetMonthsText = ((target + m - 1) / m).toString()
                            } else {
                                val months = targetMonthsText.toLongOrNull() ?: 0L
                                if (months > 0) targetAmountText = AmountInput.fromPaise(months * m)
                            }
                        }
                    },
                    label = { Text("Monthly Contribution (₹)") },
                    placeholder = { Text("e.g. 5000") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )

                // 4. Side-by-side Target Amount & Target Months (Requirement 7)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Target Goal (Enter either Amount or Duration)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = targetAmountText,
                            onValueChange = { input ->
                                isEditingAmount = true
                                targetAmountText = AmountInput.accept(targetAmountText, input)
                                val target = AmountInput.toPaise(targetAmountText)
                                if (monthlyPaise > 0 && target > 0) {
                                    targetMonthsText = ((target + monthlyPaise - 1) / monthlyPaise).toString()
                                } else if (target == 0L) {
                                    targetMonthsText = ""
                                }
                            },
                            label = { Text("Target (₹)") },
                            placeholder = { Text("e.g. 60000") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        )

                        OutlinedTextField(
                            value = targetMonthsText,
                            onValueChange = { input ->
                                isEditingAmount = false
                                targetMonthsText = input.filter { it.isDigit() }.take(3)
                                val months = targetMonthsText.toLongOrNull() ?: 0L
                                if (monthlyPaise > 0 && months > 0) {
                                    targetAmountText = AmountInput.fromPaise(months * monthlyPaise)
                                } else if (months == 0L) {
                                    targetAmountText = ""
                                }
                            },
                            label = { Text("Duration (Months)") },
                            placeholder = { Text("e.g. 12") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        )
                    }

                    if (completionDateStr != null) {
                        Text(
                            text = "Estimated completion: $completionDateStr (${targetMonthsText} months)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        },
        confirmButton = {
            val targetPaise = AmountInput.toPaise(targetAmountText).takeIf { it > 0 }
            val isValid = name.isNotBlank() && monthlyPaise > 0

            Button(
                onClick = {
                    if (isValid) {
                        onSave(initialGoal?.id, selectedCategoryKey, name.trim(), monthlyPaise, targetPaise)
                        onDismiss()
                    }
                },
                enabled = isValid,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
            ) {
                Text(if (initialGoal == null) "Add Goal" else "Save Changes")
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
