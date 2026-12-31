package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * Responsive Compose Canvas sparkline card driven solely by `DrawScope.size`
 * so it adapts cleanly to handheld, foldable, and DeX desktop widths.
 */
@Composable
fun TelemetrySparkline(
    label: String,
    samples: List<Float>,
    currentValueText: String,
    accentColor: Color,
    unitSuffix: String,
    modifier: Modifier = Modifier,
    minFloor: Float? = null,
    maxCeiling: Float? = null
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = com.example.ui.theme.CardSurfaceElevated)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = currentValueText,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = accentColor
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
            ) {
                if (samples.isEmpty()) return@Canvas
                val dataMin = samples.minOrNull() ?: 0f
                val dataMax = samples.maxOrNull() ?: 1f
                val minVal = minFloor ?: dataMin
                val maxVal = maxCeiling ?: dataMax
                val range = (maxVal - minVal).takeIf { it > 0.001f } ?: 1f

                val padY = 4.dp.toPx()
                val usableHeight = (size.height - padY * 2f).coerceAtLeast(1f)
                val stepX = if (samples.size > 1) size.width / (samples.size - 1) else size.width

                val linePath = Path()
                val fillPath = Path()
                var lastPt = Offset.Zero

                samples.forEachIndexed { idx, value ->
                    val x = if (samples.size > 1) idx * stepX else size.width
                    val norm = ((value - minVal) / range).coerceIn(0f, 1f)
                    val y = padY + usableHeight * (1f - norm)
                    val pt = Offset(x, y)
                    if (idx == 0) {
                        linePath.moveTo(pt.x, pt.y)
                        fillPath.moveTo(0f, size.height)
                        fillPath.lineTo(pt.x, pt.y)
                    } else {
                        linePath.lineTo(pt.x, pt.y)
                        fillPath.lineTo(pt.x, pt.y)
                    }
                    lastPt = pt
                }
                if (samples.size == 1) {
                    linePath.moveTo(0f, lastPt.y)
                    linePath.lineTo(size.width, lastPt.y)
                    fillPath.moveTo(0f, size.height)
                    fillPath.lineTo(0f, lastPt.y)
                    fillPath.lineTo(size.width, lastPt.y)
                }
                fillPath.lineTo(size.width, size.height)
                fillPath.close()

                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(accentColor.copy(alpha = 0.28f), accentColor.copy(alpha = 0.02f))
                    )
                )
                drawPath(
                    path = linePath,
                    color = accentColor,
                    style = Stroke(
                        width = 2.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                )
                drawCircle(
                    color = accentColor,
                    radius = 3.5.dp.toPx(),
                    center = lastPt
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            val minCaption = samples.minOrNull()?.let { formatSample(it) + unitSuffix } ?: "--"
            val maxCaption = samples.maxOrNull()?.let { formatSample(it) + unitSuffix } ?: "--"
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Min $minCaption",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                )
                Text(
                    text = "${samples.size} samples",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                )
                Text(
                    text = "Max $maxCaption",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                )
            }
        }
    }
}

private fun formatSample(value: Float): String {
    return if (kotlin.math.abs(value - value.toInt()) < 0.05f) {
        value.toInt().toString()
    } else {
        String.format(java.util.Locale.US, "%.1f", value)
    }
}
