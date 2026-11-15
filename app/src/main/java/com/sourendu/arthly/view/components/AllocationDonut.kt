package com.sourendu.arthly.view.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sourendu.arthly.model.domain.CategorySummary
import com.sourendu.arthly.model.domain.toFormattedRupees
import com.sourendu.arthly.ui.theme.getCategoryColor

@Composable
fun AllocationDonut(
    categories: List<CategorySummary>,
    unallocatedPaise: Long,
    totalIncomePaise: Long,
    modifier: Modifier = Modifier,
    size: Dp = 180.dp,
    strokeWidth: Dp = 22.dp
) {
    val total = if (totalIncomePaise > 0) totalIncomePaise else 1L

    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(size)) {
            val strokePx = strokeWidth.toPx()
            val arcSize = Size(size.toPx() - strokePx, size.toPx() - strokePx)
            val topLeft = Offset(strokePx / 2, strokePx / 2)

            var startAngle = -90f

            // Draw Category Slices
            categories.forEach { cat ->
                val sweep = (cat.allocatedPaise.toFloat() / total) * 360f
                if (sweep > 0.5f) {
                    drawArc(
                        color = getCategoryColor(cat.key),
                        startAngle = startAngle,
                        sweepAngle = sweep - 2f, // slight gap
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round)
                    )
                    startAngle += sweep
                }
            }

            // Draw Unallocated slice if any
            if (unallocatedPaise > 0) {
                val unallocatedSweep = (unallocatedPaise.toFloat() / total) * 360f
                drawArc(
                    color = Color.LightGray.copy(alpha = 0.5f),
                    startAngle = startAngle,
                    sweepAngle = unallocatedSweep - 2f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                )
            }
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "Cycle Budget",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = totalIncomePaise.toFormattedRupees(),
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
