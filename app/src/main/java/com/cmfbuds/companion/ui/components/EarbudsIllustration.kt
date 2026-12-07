package com.cmfbuds.companion.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.dp

/**
 * Custom vector-quality Canvas illustration of both Left and Right CMF-style orange earbuds.
 * Uses multi-stop shading, matte orange stems, metallic accent rings, and dark silicone tips
 * for an Apple-like hardware showcase look.
 */
@Composable
fun EarbudsIllustration(
    isConnected: Boolean,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "earbuds_float")
    val floatOffset by infiniteTransition.animateFloat(
        initialValue = -3f,
        targetValue = 3f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "float_y"
    )

    val activeAlpha by animateFloatAsState(
        targetValue = if (isConnected) 1f else 0.58f,
        animationSpec = tween(durationMillis = 450),
        label = "connected_alpha"
    )

    val glowAlpha by animateFloatAsState(
        targetValue = if (isConnected) 0.24f else 0.06f,
        animationSpec = tween(durationMillis = 450),
        label = "glow_alpha"
    )

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(176.dp)
    ) {
        val centerX = size.width / 2f
        val centerY = size.height / 2f
        val unit = (size.height / 176f).coerceAtLeast(0.7f)
        val yShift = if (isConnected) floatOffset * unit else 0f

        // Soft orange ambient halo behind both earbuds
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0xFFFF6E2C).copy(alpha = glowAlpha),
                    Color(0xFFFF5A1F).copy(alpha = glowAlpha * 0.35f),
                    Color.Transparent
                ),
                center = Offset(centerX, centerY - 6f * unit),
                radius = 120f * unit
            ),
            radius = 120f * unit,
            center = Offset(centerX, centerY - 6f * unit)
        )

        // Subtle soft ground shadows underneath the stems
        drawOval(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color.Black.copy(alpha = 0.28f * activeAlpha),
                    Color.Transparent
                ),
                center = Offset(centerX - 46f * unit, centerY + 68f * unit),
                radius = 34f * unit
            ),
            topLeft = Offset(centerX - 76f * unit, centerY + 60f * unit),
            size = Size(60f * unit, 16f * unit)
        )
        drawOval(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color.Black.copy(alpha = 0.28f * activeAlpha),
                    Color.Transparent
                ),
                center = Offset(centerX + 46f * unit, centerY + 68f * unit),
                radius = 34f * unit
            ),
            topLeft = Offset(centerX + 16f * unit, centerY + 60f * unit),
            size = Size(60f * unit, 16f * unit)
        )

        // Left earbud (tilted slightly inward)
        withTransform({
            translate(left = centerX - 44f * unit, top = centerY - 6f * unit + yShift)
            rotate(degrees = 7f, pivot = Offset.Zero)
        }) {
            drawSingleEarbud(isLeft = true, unit = unit, alpha = activeAlpha)
        }

        // Right earbud (mirrored, tilted slightly inward)
        withTransform({
            translate(left = centerX + 44f * unit, top = centerY - 6f * unit - yShift * 0.6f)
            rotate(degrees = -7f, pivot = Offset.Zero)
        }) {
            drawSingleEarbud(isLeft = false, unit = unit, alpha = activeAlpha)
        }
    }
}

private fun DrawScope.drawSingleEarbud(
    isLeft: Boolean,
    unit: Float,
    alpha: Float
) {
    val dir = if (isLeft) -1f else 1f

    // CMF Matte Orange palette
    val orangeHighlight = Color(0xFFFF8F57).copy(alpha = alpha)
    val orangePrimary = Color(0xFFFF5C1A).copy(alpha = alpha)
    val orangeMid = Color(0xFFE8460C).copy(alpha = alpha)
    val orangeShadow = Color(0xFFB52E04).copy(alpha = alpha)
    val darkSilicone = Color(0xFF23252C).copy(alpha = alpha)
    val darkSiliconeRim = Color(0xFF393D47).copy(alpha = alpha)
    val darkBore = Color(0xFF121318).copy(alpha = alpha)
    val metalAccent = Color(0xFFFFD8C4).copy(alpha = 0.72f * alpha)

    // 1. Angled nozzle + dark charcoal silicone ear tip (pointing inward)
    val nozzleX = -dir * 22f * unit
    val nozzleY = -22f * unit

    // Earbud acoustic chamber bridge behind tip
    val chamberPath = Path().apply {
        moveTo(0f, -34f * unit)
        cubicTo(
            -dir * 20f * unit, -36f * unit,
            nozzleX - dir * 4f * unit, nozzleY - 8f * unit,
            nozzleX, nozzleY + 6f * unit
        )
        cubicTo(
            -dir * 16f * unit, -6f * unit,
            -dir * 8f * unit, -10f * unit,
            0f, -12f * unit
        )
        close()
    }
    drawPath(
        path = chamberPath,
        brush = Brush.linearGradient(
            colors = listOf(orangeHighlight, orangePrimary, orangeShadow),
            start = Offset(-dir * 10f * unit, -36f * unit),
            end = Offset(0f, -8f * unit)
        )
    )

    // Silicone ear tip dome (angled slightly upward/inward)
    withTransform({
        translate(left = nozzleX - dir * 4f * unit, top = nozzleY)
        rotate(degrees = dir * 24f, pivot = Offset.Zero)
    }) {
        drawOval(
            brush = Brush.radialGradient(
                colors = listOf(darkSiliconeRim, darkSilicone, darkBore),
                center = Offset(-dir * 3f * unit, -3f * unit),
                radius = 18f * unit
            ),
            topLeft = Offset(-13f * unit, -15f * unit),
            size = Size(26f * unit, 30f * unit)
        )
        // Acoustic mesh inner opening
        drawOval(
            color = darkBore,
            topLeft = Offset(-7f * unit, -9f * unit),
            size = Size(14f * unit, 18f * unit)
        )
        drawOval(
            color = Color.White.copy(alpha = 0.12f * alpha),
            topLeft = Offset(-11f * unit, -13f * unit),
            size = Size(22f * unit, 26f * unit),
            style = Stroke(width = 1f * unit)
        )
    }

    // 2. Sculpted cylindrical stem (sleek AirPods/CMF Buds Pro silhouette)
    val stemWidth = 17f * unit
    val stemTop = -34f * unit
    val stemBottom = 56f * unit
    val stemLeft = -stemWidth / 2f

    val stemBrush = Brush.horizontalGradient(
        colors = if (isLeft) {
            listOf(orangeHighlight, orangePrimary, orangeMid, orangeShadow)
        } else {
            listOf(orangeShadow, orangeMid, orangePrimary, orangeHighlight)
        },
        startX = stemLeft,
        endX = stemLeft + stemWidth
    )

    drawRoundRect(
        brush = stemBrush,
        topLeft = Offset(stemLeft, stemTop),
        size = Size(stemWidth, stemBottom - stemTop),
        cornerRadius = CornerRadius(9f * unit, 9f * unit)
    )

    // Specular edge highlight along stem
    val specX = if (isLeft) stemLeft + 3.2f * unit else stemLeft + stemWidth - 3.2f * unit
    drawLine(
        color = Color.White.copy(alpha = 0.26f * alpha),
        start = Offset(specX, stemTop + 14f * unit),
        end = Offset(specX, stemBottom - 10f * unit),
        strokeWidth = 1.6f * unit,
        cap = StrokeCap.Round
    )

    // Bottom metallic charging collar
    drawRoundRect(
        color = Color(0xFF2B2D35).copy(alpha = alpha),
        topLeft = Offset(stemLeft + 1.5f * unit, stemBottom - 7f * unit),
        size = Size(stemWidth - 3f * unit, 5.5f * unit),
        cornerRadius = CornerRadius(3f * unit, 3f * unit)
    )
    drawLine(
        color = metalAccent,
        start = Offset(stemLeft + 3f * unit, stemBottom - 7f * unit),
        end = Offset(stemLeft + stemWidth - 3f * unit, stemBottom - 7f * unit),
        strokeWidth = 1.1f * unit,
        cap = StrokeCap.Round
    )

    // 3. Outer circular CMF acoustic head / touch pad
    val headCenter = Offset(dir * 2f * unit, -22f * unit)
    val headRadius = 18.5f * unit

    // Soft outer rim shadow
    drawCircle(
        color = Color.Black.copy(alpha = 0.16f * alpha),
        radius = headRadius + 1f * unit,
        center = headCenter + Offset(0f, 1.5f * unit)
    )

    // Main circular head housing
    drawCircle(
        brush = Brush.linearGradient(
            colors = listOf(orangeHighlight, orangePrimary, orangeShadow),
            start = headCenter + Offset(-dir * 12f * unit, -14f * unit),
            end = headCenter + Offset(dir * 12f * unit, 14f * unit)
        ),
        radius = headRadius,
        center = headCenter
    )

    // Subtle CMF-style concentric touch cap groove
    drawCircle(
        color = Color.White.copy(alpha = 0.22f * alpha),
        radius = 13.5f * unit,
        center = headCenter,
        style = Stroke(width = 1.2f * unit)
    )
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(orangeHighlight, orangeMid),
            center = headCenter + Offset(-dir * 3f * unit, -4f * unit),
            radius = 12f * unit
        ),
        radius = 12.2f * unit,
        center = headCenter
    )

    // Tiny acoustic mic grille pill on the upper stem
    drawRoundRect(
        color = Color(0xFF2B140C).copy(alpha = 0.7f * alpha),
        topLeft = Offset(-2.2f * unit, 4f * unit),
        size = Size(4.4f * unit, 9f * unit),
        cornerRadius = CornerRadius(2.2f * unit, 2.2f * unit)
    )
}
