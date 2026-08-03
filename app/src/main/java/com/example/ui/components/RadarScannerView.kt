package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
fun RadarScannerView(
    isScanning: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 260.dp
) {
    val infiniteTransition = rememberInfiniteTransition(label = "RadarTransition")

    val angle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "RadarSweep"
    )

    val pulseRadius by infiniteTransition.animateFloat(
        initialValue = 0.2f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "RadarPulse"
    )

    val primaryColor = MaterialTheme.colorScheme.primary

    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.toPx() / 2, size.toPx() / 2)
            val maxRadius = size.toPx() / 2

            // Concentric rings
            drawCircle(
                color = primaryColor.copy(alpha = 0.15f),
                radius = maxRadius,
                center = center,
                style = Stroke(width = 1.5f.dp.toPx())
            )
            drawCircle(
                color = primaryColor.copy(alpha = 0.12f),
                radius = maxRadius * 0.66f,
                center = center,
                style = Stroke(width = 1.5f.dp.toPx())
            )
            drawCircle(
                color = primaryColor.copy(alpha = 0.1f),
                radius = maxRadius * 0.33f,
                center = center,
                style = Stroke(width = 1.5f.dp.toPx())
            )

            // Scanning pulse wave
            if (isScanning) {
                drawCircle(
                    color = primaryColor.copy(alpha = (1.0f - pulseRadius) * 0.3f),
                    radius = maxRadius * pulseRadius,
                    center = center,
                    style = Stroke(width = 3.dp.toPx())
                )

                // Sweep line
                val endX = center.x + maxRadius * Math.cos(Math.toRadians(angle.toDouble())).toFloat()
                val endY = center.y + maxRadius * Math.sin(Math.toRadians(angle.toDouble())).toFloat()

                drawLine(
                    color = primaryColor.copy(alpha = 0.8f),
                    start = center,
                    end = Offset(endX, endY),
                    strokeWidth = 2.dp.toPx()
                )
            }
        }

        // Center device icon / dot
        Box(
            modifier = Modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(primaryColor)
        )
    }
}
