package app.hamta.messenger.ui

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * Utility functions for the ChatViewModel
 */
object ChatViewModelUtils {
    
    /**
     * Trigger haptic feedback
     */
    fun triggerHapticFeedback(context: Context) {
        try {
            val vibratorManager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
            val vibrator = vibratorManager.defaultVibrator
            vibrator.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK))
        } catch (e: Exception) {
            // Silently ignore vibration errors
        }
    }
}
