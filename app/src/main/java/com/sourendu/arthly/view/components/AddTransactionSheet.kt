package com.sourendu.arthly.view.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.SheetState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sourendu.arthly.model.database.AccountEntity
import com.sourendu.arthly.model.domain.CategoryKey
import com.sourendu.arthly.model.domain.CategorySummary
import com.sourendu.arthly.model.domain.FundSummary
import com.sourendu.arthly.model.domain.LedgerDates
import com.sourendu.arthly.model.domain.Money
import com.sourendu.arthly.model.domain.TransactionStatus
import com.sourendu.arthly.model.domain.TransactionType
import com.sourendu.arthly.model.domain.toFormattedRupees
import com.sourendu.arthly.ui.theme.getCategoryColor
import java.text.SimpleDateFormat
import java.time.ZoneId
import java.util.Date
import java.util.Locale
import kotlin.math.max

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AddTransactionSheet(
    categories: List<CategorySummary>,
    accounts: List<AccountEntity>,
    funds: List<FundSummary>,
    /** The day the open cycle began; nothing can be recorded before it. */
    earliestDateMillis: Long,
    onDismiss: () -> Unit,
    onAddNewSubcategory: (categoryKey: CategoryKey, name: String, allocatedPaise: Long, onCreated: (String) -> Unit) -> Unit,
    onSaveTransaction: (
        type: TransactionType,
        amountPaise: Long,
        subcategoryId: String,
        accountId: String,
        status: TransactionStatus,
        note: String,
        fundingSourceId: String?,
        dateMillis: Long
    ) -> Unit,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
) {
    var amountText by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf<CategorySummary?>(categories.firstOrNull()) }
    var selectedSubcategoryId by remember {
        val nonGen = categories.firstOrNull()?.subcategories?.firstOrNull { !it.isGeneral }
        mutableStateOf(nonGen?.id ?: "")
    }

    // Filter accounts to Cash, UPI, Bank
    val allowedAccountNames = listOf("Cash", "UPI", "Bank Account", "Bank")
    val filteredAccounts = accounts.filter { acc ->
        allowedAccountNames.any { it.equals(acc.name, ignoreCase = true) }
    }.ifEmpty { accounts }

    var selectedAccountId by remember {
        mutableStateOf(filteredAccounts.firstOrNull()?.id ?: accounts.firstOrNull()?.id ?: "acc_bank")
    }

    var isFundFunded by remember { mutableStateOf(false) }
    var selectedFundId by remember { mutableStateOf<String?>(funds.firstOrNull()?.id) }
    var note by remember { mutableStateOf("") }

    // Date selection (Defaults to today, allows past dates)
    var selectedDateMillis by remember { mutableStateOf(System.currentTimeMillis()) }
    var showDatePicker by remember { mutableStateOf(false) }

    // Side-by-side Dual Calculator for New Subcategory
    var isCreatingSubcategory by remember { mutableStateOf(false) }
    var newSubName by remember { mutableStateOf("") }
    var newSubAmountInput by remember { mutableStateOf("") }
    var newSubPercentInput by remember { mutableStateOf("") }

    val selectedSub = selectedCategory?.subcategories?.firstOrNull { it.id == selectedSubcategoryId }
    val isOtherSelected = selectedSub?.name.equals("Other", ignoreCase = true)

    val dateFormat = remember { SimpleDateFormat("dd MMM yyyy", Locale.getDefault()) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Record Transaction",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                IconButton(onClick = onDismiss) {
                    Icon(imageVector = Icons.Default.Close, contentDescription = "Close")
                }
            }

            // Big Amount Display
            val paise = (amountText.toLongOrNull() ?: 0L) * 100L
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f))
                    .padding(vertical = 16.dp, horizontal = 20.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (amountText.isBlank()) "₹0" else Money.format(paise),
                    fontSize = 36.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            // Fast Keypad
            AmountKeypad(
                amountText = amountText,
                onAmountChange = { amountText = it }
            )

            // Date Selector (Defaults to today, tap to change)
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
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CalendarToday,
                            contentDescription = "Date",
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "Date: ${dateFormat.format(Date(selectedDateMillis))}",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Text(
                        text = "Change",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // Category Selector Chips
            Text(
                text = "Category",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                categories.forEach { cat ->
                    val isSelected = selectedCategory?.key == cat.key
                    val catColor = getCategoryColor(cat.key)
                    FilterChip(
                        selected = isSelected,
                        onClick = {
                            selectedCategory = cat
                            val nonGen = cat.subcategories.firstOrNull { !it.isGeneral }
                            selectedSubcategoryId = nonGen?.id ?: ""
                            isCreatingSubcategory = false
                        },
                        label = { Text(cat.key.displayName) },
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

            // Subcategory Section (Mandatory selection)
            selectedCategory?.let { cat ->
                val userSubs = cat.subcategories.filter { !it.isGeneral }
                val catBudgetPaise = max(1L, cat.totalAvailablePaise)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Subcategory (Mandatory)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Budget: ${cat.totalAvailablePaise.toFormattedRupees()}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    userSubs.forEach { sub ->
                        val isSelected = selectedSubcategoryId == sub.id && !isCreatingSubcategory
                        FilterChip(
                            selected = isSelected,
                            onClick = {
                                selectedSubcategoryId = sub.id
                                isCreatingSubcategory = false
                            },
                            label = { Text(sub.name) }
                        )
                    }

                    // "+ New Subcategory" Chip
                    FilterChip(
                        selected = isCreatingSubcategory,
                        onClick = {
                            isCreatingSubcategory = !isCreatingSubcategory
                        },
                        label = { Text("+ New Subcategory") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = "Add",
                                modifier = Modifier.size(14.dp)
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    )
                }

                // Inline New Subcategory Creation Card with Side-by-Side Dual Calculator
                if (isCreatingSubcategory) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Create Subcategory under ${cat.key.displayName}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )

                            OutlinedTextField(
                                value = newSubName,
                                onValueChange = { newSubName = it },
                                label = { Text("Subcategory Name") },
                                placeholder = { Text("e.g. Coffee, Clothes") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Next),
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(10.dp)
                            )

                            // Side-by-Side Dual Textboxes (Amount & Percent)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = newSubAmountInput,
                                    onValueChange = { input ->
                                        newSubAmountInput = input.filter { it.isDigit() }
                                        val amt = newSubAmountInput.toLongOrNull() ?: 0L
                                        newSubPercentInput = if (catBudgetPaise > 0 && amt > 0) {
                                            String.format(Locale.US, "%.1f", (amt * 10000.0) / catBudgetPaise)
                                        } else ""
                                    },
                                    label = { Text("Budget (₹)") },
                                    placeholder = { Text("Amount") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(10.dp)
                                )

                                OutlinedTextField(
                                    value = newSubPercentInput,
                                    onValueChange = { input ->
                                        newSubPercentInput = input.filter { it.isDigit() || it == '.' }
                                        val pct = newSubPercentInput.toDoubleOrNull() ?: 0.0
                                        newSubAmountInput = if (catBudgetPaise > 0 && pct > 0) {
                                            ((catBudgetPaise * pct) / 10000.0).toLong().toString()
                                        } else ""
                                    },
                                    label = { Text("Percent (%)") },
                                    placeholder = { Text("%") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(10.dp)
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedButton(
                                    onClick = { isCreatingSubcategory = false },
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text("Cancel")
                                }
                                Spacer(modifier = Modifier.size(8.dp))
                                Button(
                                    onClick = {
                                        val finalPaise = (newSubAmountInput.toLongOrNull() ?: 0L) * 100L
                                        if (newSubName.isNotBlank()) {
                                            onAddNewSubcategory(cat.key, newSubName.trim(), finalPaise) { createdId ->
                                                selectedSubcategoryId = createdId
                                                isCreatingSubcategory = false
                                                newSubName = ""
                                                newSubAmountInput = ""
                                                newSubPercentInput = ""
                                            }
                                        }
                                    },
                                    enabled = newSubName.isNotBlank(),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text("Add Subcategory")
                                }
                            }
                        }
                    }
                }
            }

            // Account Selector Chips (Cash, UPI, Bank)
            Text(
                text = "Account",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                filteredAccounts.forEach { acc ->
                    val displayName = when {
                        acc.name.contains("Cash", ignoreCase = true) -> "Cash"
                        acc.name.contains("UPI", ignoreCase = true) -> "UPI"
                        else -> "Bank"
                    }
                    FilterChip(
                        selected = selectedAccountId == acc.id,
                        onClick = { selectedAccountId = acc.id },
                        label = { Text(displayName) }
                    )
                }
            }

            // Funding Source (Optional Emergency Fund charge)
            if (funds.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Fund from Emergency / Reserve?",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Categorised normally, doesn't touch monthly budget",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = isFundFunded,
                            onCheckedChange = { isFundFunded = it }
                        )
                    }
                }
            }

            // Note / Description Text Box (Mandatory if "Other" is selected)
            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = {
                    Text(if (isOtherSelected) "Note / Description (Required for 'Other')" else "Note / Description (Optional)")
                },
                placeholder = {
                    Text(if (isOtherSelected) "Explain this expense" else "e.g. Grocery run")
                },
                isError = isOtherSelected && note.isBlank(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Done),
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                singleLine = true
            )

            // Save Button
            val effectiveSubId = selectedSubcategoryId.ifBlank {
                selectedCategory?.subcategories?.firstOrNull { !it.isGeneral }?.id ?: ""
            }
            val isFormValid = paise > 0 && effectiveSubId.isNotBlank() && (!isOtherSelected || note.isNotBlank())

            Button(
                onClick = {
                    if (isFormValid) {
                        val finalFundId = if (isFundFunded) selectedFundId else null
                        onSaveTransaction(
                            TransactionType.EXPENSE,
                            paise,
                            effectiveSubId,
                            selectedAccountId,
                            TransactionStatus.PAID,
                            note,
                            finalFundId,
                            selectedDateMillis
                        )
                        onDismiss()
                    }
                },
                enabled = isFormValid,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
            ) {
                Text(
                    text = "Save Transaction",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(modifier = Modifier.height(20.dp))
        }
    }

    if (showDatePicker) {
        val zone = remember { ZoneId.systemDefault() }
        val nowMillis = remember { System.currentTimeMillis() }
        val todayUtcMillis = remember { LedgerDates.toPickerUtcMillis(nowMillis, zone) }
        val earliestUtcMillis = LedgerDates.toPickerUtcMillis(earliestDateMillis, zone)
        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = LedgerDates.toPickerUtcMillis(selectedDateMillis, zone),
            selectableDates = object : SelectableDates {
                // From the day the open cycle began, up to today. Earlier cycles are closed.
                override fun isSelectableDate(utcTimeMillis: Long): Boolean =
                    utcTimeMillis in earliestUtcMillis..todayUtcMillis
            }
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    datePickerState.selectedDateMillis?.let {
                        // The picker speaks UTC midnight; the ledger speaks local days.
                        selectedDateMillis = LedgerDates.fromPickerUtcMillis(it, nowMillis, zone)
                    }
                    showDatePicker = false
                }) {
                    Text("Select")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text("Cancel")
                }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }
}
