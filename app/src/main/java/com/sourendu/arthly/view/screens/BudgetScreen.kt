package com.sourendu.arthly.view.screens

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.PieChart
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sourendu.arthly.model.domain.CategoryKey
import com.sourendu.arthly.model.domain.CategorySummary
import com.sourendu.arthly.model.domain.CycleDashboardState
import com.sourendu.arthly.model.domain.PlanSummary
import com.sourendu.arthly.model.domain.SubcategorySummary
import com.sourendu.arthly.model.domain.toFormattedRupees
import com.sourendu.arthly.ui.theme.getCategoryColor
import com.sourendu.arthly.view.components.BudgetStatusText
import com.sourendu.arthly.view.components.EditBudgetDialog
import com.sourendu.arthly.view.components.EditPlanSplitsDialog
import com.sourendu.arthly.view.components.SplitBar

@Composable
fun BudgetScreen(
    dashboardState: CycleDashboardState?,
    plan: PlanSummary?,
    onRemoveSubcategory: (subcategoryId: String) -> Unit,
    onSetBudget: (subcategoryId: String, paise: Long) -> Unit,
    onUpdatePlanSplits: (splitsBps: Map<CategoryKey, Int>, applyNow: Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    if (dashboardState == null) return

    var showEditSplitsDialog by remember { mutableStateOf(false) }
    // Saving a plan for the next salary changes nothing here, so say so instead of looking broken.
    var planAppliesNext by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Top Header & Split Settings
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Budget",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Unallocated: ${dashboardState.unallocatedPaise.toFormattedRupees()}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            OutlinedButton(
                onClick = { showEditSplitsDialog = true },
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Default.PieChart, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.size(6.dp))
                Text("Split %")
            }
        }

        if (planAppliesNext) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Your new split is saved. It applies from your next salary.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }

        // List of 5 Buckets
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            dashboardState.categories.forEach { category ->
                CategoryBudgetCard(category = category, onEdit = { editing = it.id })
            }
            Spacer(modifier = Modifier.height(72.dp))
        }
    }

    // Looked up each time, so the dialog follows the data.
    dashboardState.categories.firstOrNull { category -> category.subcategories.any { it.id == editing } }
        ?.let { category ->
            val sub = category.subcategories.first { it.id == editing }
            val removable = !sub.isRecurring && !sub.name.equals("Other", ignoreCase = true)
            EditBudgetDialog(
                category = category,
                sub = sub,
                onSave = { onSetBudget(sub.id, it) },
                onRemove = if (removable) ({ onRemoveSubcategory(sub.id) }) else null,
                onDismiss = { editing = null }
            )
        }

    if (showEditSplitsDialog) {
        // The saved plan is the source of truth, so decimal shares survive a round trip.
        val currentSplits = plan?.splitsBps ?: CategoryKey.entries.associateWith { it.defaultSplitBps }
        EditPlanSplitsDialog(
            initialSplitsBps = currentSplits,
            onDismiss = { showEditSplitsDialog = false },
            onSaveSplits = { newSplits, applyNow ->
                planAppliesNext = !applyNow
                onUpdatePlanSplits(newSplits, applyNow)
                showEditSplitsDialog = false
            }
        )
    }
}

@Composable
private fun CategoryBudgetCard(
    category: CategorySummary,
    onEdit: (SubcategorySummary) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by rememberSaveable { mutableStateOf(true) }
    val color = getCategoryColor(category.key)
    val userSubs = category.subcategories.filter { !it.isGeneral }
    val unbudgeted = category.subcategories.firstOrNull { it.isGeneral }?.allocatedPaise ?: 0L

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClickLabel = if (expanded) "Collapse" else "Expand") { expanded = !expanded },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(Modifier.size(12.dp).clip(CircleShape).background(color))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = category.key.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${category.totalAvailablePaise.toFormattedRupees()} • " +
                            "${unbudgeted.toFormattedRupees()} unbudgeted",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                BudgetStatusText(category)
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandMore else Icons.Default.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
            SplitBar(category, color)

            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    userSubs.forEach { sub ->
                        SubcategoryRow(sub = sub, color = color, onEdit = onEdit)
                    }
                }
            }
        }
    }
}

@Composable
private fun SubcategoryRow(
    sub: SubcategorySummary,
    color: androidx.compose.ui.graphics.Color,
    onEdit: (SubcategorySummary) -> Unit
) {
    // "Other" has no budget of its own; it only shows what went there.
    val isOther = sub.name.equals("Other", ignoreCase = true)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
            .clickable(enabled = !isOther, onClickLabel = "Edit budget") { onEdit(sub) }
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                text = sub.name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = if (isOther) "${(sub.paidPaise + sub.pendingPaise).toFormattedRupees()} spent"
                else sub.totalAvailablePaise.toFormattedRupees(),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold
            )
        }
        if (!isOther) {
            SplitBar(sub, color)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                val pending = if (sub.pendingPaise > 0) " • ${sub.pendingPaise.toFormattedRupees()} pending" else ""
                Text(
                    text = "${sub.paidPaise.toFormattedRupees()} paid$pending",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                BudgetStatusText(sub)
            }
        }
    }
}
