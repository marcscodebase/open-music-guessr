package com.openmusicguessr.app.core.common

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Small wrapper around the platform vibrator. All game haptics go through this helper so the
 * user preference can disable them in one place.
 */
@Singleton
class HapticsHelper @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {

    private val vibrator: Vibrator? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            manager?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }.getOrNull()

    fun tick(enabled: Boolean) {
        if (!enabled) return
        vibrate(18L, 90)
    }

    fun success(enabled: Boolean) {
        if (!enabled) return
        vibrate(40L, 170)
    }

    fun error(enabled: Boolean) {
        if (!enabled) return
        vibrate(60L, 220)
    }

    private fun vibrate(durationMs: Long, amplitude: Int) {
        val device = vibrator ?: return
        runCatching {
            if (device.hasVibrator()) {
                device.vibrate(VibrationEffect.createOneShot(durationMs, amplitude))
            }
        }
    }
}
