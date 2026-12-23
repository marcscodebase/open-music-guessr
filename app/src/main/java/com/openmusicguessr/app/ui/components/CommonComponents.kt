package com.openmusicguessr.app.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.openmusicguessr.app.ui.theme.Amber
import com.openmusicguessr.app.ui.theme.AmberDark
import com.openmusicguessr.app.ui.theme.ElectricCyan
import com.openmusicguessr.app.ui.theme.NeonMagenta
import com.openmusicguessr.app.ui.theme.SuccessGreen
import com.openmusicguessr.app.ui.theme.SuccessGreenDark
import com.openmusicguessr.app.ui.theme.WarmGold

@Composable
fun successContentColor(): Color =
    if (MaterialTheme.colorScheme.background.luminance() < 0.5f) {
        SuccessGreen
    } else {
        SuccessGreenDark
    }

@Composable
fun warningContentColor(): Color =
    if (MaterialTheme.colorScheme.background.luminance() < 0.5f) {
        Amber
    } else {
        AmberDark
    }

@Composable
fun errorDotColor(): Color = MaterialTheme.colorScheme.error

@Composable
fun inactiveDotColor(): Color = MaterialTheme.colorScheme.onSurfaceVariant

@Composable
fun KeepScreenOn(enabled: Boolean) {
    val view = LocalView.current
    DisposableEffect(enabled) {
        val window = view.context.findActivity()?.window
        if (enabled) {
            window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
}

private tailrec fun android.content.Context.findActivity(): android.app.Activity? = when (this) {
    is android.app.Activity -> this
    is android.content.ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * Stylized neon mystery vinyl with grooves, radial glow, specular sheen, and smooth angle
 * preservation when playback pauses. Never renders any track metadata.
 */
@Composable
fun MysteryVinyl(
    spinning: Boolean,
    modifier: Modifier = Modifier,
) {
    var angle by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(spinning) {
        if (!spinning) return@LaunchedEffect
        var lastNanos = 0L
        while (true) {
            withFrameNanos { frameNanos ->
                if (lastNanos != 0L) {
                    val deltaSec = (frameNanos - lastNanos) / 1_000_000_000f
                    angle = (angle + deltaSec * 52f) % 360f
                }
                lastNanos = frameNanos
            }
        }
    }

    val glowTransition = rememberInfiniteTransition(label = "vinylGlow")
    val glowAlpha by glowTransition.animateFloat(
        initialValue = if (spinning) 0.36f else 0.18f,
        targetValue = if (spinning) 0.62f else 0.30f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1_800, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "glowAlpha",
    )

    Canvas(modifier = modifier) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val radius = size.minDimension / 2f
        val discRadius = radius * 0.88f

        // Ambient neon halo behind the record.
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    NeonMagenta.copy(alpha = glowAlpha),
                    ElectricCyan.copy(alpha = glowAlpha * 0.35f),
                    Color.Transparent,
                ),
                center = center,
                radius = radius * 1.06f,
            ),
            radius = radius,
            center = center,
        )

        // Outer neon rim.
        drawCircle(
            brush = Brush.sweepGradient(
                colors = listOf(NeonMagenta, ElectricCyan, WarmGold.copy(alpha = 0.7f), NeonMagenta),
                center = center,
            ),
            radius = discRadius,
            center = center,
        )

        // Deep dark vinyl platter.
        drawCircle(
            color = Color(0xFF0E0C1A),
            radius = discRadius * 0.94f,
            center = center,
        )

        rotate(degrees = angle, pivot = center) {
            // Subtle vinyl grooves.
            val grooveFactors = listOf(0.84f, 0.76f, 0.68f, 0.60f, 0.52f, 0.44f)
            grooveFactors.forEachIndexed { idx, factor ->
                drawCircle(
                    color = Color.White.copy(alpha = if (idx % 2 == 0) 0.08f else 0.04f),
                    radius = discRadius * factor,
                    center = center,
                    style = Stroke(width = 1.2.dp.toPx()),
                )
            }

            // Rotating specular sheen wedge so rotation feels tactile.
            drawArc(
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.22f),
                        Color.Transparent,
                    ),
                ),
                startAngle = -38f,
                sweepAngle = 44f,
                useCenter = true,
                topLeft = Offset(center.x - discRadius * 0.88f, center.y - discRadius * 0.88f),
                size = androidx.compose.ui.geometry.Size(discRadius * 1.76f, discRadius * 1.76f),
            )
            drawArc(
                brush = Brush.linearGradient(
                    colors = listOf(
                        ElectricCyan.copy(alpha = 0.16f),
                        Color.Transparent,
                    ),
                ),
                startAngle = 142f,
                sweepAngle = 44f,
                useCenter = true,
                topLeft = Offset(center.x - discRadius * 0.88f, center.y - discRadius * 0.88f),
                size = androidx.compose.ui.geometry.Size(discRadius * 1.76f, discRadius * 1.76f),
            )

            // Center mystery label.
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(ElectricCyan, Color(0xFF0097B2)),
                    center = center,
                    radius = discRadius * 0.34f,
                ),
                radius = discRadius * 0.32f,
                center = center,
            )
            drawCircle(
                color = NeonMagenta,
                radius = discRadius * 0.24f,
                center = center,
                style = Stroke(width = 2.dp.toPx()),
            )
            // Tiny directional notch on label to make rotation unmistakable.
            drawCircle(
                color = Color.White.copy(alpha = 0.85f),
                radius = discRadius * 0.035f,
                center = Offset(center.x, center.y - discRadius * 0.16f),
            )
        }

        // Spindle hole.
        drawCircle(
            color = WarmGold,
            radius = discRadius * 0.07f,
            center = center,
        )
        drawCircle(
            color = Color(0xFF0E0C1A),
            radius = discRadius * 0.035f,
            center = center,
        )
    }
}

@Composable
fun StatusPill(
    text: String,
    dotColor: Color,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .background(dotColor, CircleShape),
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(start = 4.dp, top = 4.dp),
    )
}

@Composable
fun EmptyStateView(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.size(72.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(34.dp),
                )
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        if (!subtitle.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}
