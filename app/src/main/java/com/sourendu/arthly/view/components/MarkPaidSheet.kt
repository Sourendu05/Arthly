package com.sourendu.arthly.view.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.sourendu.arthly.model.domain.Account
import com.sourendu.arthly.model.domain.AmountInput
import com.sourendu.arthly.model.domain.BillItem
import com.sourendu.arthly.model.domain.toFormattedRupees

/** Confirms what was really paid, and from where. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MarkPaidSheet(
    bill: BillItem,
    accounts: List<Account>,
    onPay: (amountPaise: Long, accountId: String) -> Unit,
    onSkip: () -> Unit,
    onDismiss: () -> Unit
) {
    var amount by remember(bill.id) { mutableStateOf(AmountInput.fromPaise(bill.amountPaise)) }
    var pickedAccount by remember { mutableStateOf<String?>(null) }
    // Bills are usually paid from the bank.
    val accountId = pickedAccount
        ?: accounts.firstOrNull { it.id == "acc_bank" }?.id
        ?: accounts.firstOrNull()?.id
    val paise = AmountInput.toPaise(amount)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Pay ${bill.name}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(
                "Planned ${bill.amountPaise.toFormattedRupees()}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedTextField(
                value = amount,
                onValueChange = { amount = AmountInput.accept(amount, it) },
                label = { Text("Amount paid (₹)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth()
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                accounts.forEach { account ->
                    FilterChip(
                        selected = account.id == accountId,
                        onClick = { pickedAccount = account.id },
                        label = { Text(account.name) }
                    )
                }
            }
            Button(
                onClick = {
                    accountId?.let { onPay(paise, it) }
                    onDismiss()
                },
                enabled = paise > 0 && accountId != null,
                modifier = Modifier.fillMaxWidth()
            ) { Text("Mark as paid") }
            TextButton(
                onClick = {
                    onSkip()
                    onDismiss()
                },
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 12.dp)
            ) { Text("Skip this cycle") }
        }
    }
}
