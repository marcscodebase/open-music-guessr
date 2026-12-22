package com.openmusicguessr.app.feature.scanner

import android.os.SystemClock
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer

/**
 * CameraX analyzer that decodes QR codes from the Y (luminance) plane. It handles row/pixel
 * stride correctly, rotates by the reported image rotation, tries an inverted luminance pass for
 * glossy cards, throttles decoding and de-duplicates the same payload.
 */
class QrCodeAnalyzer(
    private val onDecoded: (String) -> Unit,
) : ImageAnalysis.Analyzer {

    private val reader = MultiFormatReader().apply {
        setHints(
            mapOf(
                DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                DecodeHintType.TRY_HARDER to true,
            ),
        )
    }

    private var lastAttemptAtMs = 0L
    private var lastPayload: String? = null
    private var lastPayloadAtMs = 0L

    override fun analyze(image: ImageProxy) {
        try {
            val now = SystemClock.elapsedRealtime()
            if (now - lastAttemptAtMs < DECODE_THROTTLE_MS) return
            lastAttemptAtMs = now

            val payload = decode(image) ?: return
            if (payload.isBlank()) return
            val previousAt = lastPayloadAtMs
            if (payload == lastPayload && now - previousAt < DEDUPE_WINDOW_MS) return
            lastPayload = payload
            lastPayloadAtMs = now
            onDecoded(payload)
        } catch (_: Throwable) {
            // A single bad frame must never crash the camera pipeline.
        } finally {
            image.close()
        }
    }

    private fun decode(image: ImageProxy): String? {
        val luminance = extractLuminance(image) ?: return null
        val width = image.width
        val height = image.height
        var source: LuminanceSource = PlanarYUVLuminanceSource(
            luminance,
            width,
            height,
            0,
            0,
            width,
            height,
            false,
        )

        source = when (image.imageInfo.rotationDegrees % 360) {
            90, 270 -> source.rotateCounterClockwise()
            180 -> source.rotateCounterClockwise().rotateCounterClockwise()
            else -> source
        }

        decodeSource(source)?.let { return it }
        return decodeSource(source.invert())
    }

    private fun decodeSource(source: LuminanceSource): String? = runCatching {
        val bitmap = BinaryBitmap(HybridBinarizer(source))
        val result = reader.decodeWithState(bitmap)
        reader.reset()
        result.text
    }.getOrElse {
        reader.reset()
        null
    }

    private fun extractLuminance(image: ImageProxy): ByteArray? {
        val plane = image.planes.firstOrNull() ?: return null
        val buffer = plane.buffer
        val width = image.width
        val height = image.height
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        if (width <= 0 || height <= 0) return null

        val output = ByteArray(width * height)
        if (pixelStride == 1) {
            val row = ByteArray(rowStride)
            for (y in 0 until height) {
                val position = y * rowStride
                if (position >= buffer.limit()) break
                buffer.position(position)
                val length = minOf(rowStride, buffer.remaining())
                buffer.get(row, 0, length)
                System.arraycopy(row, 0, output, y * width, width)
            }
        } else {
            val row = ByteArray(rowStride)
            var outputIndex = 0
            for (y in 0 until height) {
                val position = y * rowStride
                if (position >= buffer.limit()) break
                buffer.position(position)
                val length = minOf(rowStride, buffer.remaining())
                buffer.get(row, 0, length)
                for (x in 0 until width) {
                    val sourceIndex = x * pixelStride
                    if (sourceIndex >= length) break
                    output[outputIndex++] = row[sourceIndex]
                }
            }
        }
        return output
    }

    private companion object {
        const val DECODE_THROTTLE_MS = 150L
        const val DEDUPE_WINDOW_MS = 2_500L
    }
}
