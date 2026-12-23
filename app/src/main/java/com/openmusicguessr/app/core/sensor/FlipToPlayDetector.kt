package com.openmusicguessr.app.core.sensor

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import kotlin.math.abs

/**
 * Detects a deliberate face-down flip (z < -8, |x| < 4.5, |y| < 4.5 sustained for 350 ms) using
 * TYPE_GRAVITY when present, otherwise TYPE_ACCELEROMETER with a low-pass filter.
 */
class FlipToPlayDetector(
    context: Context,
    private val onFaceDown: () -> Unit,
    private val onFaceUp: () -> Unit,
) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val gravitySensor = sensorManager?.getDefaultSensor(Sensor.TYPE_GRAVITY)
    private val accelerometer = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val sensor: Sensor? = gravitySensor ?: accelerometer

    val hasSensor: Boolean
        get() = sensor != null

    private var filteredX = 0f
    private var filteredY = 0f
    private var filteredZ = 0f
    private var hasFilteredSample = false

    private var faceDownSince = 0L
    private var faceUpSince = 0L
    private var faceDownTriggered = false
    private var faceUpTriggered = false

    fun start() {
        val active = sensor ?: return
        runCatching {
            sensorManager?.registerListener(
                this,
                active,
                SensorManager.SENSOR_DELAY_GAME,
            )
        }
    }

    fun stop() {
        runCatching { sensorManager?.unregisterListener(this) }
        faceDownSince = 0L
        faceUpSince = 0L
        faceDownTriggered = false
        // Keep faceUpTriggered: resuming playback while the phone still lies face-up must not
        // immediately pause again. It resets when the device leaves the face-up orientation.
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type != sensor?.type) return
        val x = event.values.getOrNull(0) ?: return
        val y = event.values.getOrNull(1) ?: return
        val z = event.values.getOrNull(2) ?: return

        val isGravity = event.sensor.type == Sensor.TYPE_GRAVITY
        val gx: Float
        val gy: Float
        val gz: Float
        if (isGravity || !hasFilteredSample) {
            gx = x
            gy = y
            gz = z
            hasFilteredSample = true
        } else {
            filteredX = LOW_PASS_ALPHA * filteredX + (1f - LOW_PASS_ALPHA) * x
            filteredY = LOW_PASS_ALPHA * filteredY + (1f - LOW_PASS_ALPHA) * y
            filteredZ = LOW_PASS_ALPHA * filteredZ + (1f - LOW_PASS_ALPHA) * z
            gx = filteredX
            gy = filteredY
            gz = filteredZ
        }
        filteredX = gx
        filteredY = gy
        filteredZ = gz

        val now = SystemClock.elapsedRealtime()
        val isFaceDown = gz < FACE_DOWN_Z && abs(gx) < FACE_DOWN_XY && abs(gy) < FACE_DOWN_XY
        val isFaceUp = gz > FACE_UP_Z && abs(gx) < FACE_DOWN_XY && abs(gy) < FACE_DOWN_XY

        if (isFaceDown) {
            if (faceDownSince == 0L) faceDownSince = now
            if (!faceDownTriggered && now - faceDownSince >= FACE_DOWN_SUSTAIN_MS) {
                faceDownTriggered = true
                onFaceDown()
            }
        } else {
            faceDownSince = 0L
            faceDownTriggered = false
        }

        if (isFaceUp) {
            if (faceUpSince == 0L) faceUpSince = now
            if (!faceUpTriggered && now - faceUpSince >= FACE_UP_SUSTAIN_MS) {
                faceUpTriggered = true
                onFaceUp()
            }
        } else {
            faceUpSince = 0L
            faceUpTriggered = false
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private companion object {
        const val LOW_PASS_ALPHA = 0.8f
        const val FACE_DOWN_Z = -8.0f
        const val FACE_UP_Z = 8.0f
        const val FACE_DOWN_XY = 4.5f
        const val FACE_DOWN_SUSTAIN_MS = 350L
        const val FACE_UP_SUSTAIN_MS = 600L
    }
}
