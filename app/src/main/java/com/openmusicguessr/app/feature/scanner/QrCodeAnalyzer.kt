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
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer

/**
 * CameraX analyzer that decodes QR codes from the Y (luminance) plane.
 * Reuses buffers across frames, handles row/pixel stride safely, rotates luminance bytes directly
 * (ZXing's PlanarYUVLuminanceSource does not support rotateCounterClockwise), tries Hybrid and
 * GlobalHistogram binarizers (normal + inverted luminance for glossy/dark cards), falls back to
 * unrotated decoding, throttles attempts, and de-duplicates repeated payloads.
 */
class QrCodeAnalyzer(
    private val isPaused: () -> Boolean = { false },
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

    private var luminanceBuffer = ByteArray(0)
    private var rotatedBuffer = ByteArray(0)
    private var rowBuffer = ByteArray(0)

    @Volatile
    private var lastAttemptAtMs = 0L

    @Volatile
    private var lastPayload: String? = null

    @Volatile
    private var lastPayloadAtMs = 0L

    fun resetDedupe() {
        lastPayload = null
        lastPayloadAtMs = 0L
    }

    override fun analyze(image: ImageProxy) {
        try {
            if (isPaused()) return
            val now = SystemClock.elapsedRealtime()
            if (now - lastAttemptAtMs < DECODE_THROTTLE_MS) return
            lastAttemptAtMs = now

            val payload = decode(image) ?: return
            if (payload.isBlank()) return
            if (payload == lastPayload && now - lastPayloadAtMs < DEDUPE_WINDOW_MS) return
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
        val rotation = ((image.imageInfo.rotationDegrees % 360) + 360) % 360

        val (rotData, rotWidth, rotHeight) = rotateLuminance(luminance, width, height, rotation)
        val rotatedSource: LuminanceSource = PlanarYUVLuminanceSource(
            rotData,
            rotWidth,
            rotHeight,
            0,
            0,
            rotWidth,
            rotHeight,
            false,
        )

        decodeWithFallbacks(rotatedSource)?.let { return it }

        if (rotation != 0) {
            val baseSource: LuminanceSource = PlanarYUVLuminanceSource(
                luminance,
                width,
                height,
                0,
                0,
                width,
                height,
                false,
            )
            decodeWithFallbacks(baseSource)?.let { return it }
        }
        return null
    }

    /**
     * Rotates the raw Y-plane bytes clockwise by [rotationDegrees] (0, 90, 180, or 270) so the
     * resulting buffer is upright for ZXing without calling PlanarYUVLuminanceSource.rotate*.
     */
    private fun rotateLuminance(
        src: ByteArray,
        width: Int,
        height: Int,
        rotationDegrees: Int,
    ): Triple<ByteArray, Int, Int> {
        if (rotationDegrees == 0) return Triple(src, width, height)
        val size = width * height
        if (rotatedBuffer.size != size) {
            rotatedBuffer = ByteArray(size)
        }
        val dst = rotatedBuffer
        return when (rotationDegrees) {
            90 -> {
                for (y in 0 until height) {
                    val srcRow = y * width
                    val dstX = height - 1 - y
                    for (x in 0 until width) {
                        dst[x * height + dstX] = src[srcRow + x]
                    }
                }
                Triple(dst, height, width)
            }

            180 -> {
                for (i in 0 until size) {
                    dst[size - 1 - i] = src[i]
                }
                Triple(dst, width, height)
            }

            270 -> {
                for (y in 0 until height) {
                    val srcRow = y * width
                    for (x in 0 until width) {
                        val dstY = width - 1 - x
                        dst[dstY * height + y] = src[srcRow + x]
                    }
                }
                Triple(dst, height, width)
            }

            else -> Triple(src, width, height)
        }
    }

    private fun decodeWithFallbacks(source: LuminanceSource): String? {
        decodeHybrid(source)?.let { return it }
        decodeGlobal(source)?.let { return it }
        val inverted = source.invert()
        decodeHybrid(inverted)?.let { return it }
        return decodeGlobal(inverted)
    }

    private fun decodeHybrid(source: LuminanceSource): String? = runCatching {
        val result = reader.decodeWithState(BinaryBitmap(HybridBinarizer(source)))
        reader.reset()
        result.text
    }.getOrElse {
        reader.reset()
        null
    }

    private fun decodeGlobal(source: LuminanceSource): String? = runCatching {
        val result = reader.decodeWithState(BinaryBitmap(GlobalHistogramBinarizer(source)))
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
        if (width <= 0 || height <= 0 || rowStride <= 0 || pixelStride <= 0) return null

        val requiredSize = width * height
        if (luminanceBuffer.size != requiredSize) {
            luminanceBuffer = ByteArray(requiredSize)
        }
        val output = luminanceBuffer
        val limit = buffer.limit()

        if (pixelStride == 1 && rowStride == width) {
            buffer.position(0)
            val length = minOf(requiredSize, buffer.remaining())
            buffer.get(output, 0, length)
            if (length < requiredSize) {
                output.fill(0, length, requiredSize)
            }
            return output
        }

        if (rowBuffer.size < rowStride) {
            rowBuffer = ByteArray(rowStride)
        }
        val row = rowBuffer

        if (pixelStride == 1) {
            for (y in 0 until height) {
                val position = y * rowStride
                val dstOffset = y * width
                if (position >= limit) {
                    output.fill(0, dstOffset, requiredSize)
                    break
                }
                buffer.position(position)
                val length = minOf(rowStride, limit - position)
                buffer.get(row, 0, length)
                val copyWidth = minOf(width, length)
                System.arraycopy(row, 0, output, dstOffset, copyWidth)
                if (copyWidth < width) {
                    output.fill(0, dstOffset + copyWidth, dstOffset + width)
                }
            }
        } else {
            for (y in 0 until height) {
                val position = y * rowStride
                val dstOffset = y * width
                if (position >= limit) {
                    output.fill(0, dstOffset, requiredSize)
                    break
                }
                buffer.position(position)
                val length = minOf(rowStride, limit - position)
                buffer.get(row, 0, length)
                for (x in 0 until width) {
                    val sourceIndex = x * pixelStride
                    output[dstOffset + x] = if (sourceIndex < length) row[sourceIndex] else 0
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
