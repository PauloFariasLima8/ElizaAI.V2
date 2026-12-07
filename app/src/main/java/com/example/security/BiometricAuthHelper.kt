package com.example.security

import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

enum class BiometricCapabilityStatus {
    BIOMETRIC_AVAILABLE,
    DEVICE_CREDENTIAL_ONLY,
    UNAVAILABLE
}

object BiometricAuthHelper {

    private const val ALLOWED_STRONG_AND_WEAK =
        BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.BIOMETRIC_WEAK

    private const val ALLOWED_WITH_CREDENTIAL =
        ALLOWED_STRONG_AND_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL

    fun getCapabilityStatus(context: Context): BiometricCapabilityStatus {
        val manager = BiometricManager.from(context)
        return when (manager.canAuthenticate(ALLOWED_STRONG_AND_WEAK)) {
            BiometricManager.BIOMETRIC_SUCCESS -> BiometricCapabilityStatus.BIOMETRIC_AVAILABLE
            else -> if (manager.canAuthenticate(ALLOWED_WITH_CREDENTIAL) == BiometricManager.BIOMETRIC_SUCCESS) {
                BiometricCapabilityStatus.DEVICE_CREDENTIAL_ONLY
            } else {
                BiometricCapabilityStatus.UNAVAILABLE
            }
        }
    }

    fun authenticate(
        activity: FragmentActivity,
        title: String,
        subtitle: String,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        val status = getCapabilityStatus(activity)
        if (status == BiometricCapabilityStatus.UNAVAILABLE) {
            onError("Biometria e bloqueio de tela não estão configurados neste aparelho.")
            return
        }

        val executor = ContextCompat.getMainExecutor(activity)
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                onSuccess()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                onError(errString.toString())
            }

            override fun onAuthenticationFailed() {
                // System keeps prompt open for retry; no immediate failure needed.
            }
        }

        val prompt = BiometricPrompt(activity, executor, callback)
        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setAllowedAuthenticators(ALLOWED_WITH_CREDENTIAL)
            .setConfirmationRequired(true)
            .build()

        prompt.authenticate(promptInfo)
    }
}
