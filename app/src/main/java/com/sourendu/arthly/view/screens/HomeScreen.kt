package com.sourendu.arthly.view.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sourendu.arthly.model.domain.CategorySummary
import com.sourendu.arthly.model.domain.CycleDashboardState
import com.sourendu.arthly.model.domain.FundSummary
import com.sourendu.arthly.model.domain.PaceStatus
import com.sourendu.arthly.model.domain.SalaryPreview
import com.sourendu.arthly.model.domain.toFormattedRupees
import com.sourendu.arthly.ui.theme.SoftOverspend
import com.sourendu.arthly.ui.theme.SoftSuccess
import com.sourendu.arthly.ui.theme.SoftWarning
import com.sourendu.arthly.ui.theme.getCategoryColor
import com.sourendu.arthly.view.components.AllocationDonut
import com.sourendu.arthly.view.components.BillCard
import com.sourendu.arthly.view.components.SalaryCreditDialog
import com.sourendu.arthly.viewmodel.HomeUiState

/** Everything the salary credit flow needs from outside Home. */
class SalaryCreditActions(
    val plannedSalaryPaise: Long,
    val funds: List<FundSummary>,
    val loadPreview: suspend (amountPaise: Long, dateMillis: Long?) -> SalaryPreview,
    val onCredit: (amountPaise: Long, dateMillis: Long?, contributionFundIds: Set<String>) -> Unit,
    val onUndo: () -> Unit
)

@Composable
fun HomeScreen(
    homeState: HomeUiState,
    salary: SalaryCreditActions,
    onMarkBillPaid: (billId: String) -> Unit,
    onMarkBillUnpaid: (billId: String) -> Unit,
    onNavigateToBudget: () -> Unit,
    onNavigateToActivity: () -> Unit,
    modifier: Modifier = Modifier
) {
    when (homeState) {
        HomeUiState.Loading -> Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
        }
        HomeUiState.NoCycle -> NoCycleContent(salary, modifier)
        is HomeUiState.Ready -> HomeContent(
            dashboardState = homeState.dashboard,
            salary = salary,
            onMarkBillPaid = onMarkBillPaid,
            onMarkBillUnpaid = onMarkBillUnpaid,
            onNavigateToBudget = onNavigateToBudget,
            onNavigateToActivity = onNavigateToActivity,
            modifier = modifier
        )
    }
}

@Composable
private fun NoCycleContent(salary: SalaryCreditActions, modifier: Modifier = Modifier) {
    var showSalaryDialog by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = Icons.Default.CalendarToday,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(40.dp)
        )
        Text(
            text = "No active salary cycle",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = "Credit your salary to start a cycle and see what is left to spend.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Button(onClick = { showSalaryDialog = true }, shape = RoundedCornerShape(12.dp)) {
            Text("Credit salary")
        }
    }

    if (showSalaryDialog) {
        SalaryCreditDialog(
            initialSalaryPaise = salary.plannedSalaryPaise,
            funds = salary.funds,
            loadPreview = salary.loadPreview,
            onDismiss = { showSalaryDialog = false },
            onConfirmCredit = salary.onCredit
        )
    }
}

private fun cycleStatusText(state: CycleDashboardState): String {
    val overdue = state.salaryOverdueDays
    return when {
        overdue == null -> if (state.daysRemaining == 1) "1 day left" else "${state.daysRemaining} days left"
        overdue == 0 -> "Salary due today"
        overdue == 1 -> "Salary is 1 day late"
        else -> "Salary is $overdue days late"
    }
}

@Composable
private fun HomeContent(
    dashboardState: CycleDashboardState,
    salary: SalaryCreditActions,
    onMarkBillPaid: (billId: String) -> Unit,
    onMarkBillUnpaid: (billId: String) -> Unit,
    onNavigateToBudget: () -> Unit,
    onNavigateToActivity: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showSalaryDialog by remember { mutableStateOf(false) }
    var confirmUndo by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 1. Cycle Status Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.CalendarToday,
                        contentDescription = "Cycle",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = dashboardState.cycleName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = cycleStatusText(dashboardState),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (dashboardState.salaryOverdueDays != null) SoftWarning else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Button(
                onClick = { showSalaryDialog = true },
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                ),
                contentPadding = ButtonDefaults.ButtonWithIconContentPadding
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Payments,
                        contentDescription = "Credit Salary",
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Salary Credit",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        if (dashboardState.canUndoSalaryCredit) {
            TextButton(onClick = { confirmUndo = true }, modifier = Modifier.align(Alignment.End)) {
                Text("Undo salary credit")
            }
        }

        // 2. High-priority Alert (Single summary strip)
        if (dashboardState.alerts.isNotEmpty()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = SoftWarning.copy(alpha = 0.12f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Info,
                        contentDescription = "Alert",
                        tint = SoftWarning,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = dashboardState.alerts.first(),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // 3. Focal Hero: Left to Spend & Pace Gauge
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Left to Spend (Living)",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    val paceColor = when (dashboardState.paceStatus) {
                        PaceStatus.ON_TRACK -> SoftSuccess
                        PaceStatus.UNDER_PACED -> MaterialTheme.colorScheme.primary
                        PaceStatus.OVER_PACED -> SoftWarning
                    }
                    val paceText = when (dashboardState.paceStatus) {
                        PaceStatus.ON_TRACK -> "On Track"
                        PaceStatus.UNDER_PACED -> "Under Pace"
                        PaceStatus.OVER_PACED -> "Fast Pace"
                    }
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = paceColor.copy(alpha = 0.15f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Speed,
                                contentDescription = "Pace",
                                tint = paceColor,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = paceText,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = paceColor
                            )
                        }
                    }
                }

                // Big Clean Left to Spend Amount
                Text(
                    text = dashboardState.totalSpendLeftPaise.toFormattedRupees(),
                    fontSize = 38.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = if (dashboardState.totalSpendLeftPaise < 0) SoftOverspend else MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                // Safe to Spend Per Day Metric
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Safe per day:",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = dashboardState.safePerDayPaise.toFormattedRupees(),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    if (dashboardState.totalSpendPendingPaise > 0) {
                        Text(
                            text = "${dashboardState.totalSpendPendingPaise.toFormattedRupees()} reserved",
                            style = MaterialTheme.typography.labelSmall,
                            color = SoftWarning,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        // 4. Graphical 5-Bucket Distribution Donut & Progress Bars
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "5-Bucket Overview",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Manage Budget",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clickable { onNavigateToBudget() }
                    )
                }

                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    AllocationDonut(
                        categories = dashboardState.categories,
                        unallocatedPaise = dashboardState.unallocatedPaise,
                        totalIncomePaise = dashboardState.salaryIncomePaise,
                        size = 170.dp,
                        strokeWidth = 20.dp
                    )
                }

                // Summarized Buckets Progress List
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    dashboardState.categories.forEach { cat ->
                        BucketSummaryRow(
                            category = cat,
                            onClick = onNavigateToBudget
                        )
                    }
                }
            }
        }

        // 5. The next unpaid bills, most urgent first
        if (dashboardState.upcomingBills.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Bills Due",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "All Activity",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clickable { onNavigateToActivity() }
                    )
                }

                dashboardState.upcomingBills.forEach { bill ->
                    // An exact instance id, so an overdue bill and this month's are paid one at a time.
                    val instanceId = bill.transactionId ?: bill.id
                    BillCard(
                        bill = bill,
                        onTogglePaid = { isPaid ->
                            if (isPaid) onMarkBillPaid(instanceId) else onMarkBillUnpaid(instanceId)
                        }
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(72.dp))
    }

    if (showSalaryDialog) {
        SalaryCreditDialog(
            initialSalaryPaise = salary.plannedSalaryPaise.takeIf { it > 0 } ?: dashboardState.salaryIncomePaise,
            funds = salary.funds,
            loadPreview = salary.loadPreview,
            onDismiss = { showSalaryDialog = false },
            onConfirmCredit = salary.onCredit
        )
    }

    if (confirmUndo) {
        AlertDialog(
            onDismissRequest = { confirmUndo = false },
            title = { Text("Undo this salary credit?") },
            text = { Text("The new cycle is removed and the previous one reopens, as it was before you credited.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmUndo = false
                    salary.onUndo()
                }) { Text("Undo") }
            },
            dismissButton = { TextButton(onClick = { confirmUndo = false }) { Text("Keep") } }
        )
    }
}

@Composable
private fun BucketSummaryRow(
    category: CategorySummary,
    onClick: () -> Unit
) {
    val catColor = getCategoryColor(category.key)
    val total = if (category.totalAvailablePaise > 0) category.totalAvailablePaise.toFloat() else 1f
    val paidFraction = (category.paidPaise.toFloat() / total).coerceIn(0f, 1f)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable { onClick() }
            .padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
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
                    text = category.key.displayName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.size(8.dp))

            Text(
                text = if (category.isOverspent) "Over by ${category.overspentPaise.toFormattedRupees()}" else "${category.leftPaise.toFormattedRupees()} left",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Bold,
                color = if (category.isOverspent) SoftOverspend else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        // Progress bar
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(paidFraction)
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(if (category.isOverspent) SoftOverspend else catColor)
            )
        }
    }
}
