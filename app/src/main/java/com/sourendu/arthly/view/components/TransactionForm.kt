package com.sourendu.arthly.view.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sourendu.arthly.model.domain.AmountInput
import com.sourendu.arthly.model.domain.CategoryKey
import com.sourendu.arthly.model.domain.CategorySummary
import com.sourendu.arthly.model.domain.TransactionStatus
import com.sourendu.arthly.model.domain.TransactionType
import com.sourendu.arthly.model.domain.toFormattedRupees
import com.sourendu.arthly.ui.theme.getCategoryColor
import java.util.Locale

private val typeLabels = linkedMapOf(
    TransactionType.EXPENSE to "Expense",
    TransactionType.REFUND to "Refund",
    TransactionType.INCOME to "Income",
    TransactionType.CONTRIBUTION to "Save",
    TransactionType.WITHDRAWAL to "Withdraw"
)

/**
 * The fields of one transaction, amount first. The host decides where it scrolls and where its
 * save button sits. [onCreateSubcategory] is null when subcategories can't be added from here.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TransactionForm(
    state: TransactionFormState,
    data: TransactionFormData,
    modifier: Modifier = Modifier,
    showStatus: Boolean = false,
    optionsInitiallyOpen: Boolean = false,
    onCreateSubcategory: ((CategoryKey, name: String, paise: Long, onCreated: (String) -> Unit) -> Unit)? = null
) {
    var optionsOpen by remember { mutableStateOf(optionsInitiallyOpen) }
    var showDatePicker by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            typeLabels.forEach { (type, label) ->
                FilterChip(
                    selected = state.type == type,
                    onClick = {
                        if (state.type != type) {
                            state.type = type
                            state.pickedSubcategoryId = null
                            state.pickedCategory = null
                            state.fundingSourceId = null
                        }
                    },
                    label = { Text(label) }
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f))
                .padding(vertical = 12.dp, horizontal = 20.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "₹" + state.amountText.ifEmpty { "0" },
                fontSize = 36.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
        }

        AmountKeypad(amountText = state.amountText, onAmountChange = { state.amountText = it })

        when {
            state.isSpending -> SpendingPicker(state, data, onCreateSubcategory)
            state.isSaving -> FundPicker(state, data)
            else -> Hint("Added to your unallocated money. Your budgets don't change.")
        }

        if (state.isSpending && data.funds.isNotEmpty()) {
            SectionTitle(if (state.type == TransactionType.EXPENSE) "Pay from" else "Refund to")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = state.fundingSourceId == null,
                    onClick = { state.fundingSourceId = null },
                    label = { Text("This month's budget") }
                )
                data.funds.forEach { fund ->
                    FilterChip(
                        selected = state.fundingSourceId == fund.id,
                        onClick = { state.fundingSourceId = fund.id },
                        label = { Text("${fund.name} • ${fund.currentBalancePaise.toFormattedRupees()}") }
                    )
                }
            }
        }

        val needsNote = state.needsNote(data)
        val accountName = data.accounts.firstOrNull { it.id == state.accountId(data) }?.name.orEmpty()
        val today = Formats.localDate(System.currentTimeMillis())
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClickLabel = "Date, account and note") { optionsOpen = !optionsOpen }
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "${Formats.dayLabel(Formats.localDate(state.dateMillis), today)} • $accountName",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = if (optionsOpen) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = null
                )
            }
        }

        if (optionsOpen) {
            OutlinedButton(onClick = { showDatePicker = true }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.CalendarToday, contentDescription = null, modifier = Modifier.size(16.dp))
                Text("  ${Formats.date(state.dateMillis)}")
            }
            SectionTitle("Account")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                data.accounts.forEach { account ->
                    FilterChip(
                        selected = state.accountId(data) == account.id,
                        onClick = { state.pickedAccountId = account.id },
                        label = { Text(account.name) }
                    )
                }
            }
        }

        // "Other" says nothing on its own, so its note is always on screen.
        if (optionsOpen || needsNote) {
            OutlinedTextField(
                value = state.note,
                onValueChange = { state.note = it.take(200) },
                label = { Text(if (needsNote) "Note (required for 'Other')" else "Note (optional)") },
                isError = needsNote && state.note.isBlank(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Done),
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                singleLine = true
            )
        }

        if (showStatus && state.type != TransactionType.INCOME) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(TransactionStatus.PAID to "Paid", TransactionStatus.UNPAID to "Unpaid").forEach { (status, label) ->
                    FilterChip(
                        selected = state.status == status,
                        onClick = { state.status = status },
                        label = { Text(label) }
                    )
                }
            }
        }
    }

    if (showDatePicker) {
        EntryDatePicker(
            selectedMillis = state.dateMillis,
            earliestMillis = data.earliestDateMillis,
            onPick = { state.dateMillis = it },
            onDismiss = { showDatePicker = false }
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text = text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun Hint(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FundPicker(state: TransactionFormState, data: TransactionFormData) {
    if (data.funds.isEmpty()) {
        Hint("Add a goal or fund on the Activity tab first.")
        return
    }
    SectionTitle(if (state.type == TransactionType.CONTRIBUTION) "Save into" else "Withdraw from")
    val selected = state.subcategoryId(data)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        data.funds.forEach { fund ->
            FilterChip(
                selected = selected == fund.subcategoryId,
                onClick = { state.pickedSubcategoryId = fund.subcategoryId },
                label = { Text("${fund.name} • ${fund.currentBalancePaise.toFormattedRupees()}") }
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SpendingPicker(
    state: TransactionFormState,
    data: TransactionFormData,
    onCreateSubcategory: ((CategoryKey, String, Long, (String) -> Unit) -> Unit)?
) {
    var isCreating by remember { mutableStateOf(false) }
    val category = state.category(data) ?: return
    val selected = state.subcategoryId(data)

    val recents = data.recentSubs
    if (recents.isNotEmpty()) {
        SectionTitle("Recent")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            recents.forEach { sub ->
                FilterChip(
                    selected = selected == sub.id,
                    onClick = {
                        state.pickedCategory = sub.categoryKey
                        state.pickedSubcategoryId = sub.id
                    },
                    label = { Text(sub.name) }
                )
            }
        }
    }

    SectionTitle("Category")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        data.spendCategories.forEach { item ->
            val color = getCategoryColor(item.key)
            FilterChip(
                selected = category.key == item.key,
                onClick = {
                    if (category.key != item.key) {
                        state.pickedCategory = item.key
                        state.pickedSubcategoryId = null
                        isCreating = false
                    }
                },
                label = { Text(item.key.displayName) },
                leadingIcon = {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(color))
                },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = color.copy(alpha = 0.15f),
                    selectedLabelColor = color
                )
            )
        }
    }

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        SectionTitle("Subcategory")
        Hint("${category.leftPaise.toFormattedRupees()} left")
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        category.subcategories.filter { !it.isGeneral }.forEach { sub ->
            FilterChip(
                selected = selected == sub.id && !isCreating,
                onClick = {
                    state.pickedCategory = category.key
                    state.pickedSubcategoryId = sub.id
                    isCreating = false
                },
                label = { Text(sub.name) }
            )
        }
        if (onCreateSubcategory != null) {
            FilterChip(
                selected = isCreating,
                onClick = { isCreating = !isCreating },
                label = { Text("New") },
                leadingIcon = {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(14.dp))
                }
            )
        }
    }

    if (isCreating && onCreateSubcategory != null) {
        NewSubcategoryCard(
            category = category,
            onCancel = { isCreating = false },
            onAdd = { name, paise ->
                onCreateSubcategory(category.key, name, paise) { createdId ->
                    state.pickedCategory = category.key
                    state.pickedSubcategoryId = createdId
                    isCreating = false
                }
            }
        )
    }
}

/** Name plus a budget typed either as an amount or as a share of the category. */
@Composable
private fun NewSubcategoryCard(
    category: CategorySummary,
    onCancel: () -> Unit,
    onAdd: (name: String, paise: Long) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var amount by remember { mutableStateOf("") }
    var percent by remember { mutableStateOf("") }
    val total = category.totalAvailablePaise

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(30) },
                label = { Text("Subcategory name") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = amount,
                    onValueChange = {
                        amount = AmountInput.accept(amount, it)
                        val paise = AmountInput.toPaise(amount)
                        percent = if (total > 0 && paise > 0) {
                            String.format(Locale.US, "%.1f", paise * 100.0 / total)
                        } else ""
                    },
                    label = { Text("Budget (₹)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = percent,
                    onValueChange = { input ->
                        percent = input.filter { it.isDigit() || it == '.' }.take(5)
                        val share = percent.toDoubleOrNull() ?: 0.0
                        amount = if (total > 0 && share > 0) {
                            // Whole rupees: nobody budgets in paise.
                            AmountInput.fromPaise((total * share / 100).toLong() / 100 * 100)
                        } else ""
                    },
                    label = { Text("Percent (%)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                    modifier = Modifier.weight(1f)
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                OutlinedButton(onClick = onCancel) { Text("Cancel") }
                Button(
                    onClick = { onAdd(name.trim(), AmountInput.toPaise(amount)) },
                    enabled = name.isNotBlank()
                ) { Text("Add") }
            }
        }
    }
}
