package com.openmusicguessr.app.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalView
import com.openmusicguessr.app.ui.theme.ElectricCyan
import com.openmusicguessr.app.ui.theme.NeonMagenta
import com.openmusicguessr.app.ui.theme.Obsidian
import com.openmusicguessr.app.ui.theme.WarmGold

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

/** Neon mystery vinyl. Never renders any track metadata. */
@Composable
fun MysteryVinyl(
    spinning: Boolean,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "vinyl")
    val rotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (spinning) 6_000 else 24_000,
                easing = LinearEasing,
            ),
        ),
        label = "rotation",
    )
    Canvas(modifier = modifier) {
        val radius = size.minDimension / 2f
        drawCircle(color = NeonMagenta, radius = radius)
        drawCircle(color = Obsidian, radius = radius * 0.82f)
        rotate(if (spinning) rotation else 0f) {
            drawCircle(color = Color(0xFF2A2748), radius = radius * 0.66f)
            drawCircle(color = ElectricCyan, radius = radius * 0.22f)
            drawCircle(color = WarmGold, radius = radius * 0.05f)
        }
    }
}
