package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.DeliveryStop
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun CircularRouteMapCanvas(
    originLat: Double,
    originLng: Double,
    orderedStops: List<DeliveryStop>,
    modifier: Modifier = Modifier
) {
    val textMeasurer = rememberTextMeasurer()
    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary
    val surfaceColor = MaterialTheme.colorScheme.surface
    val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        tonalElevation = 1.dp
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(190.dp)
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    // Subtle coordinate grid
                    val stepX = size.width / 5f
                    val stepY = size.height / 4f
                    for (i in 1..4) {
                        drawLine(
                            color = gridColor,
                            start = Offset(stepX * i, 0f),
                            end = Offset(stepX * i, size.height),
                            strokeWidth = 1.dp.toPx()
                        )
                    }
                    for (j in 1..3) {
                        drawLine(
                            color = gridColor,
                            start = Offset(0f, stepY * j),
                            end = Offset(size.width, stepY * j),
                            strokeWidth = 1.dp.toPx()
                        )
                    }

                    val validStops = orderedStops.filter { it.hasValidCoordinates }
                    val allLats = listOf(originLat) + validStops.map { it.latitude }
                    val allLngs = listOf(originLng) + validStops.map { it.longitude }

                    val minLat = allLats.minOrNull() ?: originLat
                    val maxLat = allLats.maxOrNull() ?: originLat
                    val minLng = allLngs.minOrNull() ?: originLng
                    val maxLng = allLngs.maxOrNull() ?: originLng

                    val latSpan = (maxLat - minLat).coerceAtLeast(0.005)
                    val lngSpan = (maxLng - minLng).coerceAtLeast(0.005)
                    val pad = 28.dp.toPx()
                    val drawW = (size.width - pad * 2).coerceAtLeast(10f)
                    val drawH = (size.height - pad * 2).coerceAtLeast(10f)

                    fun project(lat: Double, lng: Double): Offset {
                        val x = pad + (((lng - minLng) / lngSpan).toFloat() * drawW)
                        val y = pad + ((1f - ((lat - minLat) / latSpan).toFloat()) * drawH)
                        return Offset(x, y)
                    }

                    val originPoint = project(originLat, originLng)
                    val stopPoints = validStops.map { project(it.latitude, it.longitude) }

                    // Draw route segments
                    if (stopPoints.isNotEmpty()) {
                        var prev = originPoint
                        stopPoints.forEach { pt ->
                            drawLine(
                                color = primaryColor,
                                start = prev,
                                end = pt,
                                strokeWidth = 3.5.dp.toPx(),
                                cap = StrokeCap.Round
                            )
                            drawDirectionArrow(prev, pt, primaryColor)
                            prev = pt
                        }

                        // Dashed return leg closing the circular loop
                        drawLine(
                            color = secondaryColor.copy(alpha = 0.7f),
                            start = stopPoints.last(),
                            end = originPoint,
                            strokeWidth = 2.5.dp.toPx(),
                            cap = StrokeCap.Round,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f), 0f)
                        )
                    }

                    // Draw numbered stop nodes
                    stopPoints.forEachIndexed { index, pt ->
                        val nodeColor = if (index == 0) tertiaryColor else primaryColor
                        drawCircle(
                            color = surfaceColor,
                            radius = 15.dp.toPx(),
                            center = pt
                        )
                        drawCircle(
                            color = nodeColor,
                            radius = 12.5.dp.toPx(),
                            center = pt
                        )
                        drawNodeLabel(
                            textMeasurer = textMeasurer,
                            label = "${index + 1}",
                            center = pt,
                            textColor = Color.White
                        )
                    }

                    // Draw origin beacon
                    drawCircle(
                        color = secondaryColor.copy(alpha = 0.22f),
                        radius = 20.dp.toPx(),
                        center = originPoint
                    )
                    drawCircle(
                        color = surfaceColor,
                        radius = 13.dp.toPx(),
                        center = originPoint
                    )
                    drawCircle(
                        color = secondaryColor,
                        radius = 10.5.dp.toPx(),
                        center = originPoint
                    )
                    drawNodeLabel(
                        textMeasurer = textMeasurer,
                        label = "TU",
                        center = originPoint,
                        textColor = Color.White,
                        fontSizeSp = 9
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally)
            ) {
                LegendDot(secondaryColor, "Partenza (Tu)")
                LegendDot(tertiaryColor, "1ª più vicina")
                LegendDot(primaryColor, "Giro circolare")
            }
        }
    }
}

private fun DrawScope.drawDirectionArrow(start: Offset, end: Offset, color: Color) {
    val midX = (start.x + end.x) / 2f
    val midY = (start.y + end.y) / 2f
    val dx = end.x - start.x
    val dy = end.y - start.y
    val len = kotlin.math.hypot(dx, dy)
    if (len < 36.dp.toPx()) return

    val angle = atan2(dy, dx)
    val arrowLen = 8.dp.toPx()
    val spread = 0.52f
    val p1 = Offset(
        midX - arrowLen * cos(angle - spread),
        midY - arrowLen * sin(angle - spread)
    )
    val p2 = Offset(
        midX - arrowLen * cos(angle + spread),
        midY - arrowLen * sin(angle + spread)
    )
    drawLine(color = color, start = Offset(midX, midY), end = p1, strokeWidth = 2.5.dp.toPx(), cap = StrokeCap.Round)
    drawLine(color = color, start = Offset(midX, midY), end = p2, strokeWidth = 2.5.dp.toPx(), cap = StrokeCap.Round)
}

private fun DrawScope.drawNodeLabel(
    textMeasurer: TextMeasurer,
    label: String,
    center: Offset,
    textColor: Color,
    fontSizeSp: Int = 11
) {
    val layout = textMeasurer.measure(
        text = label,
        style = TextStyle(
            color = textColor,
            fontSize = fontSizeSp.sp,
            fontWeight = FontWeight.Bold
        )
    )
    drawText(
        textLayoutResult = layout,
        topLeft = Offset(
            center.x - layout.size.width / 2f,
            center.y - layout.size.height / 2f
        )
    )
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .background(color, CircleShape)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
