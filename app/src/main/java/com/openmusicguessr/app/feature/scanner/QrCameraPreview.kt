package com.openmusicguessr.app.feature.scanner

import android.util.Size
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.openmusicguessr.app.R
import com.openmusicguessr.app.ui.theme.ElectricCyan
import java.util.concurrent.Executors

/**
 * Full-screen CameraX preview with a 1280×720-targeted analysis pipeline, pause support, flash
 * capability detection, and tap-to-focus with visual ring feedback.
 */
@Composable
fun QrCameraPreview(
    hasPermission: Boolean,
    torchEnabled: Boolean,
    paused: Boolean = false,
    modifier: Modifier = Modifier,
    onDecoded: (String) -> Unit,
    onCameraError: (String) -> Unit,
    onHasFlashChanged: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnDecoded by rememberUpdatedState(onDecoded)
    val currentOnError by rememberUpdatedState(onCameraError)
    val currentOnHasFlashChanged by rememberUpdatedState(onHasFlashChanged)
    val currentPaused by rememberUpdatedState(paused)

    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    var activeAnalyzer by remember { mutableStateOf<QrCodeAnalyzer?>(null) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var focusPoint by remember { mutableStateOf<Offset?>(null) }
    var focusTrigger by remember { mutableIntStateOf(0) }
    val focusAlpha = remember { Animatable(0f) }
    val focusScale = remember { Animatable(1.5f) }

    LaunchedEffect(paused, activeAnalyzer) {
        if (!paused) {
            activeAnalyzer?.resetDedupe()
        }
    }

    LaunchedEffect(focusTrigger) {
        if (focusTrigger == 0) return@LaunchedEffect
        focusAlpha.snapTo(1f)
        focusScale.snapTo(1.5f)
        focusScale.animateTo(1f, animationSpec = tween(durationMillis = 180))
        focusAlpha.animateTo(0f, animationSpec = tween(durationMillis = 520))
    }

    Box(modifier = modifier) {
        AndroidView(
            factory = { previewView },
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        focusPoint = offset
                        focusTrigger += 1
                        val activeCamera = camera ?: return@detectTapGestures
                        runCatching {
                            val point = previewView.meteringPointFactory.createPoint(offset.x, offset.y)
                            activeCamera.cameraControl.startFocusAndMetering(
                                FocusMeteringAction.Builder(point).build(),
                            )
                        }
                    }
                },
        )

        focusPoint?.let { point ->
            if (focusAlpha.value > 0.01f) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val radius = 32.dp.toPx() * focusScale.value
                    drawCircle(
                        color = ElectricCyan.copy(alpha = focusAlpha.value),
                        radius = radius,
                        center = point,
                        style = Stroke(width = 2.dp.toPx()),
                    )
                    drawCircle(
                        color = Color.White.copy(alpha = focusAlpha.value * 0.45f),
                        radius = 4.dp.toPx(),
                        center = point,
                    )
                }
            }
        }
    }

    DisposableEffect(hasPermission, lifecycleOwner) {
        if (!hasPermission) {
            currentOnHasFlashChanged(false)
            return@DisposableEffect onDispose { }
        }

        val providerFuture = ProcessCameraProvider.getInstance(context)
        val executor = Executors.newSingleThreadExecutor()
        val analyzer = QrCodeAnalyzer(
            isPaused = { currentPaused },
            onDecoded = { payload -> currentOnDecoded(payload) },
        )
        activeAnalyzer = analyzer
        var provider: ProcessCameraProvider? = null
        var activeAnalysis: ImageAnalysis? = null
        var disposed = false

        providerFuture.addListener(
            {
                if (disposed) return@addListener
                try {
                    val resolved = providerFuture.get()
                    provider = resolved
                    val preview = Preview.Builder().build().also {
                        it.surfaceProvider = previewView.surfaceProvider
                    }
                    val resolutionSelector = ResolutionSelector.Builder()
                        .setResolutionStrategy(
                            ResolutionStrategy(
                                Size(1280, 720),
                                ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                            ),
                        )
                        .build()
                    val analysis = ImageAnalysis.Builder()
                        .setResolutionSelector(resolutionSelector)
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()
                    activeAnalysis = analysis
                    analysis.setAnalyzer(executor, analyzer)

                    resolved.unbindAll()
                    val boundCamera = resolved.bindToLifecycle(
                        lifecycleOwner,
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        preview,
                        analysis,
                    )
                    camera = boundCamera
                    currentOnHasFlashChanged(boundCamera.cameraInfo.hasFlashUnit())
                } catch (_: Throwable) {
                    if (!disposed) {
                        currentOnHasFlashChanged(false)
                        currentOnError(context.getString(R.string.scanner_camera_error))
                    }
                }
            },
            ContextCompat.getMainExecutor(context),
        )

        onDispose {
            disposed = true
            camera = null
            if (activeAnalyzer === analyzer) activeAnalyzer = null
            runCatching { activeAnalysis?.clearAnalyzer() }
            runCatching { provider?.unbindAll() }
            runCatching { executor.shutdown() }
        }
    }

    LaunchedEffect(torchEnabled, camera) {
        val activeCamera = camera ?: return@LaunchedEffect
        if (activeCamera.cameraInfo.hasFlashUnit()) {
            runCatching { activeCamera.cameraControl.enableTorch(torchEnabled) }
        }
    }
}
