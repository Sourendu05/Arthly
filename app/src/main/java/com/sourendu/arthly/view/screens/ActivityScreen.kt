package com.sourendu.arthly.view.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sourendu.arthly.model.domain.Account
import com.sourendu.arthly.model.domain.BillItem
import com.sourendu.arthly.model.domain.CategoryKey
import com.sourendu.arthly.model.domain.CategorySummary
import com.sourendu.arthly.model.domain.FundSummary
import com.sourendu.arthly.model.domain.toFormattedRupees
import com.sourendu.arthly.ui.theme.SoftOverspend
import com.sourendu.arthly.ui.theme.SoftSuccess
import com.sourendu.arthly.ui.theme.getCategoryColor
import com.sourendu.arthly.view.components.AddEditBillDialog
import com.sourendu.arthly.view.components.AddGoalDialog
import com.sourendu.arthly.view.components.BillCard
import com.sourendu.arthly.view.components.MarkPaidSheet

@Composable
fun ActivityScreen(
    plannedBills: List<BillItem>,
    funds: List<FundSummary>,
    categories: List<CategorySummary>,
    accounts: List<Account>,
    activeTab: Int,
    onTabChange: (Int) -> Unit,
    onPayBill: (billId: String, amountPaise: Long, accountId: String) -> Unit,
    onSkipBill: (billId: String) -> Unit,
    onUnpayBill: (billId: String) -> Unit,
    onEditPlannedBill: (id: String?, categoryKey: CategoryKey, name: String, amountPaise: Long, dueDayOfMonth: Int) -> Unit,
    onDeletePlannedBill: (String) -> Unit,
    onEditGoal: (id: String?, categoryKey: CategoryKey, name: String, monthlyAmountPaise: Long, targetAmountPaise: Long?) -> Unit,
    onDeleteGoal: (fundId: String) -> Unit,
    onToggleGoalPaid: (fundId: String, isPaid: Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    var editingBill by remember { mutableStateOf<BillItem?>(null) }
    var editingGoal by remember { mutableStateOf<FundSummary?>(null) }
    var payingBill by remember { mutableStateOf<BillItem?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Top Header
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "Commitments & Goals",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "Monthly bills & goals",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        // 2 Primary Tabs: Planned Bills & Funds / Goals
        PrimaryTabRow(
            selectedTabIndex = activeTab,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
        ) {
            Tab(
                selected = activeTab == 0,
                onClick = { onTabChange(0) },
                text = {
                    Text(
                        text = "Planned Bills (${plannedBills.size})",
                        fontWeight = if (activeTab == 0) FontWeight.Bold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            )
            Tab(
                selected = activeTab == 1,
                onClick = { onTabChange(1) },
                text = {
                    Text(
                        text = "Funds & Goals (${funds.size})",
                        fontWeight = if (activeTab == 1) FontWeight.Bold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            )
        }

        // Tab Content
        when (activeTab) {
            0 -> {
                // Planned Bills List
                if (plannedBills.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "No planned bills yet",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Tap the + button below to add your rent, EMIs, or bills.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(plannedBills, key = { it.id }) { bill ->
                            BillCard(
                                bill = bill,
                                onPay = { payingBill = bill },
                                onUndo = { onUnpayBill(bill.id) },
                                onEdit = { editingBill = bill },
                                onDelete = { onDeletePlannedBill(bill.id) }
                            )
                        }
                        item {
                            Spacer(modifier = Modifier.height(72.dp))
                        }
                    }
                }
            }

            1 -> {
                // Funds & Goals List
                if (funds.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "No funds or goals added yet",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Tap the + button below to add an Emergency Fund, SIP, or savings goal.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(funds, key = { it.id }) { fund ->
                            FundGoalCard(
                                fund = fund,
                                onTogglePaid = { isPaid -> onToggleGoalPaid(fund.id, isPaid) },
                                onEdit = { editingGoal = fund },
                                onDelete = { onDeleteGoal(fund.id) }
                            )
                        }
                        item {
                            Spacer(modifier = Modifier.height(72.dp))
                        }
                    }
                }
            }
        }
    }

    payingBill?.let { bill ->
        MarkPaidSheet(
            bill = bill,
            accounts = accounts,
            onPay = { amount, account -> onPayBill(bill.id, amount, account) },
            onSkip = { onSkipBill(bill.id) },
            onDismiss = { payingBill = null }
        )
    }

    editingBill?.let { bill ->
        AddEditBillDialog(
            initialBill = bill,
            categories = categories,
            onDismiss = { editingBill = null },
            onSave = { id, catKey, name, amountPaise, day ->
                onEditPlannedBill(id, catKey, name, amountPaise, day)
                editingBill = null
            }
        )
    }

    editingGoal?.let { goal ->
        AddGoalDialog(
            initialGoal = goal,
            categories = categories,
            onDismiss = { editingGoal = null },
            onSave = { id, catKey, name, monthlyPaise, targetPaise ->
                onEditGoal(id, catKey, name, monthlyPaise, targetPaise)
                editingGoal = null
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FundGoalCard(
    fund: FundSummary,
    onTogglePaid: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    var showActions by remember { mutableStateOf(false) }
    val catColor = getCategoryColor(fund.categoryKey)
    val hasTarget = fund.targetAmountPaise != null && fund.targetAmountPaise > 0L
    val progress = if (hasTarget) {
        (fund.currentBalancePaise.toFloat() / fund.targetAmountPaise!!.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .combinedClickable(
                onClick = {},
                onLongClick = { showActions = !showActions }
            ),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(catColor)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = fund.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${fund.categoryKey.displayName} • ₹${fund.monthlyContributionPaise / 100}/mo",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    // Actions revealed on holding card
                    if (showActions) {
                        IconButton(
                            onClick = {
                                showActions = false
                                onEdit()
                            },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = "Edit",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        IconButton(
                            onClick = {
                                showActions = false
                                onDelete()
                            },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeleteOutline,
                                contentDescription = "Delete",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    // Button: Red Pending vs Green Contributed
                    Button(
                        onClick = { onTogglePaid(!fund.isPaidThisCycle) },
                        shape = RoundedCornerShape(10.dp),
                        colors = if (fund.isPaidThisCycle) {
                            ButtonDefaults.buttonColors(
                                containerColor = SoftSuccess.copy(alpha = 0.15f),
                                contentColor = SoftSuccess
                            )
                        } else {
                            ButtonDefaults.buttonColors(
                                containerColor = SoftOverspend.copy(alpha = 0.15f),
                                contentColor = SoftOverspend
                            )
                        },
                        contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
                        modifier = Modifier.height(34.dp)
                    ) {
                        Icon(
                            imageVector = if (fund.isPaidThisCycle) Icons.Default.Check else Icons.Default.Close,
                            contentDescription = if (fund.isPaidThisCycle) "Contributed" else "Pending",
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.size(4.dp))
                        Text(
                            text = if (fund.isPaidThisCycle) "Contributed" else "Pending",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            // Target Progress Bar
            if (hasTarget) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Accumulated: ${fund.currentBalancePaise.toFormattedRupees()}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                        Text(
                            text = "Target: ${fund.targetAmountPaise!!.toFormattedRupees()}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1
                        )
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(progress)
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(catColor)
                        )
                    }
                }
            } else {
                Text(
                    text = "Accumulated: ${fund.currentBalancePaise.toFormattedRupees()}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
