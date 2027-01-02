package com.guardianai.app.ui

import android.content.Context
import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView

/**
 * For hot lists, animate graphicsLayer alpha, translationX/Y, scaleX/Y, and rotationZ.
 * Never animate layout width, height, or padding.
 */
object GuardianMotion {
    const val screenTransitionShortMillis = 220
    const val screenTransitionStandardMillis = 320
    const val pressScale = 0.97f

    val screenTransitionEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

    fun <T> snappyControlSpring(): SpringSpec<T> =
        spring(dampingRatio = 0.82f, stiffness = 520f)

    fun <T> calmSheetSpring(): SpringSpec<T> =
        spring(dampingRatio = 0.9f, stiffness = 340f)
}

@Composable
fun rememberGuardianReducedMotion(): Boolean {
    val context = LocalContext.current
    val reducedMotion = remember(context) {
        mutableStateOf(readReducedMotion(context))
    }

    DisposableEffect(context) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                reducedMotion.value = readReducedMotion(context)
            }
        }
        var registered = false
        try {
            context.contentResolver.registerContentObserver(
                Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE),
                false,
                observer,
            )
            registered = true
        } catch (_: Exception) {
            reducedMotion.value = readReducedMotion(context)
        }
        onDispose {
            if (registered) {
                context.contentResolver.unregisterContentObserver(observer)
            }
        }
    }

    return reducedMotion.value
}

private fun readReducedMotion(context: Context): Boolean =
    try {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        ) == 0f
    } catch (_: Exception) {
        false
    }

class GuardianHaptics internal constructor(private val view: View) {
    fun toggle() = view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)

    fun confirm() = view.performHapticFeedback(
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.CONFIRM
        } else {
            HapticFeedbackConstants.VIRTUAL_KEY
        },
    )

    fun error() = view.performHapticFeedback(
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.REJECT
        } else {
            HapticFeedbackConstants.LONG_PRESS
        },
    )

    fun sosTick() = view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
}

@Composable
fun rememberGuardianHaptics(): GuardianHaptics {
    val view = LocalView.current
    return remember(view) { GuardianHaptics(view) }
}
