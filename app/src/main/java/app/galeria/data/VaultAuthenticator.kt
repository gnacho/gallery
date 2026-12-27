package app.galeria.data

import android.app.Activity
import android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG
import android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import app.galeria.R
import javax.crypto.Cipher

class VaultAuthenticator(private val activity: Activity) {
    /**
     * Asks the user to authenticate one use of [cipher], or only to authenticate if it is null. Exactly one of
     * the callbacks runs, also after [cancellation], which counts as an error. [onError] gets null when there
     * is nothing to tell the user, who has cancelled.
     */
    fun authenticate(cipher: Cipher?, cancellation: CancellationSignal, onSuccess: () -> Unit, onError: (String?) -> Unit) {
        val prompt = BiometricPrompt.Builder(activity)
            .setTitle(activity.getString(R.string.vault_unlock_title))
            .setSubtitle(activity.getString(R.string.vault_unlock_subtitle))
            // Never a weak biometric, not even without a cipher: those devices offer the screen lock.
            .setAllowedAuthenticators(BIOMETRIC_STRONG or DEVICE_CREDENTIAL)
            .build()
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onSuccess()

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                val cancelled = errorCode == BiometricPrompt.BIOMETRIC_ERROR_CANCELED ||
                    errorCode == BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED
                onError(if (cancelled) null else errString.toString())
            }
        }
        if (cipher == null) {
            prompt.authenticate(cancellation, activity.mainExecutor, callback)
        } else {
            prompt.authenticate(BiometricPrompt.CryptoObject(cipher), cancellation, activity.mainExecutor, callback)
        }
    }
}
