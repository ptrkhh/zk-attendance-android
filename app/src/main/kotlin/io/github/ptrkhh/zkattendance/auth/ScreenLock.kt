package io.github.ptrkhh.zkattendance.auth

import android.app.KeyguardManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

const val NO_SCREEN_LOCK = "Set a screen lock in Android settings to write punches."

/**
 * Asks for the phone's screen lock (fingerprint, face, PIN, pattern or password) before one write; each write asks again.
 * Exactly one of the three callbacks comes, on the main thread. A phone with no screen lock gets [onBlocked] and no prompt.
 * The callbacks must not hold [activity]: after a rotation the prompt reports to them, not to the new activity.
 */
fun confirmWithScreenLock(
    activity: FragmentActivity,
    subtitle: String,
    onPassed: () -> Unit,
    onCancelled: () -> Unit,
    onBlocked: () -> Unit,
) {
    if (!activity.getSystemService(KeyguardManager::class.java).isDeviceSecure) return onBlocked()
    val callback = object : BiometricPrompt.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onPassed()

        // the user backed out, or the prompt gave up (too many tries, no way to ask): nothing is written
        override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = onCancelled()
        // onAuthenticationFailed is one wrong try: the prompt stays open
    }
    val info = BiometricPrompt.PromptInfo.Builder()
        .setTitle("Write a permanent punch")
        .setSubtitle(subtitle)
        // with DEVICE_CREDENTIAL there is no negative button: the library throws if one is set
        .setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL)
        .build()
    BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), callback).authenticate(info)
}
