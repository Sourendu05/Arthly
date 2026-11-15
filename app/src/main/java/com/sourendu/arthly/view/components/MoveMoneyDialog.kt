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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.unit.dp
import com.sourendu.arthly.model.domain.CategoryBehaviour
import com.sourendu.arthly.model.domain.CategorySummary
import com.sourendu.arthly.model.domain.SubcategorySummary
import com.sourendu.arthly.model.domain.toFormattedRupees
import com.sourendu.arthly.ui.theme.getCategoryColor

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MoveMoneyDialog(
    categories: List<CategorySummary>,
    initialToSubcategoryId: String? = null,
    onDismiss: () -> Unit,
    onConfirmMove: (fromSubId: String, toSubId: String, amountPaise: Long, reason: String) -> Unit
) {
    // Only Spend categories (Essentials, Lifestyle, Commitments) can be donors according to PRD
    val eligibleDonorCategories = categories.filter { it.key.behaviour == CategoryBehaviour.SPEND }
    val donorSubcategories = eligibleDonorCategories.flatMap { it.subcategories }.filter { it.leftPaise > 0 }

    val allRecipientSubcategories = categories.flatMap { it.subcategories }

    var selectedFromSubId by remember {
        mutableStateOf(donorSubcategories.firstOrNull()?.id ?: "")
    }
    var selectedToSubId by remember {
        mutableStateOf(initialToSubcategoryId ?: allRecipientSubcategories.firstOrNull { it.id != selectedFromSubId }?.id ?: "")
    }

    val defaultSuggestedAmount = allRecipientSubcategories.firstOrNull { it.id == selectedToSubId }?.overspentPaise ?: 0L
    var amountInput by remember {
        mutableStateOf(if (defaultSuggestedAmount > 0) (defaultSuggestedAmount / 100L).toString() else "")
    }
    var reasonInput by remember { mutableStateOf("Cover budget deficit") }

    val amountPaise = (amountInput.toLongOrNull() ?: 0L) * 100L
    val fromSub = donorSubcategories.firstOrNull { it.id == selectedFromSubId }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Reallocate Budget (Move Money)",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // From Subcategory (Donor)
                Text(
                    text = "Move money from (Available surplus):",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    donorSubcategories.forEach { sub ->
                        FilterChip(
                            selected = selectedFromSubId == sub.id,
                            onClick = { selectedFromSubId = sub.id },
                            label = { Text("${sub.name} (${sub.leftPaise.toFormattedRupees()})") }
                        )
                    }
                }

                // To Subcategory (Recipient)
                Text(
                    text = "Move money to:",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    allRecipientSubcategories.filter { it.id != selectedFromSubId }.forEach { sub ->
                        FilterChip(
                            selected = selectedToSubId == sub.id,
                            onClick = {
                                selectedToSubId = sub.id
                                if (sub.isOverspent) {
                                    amountInput = (sub.overspentPaise / 100L).toString()
                                }
                            },
                            label = {
                                Text(if (sub.isOverspent) "${sub.name} (Deficit: ${sub.overspentPaise.toFormattedRupees()})" else sub.name)
                            }
                        )
                    }
                }

                OutlinedTextField(
                    value = amountInput,
                    onValueChange = { amountInput = it },
                    label = { Text("Amount to Move (₹)") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    singleLine = true
                )

                OutlinedTextField(
                    value = reasonInput,
                    onValueChange = { reasonInput = it },
                    label = { Text("Reason (Optional)") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    singleLine = true
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (amountPaise > 0 && selectedFromSubId.isNotBlank() && selectedToSubId.isNotBlank()) {
                        onConfirmMove(selectedFromSubId, selectedToSubId, amountPaise, reasonInput)
                        onDismiss()
                    }
                },
                enabled = amountPaise > 0 && selectedFromSubId.isNotBlank() && selectedToSubId.isNotBlank(),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary
                )
            ) {
                Text("Reallocate")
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
