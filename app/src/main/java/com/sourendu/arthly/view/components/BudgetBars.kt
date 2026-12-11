package com.sourendu.arthly.view.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sourendu.arthly.model.domain.BudgetFigures
import com.sourendu.arthly.model.domain.toFormattedRupees
import com.sourendu.arthly.ui.theme.SoftOverspend
import com.sourendu.arthly.ui.theme.SoftWarning

/** Paid (solid), pending (faded) and what is left (empty track). */
@Composable
fun SplitBar(figures: BudgetFigures, color: Color, modifier: Modifier = Modifier) {
    val total = maxOf(figures.totalAvailablePaise, figures.paidPaise + figures.pendingPaise, 1L).toFloat()
    val paid = (figures.paidPaise.coerceAtLeast(0L) / total).coerceIn(0f, 1f)
    val pending = (figures.pendingPaise / total).coerceIn(0f, 1f - paid)
    val fill = if (figures.isOverspent) SoftOverspend else color

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .semantics {
                contentDescription = "${figures.paidPaise.toFormattedRupees()} paid, " +
                    "${figures.pendingPaise.toFormattedRupees()} pending, " +
                    "${figures.leftPaise.toFormattedRupees()} left"
            }
    ) {
        if (paid > 0f) Box(Modifier.weight(paid).fillMaxHeight().background(fill))
        if (pending > 0f) Box(Modifier.weight(pending).fillMaxHeight().background(fill.copy(alpha = 0.4f)))
        if (paid + pending < 1f) Spacer(Modifier.weight(1f - paid - pending))
    }
}

/** "Left", "80% used" or "Over by", always in words with an icon when it needs attention. */
@Composable
fun BudgetStatusText(figures: BudgetFigures, modifier: Modifier = Modifier) {
    val (text, color, icon) = when {
        figures.isOverspent -> Triple(
            "Over by ${figures.overspentPaise.toFormattedRupees()}", SoftOverspend, Icons.Default.ErrorOutline
        )
        figures.isNearLimit -> Triple(
            "${figures.leftPaise.toFormattedRupees()} left • ${(figures.usedFraction * 100).toInt()}% used",
            SoftWarning, Icons.Default.WarningAmber
        )
        else -> Triple("${figures.leftPaise.toFormattedRupees()} left", MaterialTheme.colorScheme.onSurfaceVariant, null)
    }
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (icon != null) Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(14.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, color = color)
    }
}
