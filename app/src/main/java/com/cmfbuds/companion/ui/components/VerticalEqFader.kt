package com.cmfbuds.companion.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cmfbuds.companion.audio.EqBand
import kotlin.math.roundToInt

/**
 * Apple / studio-style vertical 5-band equalizer fader bank.
 * Supports smooth vertical dragging and tap-to-jump without clutter.
 */
@Composable
fun EqualizerFaderBank(
    bands: List<EqBand>,
    minLevelMb: Int,
    maxLevelMb: Int,
    enabled: Boolean,
    onBandLevelChange: (Int, Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        bands.forEach { band ->
            VerticalEqFader(
                band = band,
                minLevelMb = minLevelMb,
                maxLevelMb = maxLevelMb,
                enabled = enabled,
                onLevelChange = { newMb -> onBandLevelChange(band.index, newMb) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun VerticalEqFader(
    band: EqBand,
    minLevelMb: Int,
    maxLevelMb: Int,
    enabled: Boolean,
    onLevelChange: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val accentColor = MaterialTheme.colorScheme.primary
    val trackBg = MaterialTheme.colorScheme.surfaceVariant
    val zeroLineColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
    val thumbColor = if (enabled) Color.White else MaterialTheme.colorScheme.onSurfaceVariant

    val dbValue = band.levelMb / 100f
    val dbLabel = if (dbValue > -0.05f && dbValue < 0.05f) {
        "0"
    } else {
        String.format("%+.0f", dbValue)
    }

    val freqLabel = when {
        band.centerFreqHz >= 1000 -> {
            val khz = band.centerFreqHz / 1000f
            if (khz % 1f == 0f) "${khz.toInt()}k" else String.format("%.1fk", khz)
        }
        else -> "${band.centerFreqHz}"
    }

    Column(
        modifier = modifier.padding(horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = "${dbLabel}dB",
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 11.sp,
                fontFeatureSettings = "tnum"
            ),
            fontWeight = FontWeight.Medium,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
        )

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(148.dp)
                .pointerInput(enabled, minLevelMb, maxLevelMb, band.index) {
                    if (!enabled) return@pointerInput
                    detectTapGestures { offset ->
                        val level = yToMillibels(offset.y, size.height.toFloat(), minLevelMb, maxLevelMb)
                        onLevelChange(level)
                    }
                }
                .pointerInput(enabled, minLevelMb, maxLevelMb, band.index) {
                    if (!enabled) return@pointerInput
                    detectVerticalDragGestures { change, _ ->
                        change.consume()
                        val level = yToMillibels(change.position.y, size.height.toFloat(), minLevelMb, maxLevelMb)
                        onLevelChange(level)
                    }
                }
        ) {
            val paddingV = 12.dp.toPx()
            val trackHeight = (size.height - paddingV * 2f).coerceAtLeast(1f)
            val trackWidth = 6.dp.toPx()
            val centerX = size.width / 2f
            val trackLeft = centerX - trackWidth / 2f

            // Background rail
            drawRoundRect(
                color = trackBg,
                topLeft = Offset(trackLeft, paddingV),
                size = Size(trackWidth, trackHeight),
                cornerRadius = CornerRadius(trackWidth / 2f, trackWidth / 2f)
            )

            // 0 dB center reference tick
            val zeroFraction = ((0f - minLevelMb) / (maxLevelMb - minLevelMb).coerceAtLeast(1)).coerceIn(0f, 1f)
            val zeroY = paddingV + trackHeight * (1f - zeroFraction)
            drawLine(
                color = zeroLineColor,
                start = Offset(centerX - 11.dp.toPx(), zeroY),
                end = Offset(centerX + 11.dp.toPx(), zeroY),
                strokeWidth = 1.2.dp.toPx()
            )

            // Active fill from 0 dB toward thumb
            val fraction = ((band.levelMb - minLevelMb).toFloat() / (maxLevelMb - minLevelMb).coerceAtLeast(1))
                .coerceIn(0f, 1f)
            val thumbY = paddingV + trackHeight * (1f - fraction)
            val fillTop = minOf(zeroY, thumbY)
            val fillBottom = maxOf(zeroY, thumbY)
            val fillColor = if (enabled) accentColor else accentColor.copy(alpha = 0.35f)

            if (fillBottom - fillTop > 1f) {
                drawRoundRect(
                    color = fillColor,
                    topLeft = Offset(trackLeft, fillTop),
                    size = Size(trackWidth, fillBottom - fillTop),
                    cornerRadius = CornerRadius(trackWidth / 2f, trackWidth / 2f)
                )
            }

            // Apple-style circular thumb with soft shadow
            val thumbRadius = 10.dp.toPx()
            drawCircle(
                color = Color.Black.copy(alpha = 0.22f),
                radius = thumbRadius + 1.5.dp.toPx(),
                center = Offset(centerX, thumbY + 1.5.dp.toPx())
            )
            drawCircle(
                color = thumbColor,
                radius = thumbRadius,
                center = Offset(centerX, thumbY)
            )
            if (enabled) {
                drawCircle(
                    color = accentColor,
                    radius = 3.5.dp.toPx(),
                    center = Offset(centerX, thumbY)
                )
            }
        }

        Text(
            text = freqLabel,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 11.sp,
                fontFeatureSettings = "tnum"
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun yToMillibels(
    y: Float,
    height: Float,
    minMb: Int,
    maxMb: Int
): Int {
    val padding = height * 0.08f
    val usable = (height - padding * 2f).coerceAtLeast(1f)
    val fraction = (1f - ((y - padding) / usable)).coerceIn(0f, 1f)
    return (minMb + fraction * (maxMb - minMb)).roundToInt().coerceIn(minMb, maxMb)
}
