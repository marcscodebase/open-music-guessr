package com.openmusicguessr.app.feature.scanner

import android.os.SystemClock
import androidx.camera.core.ImageInfo
import androidx.camera.core.ImageProxy
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.nio.ByteBuffer

class QrCodeAnalyzerTest {

    private var fakeClockMs = 1_000L

    @Before
    fun setUp() {
        fakeClockMs = 1_000L
        mockkStatic(SystemClock::class)
        every { SystemClock.elapsedRealtime() } answers { fakeClockMs }
    }

    @After
    fun tearDown() {
        unmockkStatic(SystemClock::class)
    }

    @Test
    fun `decodes Hitster QR across all rotations`() {
        val payload = "http://www.hitstergame.com/de/aaaa0039/00001"
        val base = renderQrLuminance(payload, size = 240, inverted = false)

        listOf(0, 90, 180, 270).forEach { rotation ->
            val rotated = rotateClockwise(base, size = 240, degrees = rotation)
            val decoded = mutableListOf<String>()
            val analyzer = QrCodeAnalyzer { decoded += it }
            analyzer.analyze(
                mockImageProxy(
                    width = 240,
                    height = 240,
                    rowStride = 240,
                    pixelStride = 1,
                    rotationDegrees = rotation,
                    data = rotated,
                ),
            )
            assertEquals("Failed for rotation=$rotation", listOf(payload), decoded)
        }
    }

    @Test
    fun `decodes QR with rowStride padding and shortened last row`() {
        val payload = "https://hitstergame.com/de/aaaa0039/00003"
        val width = 220
        val height = 220
        val rowStride = 256
        val pixels = renderQrLuminance(payload, size = width, inverted = false)
        // Last row has no trailing rowStride padding (exact `width` bytes remaining).
        val padded = ByteArray((height - 1) * rowStride + width) { 0x7F }
        for (y in 0 until height) {
            System.arraycopy(pixels, y * width, padded, y * rowStride, width)
        }

        val decoded = mutableListOf<String>()
        val analyzer = QrCodeAnalyzer { decoded += it }
        analyzer.analyze(
            mockImageProxy(
                width = width,
                height = height,
                rowStride = rowStride,
                pixelStride = 1,
                rotationDegrees = 0,
                data = padded,
            ),
        )
        assertEquals(listOf(payload), decoded)
    }

    @Test
    fun `decodes QR with pixelStride of 2`() {
        val payload = "https://hitstergame.com/de/aaaa0039/00012"
        val width = 220
        val height = 220
        val pixelStride = 2
        val rowStride = width * pixelStride + 16
        val pixels = renderQrLuminance(payload, size = width, inverted = false)
        val interleaved = ByteArray(height * rowStride) { 0x33 }
        for (y in 0 until height) {
            for (x in 0 until width) {
                interleaved[y * rowStride + x * pixelStride] = pixels[y * width + x]
            }
        }

        val decoded = mutableListOf<String>()
        val analyzer = QrCodeAnalyzer { decoded += it }
        analyzer.analyze(
            mockImageProxy(
                width = width,
                height = height,
                rowStride = rowStride,
                pixelStride = pixelStride,
                rotationDegrees = 0,
                data = interleaved,
            ),
        )
        assertEquals(listOf(payload), decoded)
    }

    @Test
    fun `decodes inverted luminance QR for glossy or dark cards`() {
        val payload = "http://www.hitstergame.com/de/aaaa0039/00042"
        val inverted = renderQrLuminance(payload, size = 240, inverted = true)

        val decoded = mutableListOf<String>()
        val analyzer = QrCodeAnalyzer { decoded += it }
        analyzer.analyze(
            mockImageProxy(
                width = 240,
                height = 240,
                rowStride = 240,
                pixelStride = 1,
                rotationDegrees = 0,
                data = inverted,
            ),
        )
        assertEquals(listOf(payload), decoded)
    }

    @Test
    fun `paused analyzer suppresses decoding and closes frame`() {
        val payload = "http://www.hitstergame.com/de/aaaa0039/00001"
        val data = renderQrLuminance(payload, size = 240, inverted = false)
        var closed = false
        val image = mockImageProxy(
            width = 240,
            height = 240,
            rowStride = 240,
            pixelStride = 1,
            rotationDegrees = 0,
            data = data,
            onClose = { closed = true },
        )

        val decoded = mutableListOf<String>()
        val analyzer = QrCodeAnalyzer(isPaused = { true }) { decoded += it }
        analyzer.analyze(image)

        assertTrue(decoded.isEmpty())
        assertTrue(closed)
    }

    @Test
    fun `decodes WireGuard config QR payload`() {
        val config = """
            [Interface]
            PrivateKey = AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=
            Address = 10.0.0.2/32
            [Peer]
            PublicKey = BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB=
            Endpoint = vpn.example.com:51820
            AllowedIPs = 192.168.1.0/24
        """.trimIndent()
        val data = renderQrLuminance(config, size = 320, inverted = false)

        val decoded = mutableListOf<String>()
        val analyzer = QrCodeAnalyzer { decoded += it }
        analyzer.analyze(
            mockImageProxy(
                width = 320,
                height = 320,
                rowStride = 320,
                pixelStride = 1,
                rotationDegrees = 0,
                data = data,
            ),
        )
        assertEquals(listOf(config), decoded)
    }

    @Test
    fun `decodes non-square frame across all rotations`() {
        val payload = "http://www.hitstergame.com/de/aaaa0039/00001"
        val srcW = 320
        val srcH = 240
        val base = renderQrRectLuminance(payload, width = srcW, height = srcH, qrSize = 180)

        listOf(0, 90, 180, 270).forEach { rotation ->
            val (data, w, h) = rotateRectCCW(base, srcW, srcH, rotation)
            val decoded = mutableListOf<String>()
            val analyzer = QrCodeAnalyzer { decoded += it }
            analyzer.analyze(
                mockImageProxy(
                    width = w,
                    height = h,
                    rowStride = w,
                    pixelStride = 1,
                    rotationDegrees = rotation,
                    data = data,
                ),
            )
            assertEquals("Failed for non-square rotation=$rotation", listOf(payload), decoded)
        }
    }

    private fun renderQrRectLuminance(payload: String, width: Int, height: Int, qrSize: Int): ByteArray {
        val qr = renderQrLuminance(payload, size = qrSize, inverted = false)
        val out = ByteArray(width * height) { 0xFF.toByte() }
        val ox = (width - qrSize) / 2
        val oy = (height - qrSize) / 2
        for (y in 0 until qrSize) {
            System.arraycopy(qr, y * qrSize, out, (y + oy) * width + ox, qrSize)
        }
        return out
    }

    private fun rotateRectCCW(src: ByteArray, width: Int, height: Int, degrees: Int): Triple<ByteArray, Int, Int> {
        val normalized = ((degrees % 360) + 360) % 360
        if (normalized == 0) return Triple(src, width, height)
        val dst = ByteArray(src.size)
        return when (normalized) {
            90 -> {
                for (y in 0 until height) {
                    for (x in 0 until width) {
                        dst[(width - 1 - x) * height + y] = src[y * width + x]
                    }
                }
                Triple(dst, height, width)
            }

            180 -> {
                for (i in src.indices) dst[src.size - 1 - i] = src[i]
                Triple(dst, width, height)
            }

            270 -> {
                for (y in 0 until height) {
                    for (x in 0 until width) {
                        dst[x * height + (height - 1 - y)] = src[y * width + x]
                    }
                }
                Triple(dst, height, width)
            }

            else -> Triple(src, width, height)
        }
    }

    private fun renderQrLuminance(payload: String, size: Int, inverted: Boolean): ByteArray {
        val writer = QRCodeWriter()
        val hints = mapOf(
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
            EncodeHintType.MARGIN to 4,
        )
        val matrix = writer.encode(payload, BarcodeFormat.QR_CODE, size, size, hints)
        val bg: Byte = if (inverted) 0x00 else 0xFF.toByte()
        val fg: Byte = if (inverted) 0xFF.toByte() else 0x00
        return ByteArray(size * size) { idx ->
            val x = idx % size
            val y = idx / size
            if (matrix.get(x, y)) fg else bg
        }
    }

    private fun rotateClockwise(src: ByteArray, size: Int, degrees: Int): ByteArray {
        val normalized = ((degrees % 360) + 360) % 360
        if (normalized == 0) return src
        val out = ByteArray(src.size)
        for (y in 0 until size) {
            for (x in 0 until size) {
                val (dx, dy) = when (normalized) {
                    90 -> (size - 1 - y) to x
                    180 -> (size - 1 - x) to (size - 1 - y)
                    270 -> y to (size - 1 - x)
                    else -> x to y
                }
                out[dy * size + dx] = src[y * size + x]
            }
        }
        return out
    }

    private fun mockImageProxy(
        width: Int,
        height: Int,
        rowStride: Int,
        pixelStride: Int,
        rotationDegrees: Int,
        data: ByteArray,
        onClose: () -> Unit = {},
    ): ImageProxy {
        val buffer = ByteBuffer.wrap(data)
        val plane = mockk<ImageProxy.PlaneProxy> {
            every { this@mockk.buffer } returns buffer
            every { this@mockk.rowStride } returns rowStride
            every { this@mockk.pixelStride } returns pixelStride
        }
        val info = mockk<ImageInfo> {
            every { this@mockk.rotationDegrees } returns rotationDegrees
        }
        return mockk(relaxed = true) {
            every { this@mockk.width } returns width
            every { this@mockk.height } returns height
            every { this@mockk.planes } returns arrayOf(plane)
            every { this@mockk.imageInfo } returns info
            every { close() } answers { onClose() }
        }
    }
}
