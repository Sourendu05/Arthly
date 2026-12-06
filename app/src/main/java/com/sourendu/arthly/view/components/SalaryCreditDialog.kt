package com.sourendu.arthly.view.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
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
import com.sourendu.arthly.model.domain.FundSummary
import com.sourendu.arthly.model.domain.LedgerDates
import com.sourendu.arthly.model.domain.SalaryPreview
import com.sourendu.arthly.model.domain.toFormattedRupees
import com.sourendu.arthly.ui.theme.SoftOverspend
import com.sourendu.arthly.ui.theme.SoftWarning
import com.sourendu.arthly.ui.theme.getCategoryColor
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Two steps: the amount, date and a live preview of the user's own plan, then the savings-first
 * checklist. Errors in the preview block the credit; warnings only inform.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SalaryCreditDialog(
    initialSalaryPaise: Long,
    funds: List<FundSummary>,
    loadPreview: suspend (amountPaise: Long, dateMillis: Long?) -> SalaryPreview,
    onDismiss: () -> Unit,
    onConfirmCredit: (amountPaise: Long, dateMillis: Long?, contributionFundIds: Set<String>) -> Unit
) {
    val zone = remember { ZoneId.systemDefault() }
    val nowMillis = remember { System.currentTimeMillis() }
    val todayUtcMillis = remember { LedgerDates.toPickerUtcMillis(nowMillis, zone) }
    val dateFormat = remember { DateTimeFormatter.ofPattern("d MMM yyyy") }

    var step by remember { mutableStateOf(1) } // 1: amount, date and preview; 2: savings checklist
    var amountInput by remember { mutableStateOf(if (initialSalaryPaise > 0) (initialSalaryPaise / 100L).toString() else "") }
    var dateMillis by remember { mutableStateOf<Long?>(null) } // null means today
    var showDatePicker by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<SalaryPreview?>(null) }
    val checkedFundIds = remember { mutableStateListOf<String>() }

    val amountPaise = (amountInput.toLongOrNull() ?: 0L) * 100L
    LaunchedEffect(amountPaise, dateMillis) {
        preview = loadPreview(amountPaise, dateMillis)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (step == 1) "Confirm Salary Credit" else "Savings First Checklist",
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
                if (step == 1) {
                    OutlinedTextField(
                        value = amountInput,
                        onValueChange = { amountInput = it.filter { char -> char.isDigit() }.take(9) },
                        label = { Text("Credited Amount (₹)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp)
                    )

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showDatePicker = true }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Credited on: " + (dateMillis?.let { LedgerDates.toLocalDate(it, zone).format(dateFormat) } ?: "Today"),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text("Change", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        }
                    }

                    PreviewSection(preview)
                } else {
                    Text(
                        text = "Pay yourself first! Tick what you have already moved to savings and investments:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (funds.isEmpty()) {
                        Text(
                            text = "You have no savings goals yet. Add one from the Activity tab.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    funds.forEach { fund ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(fund.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        text = "${fund.categoryKey.displayName} • ${fund.monthlyContributionPaise.toFormattedRupees()} this month",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Checkbox(
                                    checked = fund.id in checkedFundIds,
                                    onCheckedChange = { checked ->
                                        if (checked) checkedFundIds.add(fund.id) else checkedFundIds.remove(fund.id)
                                    },
                                    colors = CheckboxDefaults.colors(checkedColor = MaterialTheme.colorScheme.primary)
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (step == 1) {
                        step = 2
                    } else {
                        onConfirmCredit(amountPaise, dateMillis, checkedFundIds.toSet())
                        onDismiss()
                    }
                },
                enabled = step == 2 || preview?.canCredit == true,
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(if (step == 1) "Next: Savings Checklist" else "Create Cycle & Finish")
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = { if (step == 1) onDismiss() else step = 1 },
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(if (step == 1) "Cancel" else "Back")
            }
        }
    )

    if (showDatePicker) {
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = LedgerDates.toPickerUtcMillis(dateMillis ?: nowMillis, zone),
            selectableDates = object : SelectableDates {
                // A credit can't be dated in the future.
                override fun isSelectableDate(utcTimeMillis: Long): Boolean = utcTimeMillis <= todayUtcMillis
            }
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { picked ->
                        dateMillis = if (picked == todayUtcMillis) null
                        else LedgerDates.fromPickerUtcMillis(picked, nowMillis, zone)
                    }
                    showDatePicker = false
                }) { Text("Select") }
            },
            dismissButton = { TextButton(onClick = { showDatePicker = false }) { Text("Cancel") } }
        ) {
            DatePicker(state = pickerState)
        }
    }
}

@Composable
private fun PreviewSection(preview: SalaryPreview?) {
    if (preview == null) {
        Text("Checking your plan…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }

    Text(
        text = "Cycle: ${preview.cycleName}",
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold
    )
    preview.errors.forEach { error ->
        Text(error, style = MaterialTheme.typography.bodySmall, color = SoftOverspend, fontWeight = FontWeight.Medium)
    }
    preview.warnings.forEach { warning ->
        Text(warning, style = MaterialTheme.typography.bodySmall, color = SoftWarning)
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        preview.allocations.forEach { allocation ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(getCategoryColor(allocation.key))
                    )
                    Text(allocation.key.displayName, style = MaterialTheme.typography.bodySmall)
                }
                Text(
                    text = allocation.allocatedPaise.toFormattedRupees(),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
        if (preview.unallocatedPaise > 0) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Unallocated", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    text = preview.unallocatedPaise.toFormattedRupees(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
