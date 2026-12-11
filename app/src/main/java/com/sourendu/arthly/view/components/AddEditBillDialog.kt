package com.sourendu.arthly.view.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import com.sourendu.arthly.model.domain.BillItem
import com.sourendu.arthly.model.domain.CategoryBehaviour
import com.sourendu.arthly.model.domain.CategoryKey
import com.sourendu.arthly.model.domain.CategorySummary
import com.sourendu.arthly.model.domain.toFormattedRupees
import com.sourendu.arthly.ui.theme.SoftWarning
import com.sourendu.arthly.ui.theme.getCategoryColor

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AddEditBillDialog(
    initialBill: BillItem? = null,
    categories: List<CategorySummary>,
    onDismiss: () -> Unit,
    onSave: (id: String?, categoryKey: CategoryKey, name: String, amountPaise: Long, dueDayOfMonth: Int) -> Unit
) {
    var selectedCategoryKey by remember {
        mutableStateOf(initialBill?.categoryKey ?: CategoryKey.COMMITMENTS)
    }
    var name by remember { mutableStateOf(initialBill?.name ?: "") }
    var amountText by remember {
        mutableStateOf(AmountInput.fromPaise(initialBill?.amountPaise ?: 0L))
    }
    var dueDayText by remember {
        mutableStateOf(if (initialBill != null) initialBill.dueDayOfMonth.toString() else "1")
    }

    val summary = categories.firstOrNull { it.key == selectedCategoryKey }
    val ownAmount = initialBill?.takeIf { it.categoryKey == selectedCategoryKey }?.amountPaise ?: 0L
    // A bill's budget comes out of General, so that is the hard limit.
    val unbudgeted = (summary?.subcategories?.firstOrNull { it.isGeneral }?.allocatedPaise ?: 0L) + ownAmount
    val left = (summary?.leftPaise ?: 0L) + ownAmount

    val amountPaise = AmountInput.toPaise(amountText)
    val exceedsBudget = summary != null && amountPaise > unbudgeted && amountPaise > ownAmount
    val exceedsLeft = !exceedsBudget && amountPaise > left
    // Bills are for spending; an older bill elsewhere keeps its category.
    val choices = CategoryKey.entries.filter {
        it.behaviour == CategoryBehaviour.SPEND || it == initialBill?.categoryKey
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (initialBill == null) "Add Planned Bill" else "Edit Planned Bill",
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
                        choices.forEach { catKey ->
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

                // 2. Bill Name (Auto-creates subcategory)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Bill Name") },
                        placeholder = { Text("e.g. WiFi, Electricity, House Rent") },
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

                // 3. Amount with Left Budget Validation (Requirement 6)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    OutlinedTextField(
                        value = amountText,
                        onValueChange = { amountText = AmountInput.accept(amountText, it) },
                        label = { Text("Monthly Amount (₹)") },
                        placeholder = { Text("e.g. 1500") },
                        singleLine = true,
                        isError = exceedsBudget,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    )
                    if (exceedsBudget) {
                        Text(
                            text = "Only ${unbudgeted.toFormattedRupees()} of this category is unbudgeted. " +
                                "Lower another subcategory first.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    } else if (exceedsLeft) {
                        Text(
                            text = "More than the ${left.toFormattedRupees()} left, so " +
                                "${selectedCategoryKey.displayName} will show as overspent.",
                            style = MaterialTheme.typography.labelSmall,
                            color = SoftWarning
                        )
                    }
                }

                // 4. Billing Day
                OutlinedTextField(
                    value = dueDayText,
                    onValueChange = { input ->
                        val clean = input.filter { it.isDigit() }.take(2)
                        dueDayText = clean
                    },
                    label = { Text("Billing Day of Month (1 - 31)") },
                    placeholder = { Text("e.g. 5") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )
            }
        },
        confirmButton = {
            val day = dueDayText.toIntOrNull()?.coerceIn(1, 31) ?: 1
            val isValid = name.isNotBlank() && amountPaise > 0 && !exceedsBudget

            Button(
                onClick = {
                    if (isValid) {
                        onSave(initialBill?.id, selectedCategoryKey, name.trim(), amountPaise, day)
                        onDismiss()
                    }
                },
                enabled = isValid,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
            ) {
                Text(if (initialBill == null) "Add Bill" else "Save Changes")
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
