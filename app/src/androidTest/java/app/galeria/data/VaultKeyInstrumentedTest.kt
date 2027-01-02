package app.galeria.data

import android.Manifest
import android.app.Activity
import android.app.KeyguardManager
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG
import android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import android.hardware.biometrics.BiometricPrompt
import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import android.os.SystemClock
import android.security.KeyStoreException
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import android.util.Log
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.galeria.MainActivity
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.KeyStore
import java.security.PrivateKey
import java.security.PublicKey
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import javax.crypto.Cipher
import kotlin.random.Random
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Results go to logcat under [TAG], because somebody has to answer the prompt from outside. */
@RunWith(AndroidJUnit4::class)
class VaultKeyInstrumentedTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val keyguard = context.getSystemService(KeyguardManager::class.java)
    private val keystore = AndroidVaultKeystore(NAME)
    private val secret = Random.nextBytes(32)

    @Before
    fun needsASecureLockScreen() {
        assumeTrue("The device has no secure lock screen", keyguard.isDeviceSecure)
    }

    @After
    fun deleteTheTestKeys() {
        keystore.keyIds().forEach(keystore::delete)
    }

    @Test
    fun keyRequiresAuthenticationOnEveryUse() = logged {
        createKey()
        val info = keyInfo()

        Log.i(
            TAG,
            "KEY_INFO level=${levelName(info.securityLevel)} size=${info.keySize} " +
                "authRequired=${info.isUserAuthenticationRequired} authType=${info.userAuthenticationType} " +
                "validity=${info.userAuthenticationValidityDurationSeconds} " +
                "enforcedByHardware=${info.isUserAuthenticationRequirementEnforcedBySecureHardware} " +
                "invalidatedByEnrollment=${info.isInvalidatedByBiometricEnrollment}",
        )
        assertTrue(info.isUserAuthenticationRequired)
        assertEquals(
            KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL,
            info.userAuthenticationType,
        )
        // Per use is reported as 0 or -1, a validity period as a positive number.
        assertTrue(info.userAuthenticationValidityDurationSeconds <= 0)
    }

    @Test
    fun keyLivesInSecureHardware() = logged {
        createKey()
        val level = keyInfo().securityLevel
        Log.i(TAG, "SECURITY_LEVEL ${levelName(level)}")
        assumeTrue(
            "The Keystore of this device is software, as on an emulator, so there is nothing to check",
            level != KeyProperties.SECURITY_LEVEL_SOFTWARE,
        )

        assertTrue(
            level == KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT ||
                level == KeyProperties.SECURITY_LEVEL_STRONGBOX ||
                level == KeyProperties.SECURITY_LEVEL_UNKNOWN_SECURE,
            "The key is not in secure hardware: ${levelName(level)}",
        )
    }

    @Test
    fun wrappingNeedsNoPrompt() = logged {
        val wrapped = VaultKeystore.wrap(createKey(), secret)

        assertEquals(3072 / 8, wrapped.size)
        Log.i(TAG, "WRAP_OK bytes=${wrapped.size}")
    }

    @Test
    fun startingToDecryptNeedsNoPrompt() = logged {
        val wrapped = VaultKeystore.wrap(createKey(), secret)
        val started = SystemClock.elapsedRealtime()
        val cipher = keystore.decryptCipher(KEY_ID)

        Log.i(TAG, "INIT_OK ms=${SystemClock.elapsedRealtime() - started}")
        // The refused use also ends the Keystore operation that init opened.
        runCatching { cipher.doFinal(wrapped) }
    }

    @Test
    fun decryptingWithoutAuthenticationIsRefused() = logged {
        val wrapped = VaultKeystore.wrap(createKey(), secret)

        assertRefused("NO_AUTH_REFUSED", keystore.decryptCipher(KEY_ID), wrapped)
    }

    /** The Keystore allows few operations at a time, so each check has to end the one that it starts. */
    @Test
    fun checkingTheKeyManyTimesLeavesRoomToDecrypt() = logged {
        val wrapped = VaultKeystore.wrap(createKey(), secret)
        // Open during all the checks: if they kept theirs, the Keystore would end this one to make room.
        val first = keystore.decryptCipher(KEY_ID)
        val started = SystemClock.elapsedRealtime()
        repeat(CHECKS) { keystore.release(keystore.decryptCipher(KEY_ID)) }
        Log.i(TAG, "CHECKS_OK count=$CHECKS ms=${SystemClock.elapsedRealtime() - started}")

        // Refused for lack of authentication, and not because its operation has ended.
        assertRefused("FIRST_STILL_OPEN", first, wrapped)
        keystore.release(keystore.decryptCipher(KEY_ID))
        Log.i(TAG, "INIT_AFTER_CHECKS_OK")
    }

    /** The same through the vault itself, whose state is checked during imports and migrations with a prompt up. */
    @Test
    fun aPromptSurvivesTheChecksOfTheVault() = logged {
        val isolated = InstrumentedVault()
        try {
            val vault = PrivateVault(isolated.context, keystore)
            // Written by hand, as only an authenticated cipher commits new keys.
            val file = vault.keys.newVault().file
            File(isolated.context.filesDir, "vault_keys").listFiles()!!.forEach { it.writeBytes(file.encoded()) }
            val prompt = vault.keys.cipher(file)
            repeat(CHECKS) { assertIs<VaultStatus.Ready>(vault.status()) }
            Log.i(TAG, "STATUS_OK count=$CHECKS")

            // Opening is refused for lack of authentication, and not because the operation has ended.
            val refusal = assertFailsWith<GeneralSecurityException> { vault.keys.open(prompt) }
            assertEquals(KeyStoreException.ERROR_USER_AUTHENTICATION_REQUIRED, codeOf("PROMPT_STILL_OPEN", refusal))
        } finally {
            isolated.delete()
        }
    }

    /** What the app takes for a prompt to ask again is what the Keystore says when it runs out of room. */
    @Test
    fun anOperationEndedToMakeRoomIsToldApart() = logged {
        val wrapped = VaultKeystore.wrap(createKey(), secret)
        val first = keystore.decryptCipher(KEY_ID)
        // Kept until the end, so that none is collected and its operation ended with it.
        val hoard = List(CHECKS) { keystore.decryptCipher(KEY_ID) }

        val gone = assertFailsWith<GeneralSecurityException> { first.doFinal(wrapped) }
        assertEquals(KeyStoreException.ERROR_KEY_OPERATION_EXPIRED, codeOf("PRUNED", gone))
        assertTrue(keystore.isOperationGone(gone))
        val refused = assertFailsWith<GeneralSecurityException> { hoard.last().doFinal(wrapped) }
        assertEquals(KeyStoreException.ERROR_USER_AUTHENTICATION_REQUIRED, codeOf("NOT_PRUNED", refused))
        assertFalse(keystore.isOperationGone(refused))
        hoard.forEach(keystore::release)
    }

    @Test
    fun aDeletedKeyIsReportedAsLost() = logged {
        createKey()
        assertEquals(setOf(KEY_ID), keystore.keyIds())
        keystore.delete(KEY_ID)

        assertFailsWith<VaultKeyLostException> { keystore.decryptCipher(KEY_ID) }
        assertTrue(keystore.keyIds().isEmpty())
    }

    /**
     * Only with `-e vaultPrompt true`. Hosted by [MainActivity], as the real unlock is, with media access
     * granted first so that the permission dialog does not cover the prompt.
     */
    @Test
    fun onePromptAuthorizesOneDecryption() {
        needsSomebodyToAnswer()
        logged {
            val biometrics = context.getSystemService(BiometricManager::class.java)
            Log.i(
                TAG,
                "DEVICE sdk=${Build.VERSION.SDK_INT} model=${Build.MODEL} locked=${keyguard.isDeviceLocked} " +
                    "strongBiometric=${biometrics.canAuthenticate(BIOMETRIC_STRONG)} " +
                    "either=${biometrics.canAuthenticate(BIOMETRIC_STRONG or DEVICE_CREDENTIAL)}",
            )
            assertFalse(keyguard.isDeviceLocked, "Unlock the device first")

            val wrapped = VaultKeystore.wrap(createKey(), secret)
            val authenticated = authenticate(keystore.decryptCipher(KEY_ID))
            assertContentEquals(secret, authenticated.doFinal(wrapped))
            Log.i(TAG, "DECRYPT_OK")

            assertRefused("SECOND_USE_REFUSED", keystore.decryptCipher(KEY_ID), wrapped)
        }
    }

    /** The whole life of a vault with the real Keystore. Also only with `-e vaultPrompt true`: it asks twice. */
    @Test
    fun aVaultOpensWithItsPromptsAndGivesBackWhatItKeeps() {
        needsSomebodyToAnswer()
        logged {
            assertFalse(keyguard.isDeviceLocked, "Unlock the device first")
            val isolated = InstrumentedVault()
            try {
                // Only its places are of use here, not the vault with software keys that it comes with.
                File(isolated.context.filesDir, "vault_keys").deleteRecursively()
                val vault = PrivateVault(isolated.context, keystore)
                assertIs<VaultStatus.New>(vault.status())
                val keys = vault.keys.newVault()
                Log.i(TAG, "E2E_PROMPT 1 of 2, to set up")
                vault.keys.commit(keys, authenticate(vault.keys.cipher(keys.file)))
                assertIs<VaultStatus.Ready>(vault.status())
                assertEquals(setOf(keys.file.keyId), keystore.keyIds())
                Log.i(TAG, "E2E_COMMITTED")

                // More than one chunk.
                val clear = Random.nextBytes(1024 * 1024 + 5)
                val source = File(isolated.context.filesDir, "source.jpg").apply { writeBytes(clear) }
                val entry = vault.importItem(MediaItem(1, Uri.fromFile(source).toString(), source.name, "image/jpeg", 1L))
                assertFailsWith<IOException> { vault.openReader(entry, null) }
                Log.i(TAG, "E2E_IMPORTED_LOCKED bytes=${clear.size}")

                // As a new process, which only has what is on disk.
                val later = PrivateVault(isolated.context, keystore)
                val file = assertIs<VaultStatus.Ready>(later.status()).file
                Log.i(TAG, "E2E_PROMPT 2 of 2, to open")
                val session = later.keys.open(authenticate(later.keys.cipher(file)))
                assertContentEquals(clear, later.openStream(later.entries(session).single(), session).use { it.readBytes() })
                Log.i(TAG, "E2E_READ_BACK_OK")
            } finally {
                isolated.delete()
            }
        }
    }

    private fun needsSomebodyToAnswer() = assumeTrue(
        "Needs -e vaultPrompt true and somebody to answer",
        InstrumentationRegistry.getArguments().getString("vaultPrompt") == "true",
    )

    private fun createKey(): PublicKey {
        val started = SystemClock.elapsedRealtime()
        val publicKey = keystore.create(KEY_ID)
        val elapsed = SystemClock.elapsedRealtime() - started
        Log.i(TAG, "KEY_CREATED level=${levelName(keyInfo().securityLevel)} ms=$elapsed")
        return publicKey
    }

    private fun keyInfo(): KeyInfo {
        val key = KeyStore.getInstance(PROVIDER).apply { load(null) }.getKey("${NAME}_$KEY_ID", null) as PrivateKey
        return KeyFactory.getInstance(key.algorithm, PROVIDER).getKeySpec(key, KeyInfo::class.java)
    }

    private fun authenticate(cipher: Cipher): Cipher {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        listOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO,
            Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
        ).forEach { automation.grantRuntimePermission(context.packageName, it) }
        return ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            assertTrue(waitForFocus(scenario, focused = true), "The app never got the focus: is something covering it?")
            val answer = CompletableFuture<Cipher>()
            val cancellation = CancellationSignal()
            scenario.onActivity { showPrompt(it, cipher, cancellation, answer) }
            Log.i(TAG, "PROMPT_REQUESTED")
            // There is no callback for it, but the prompt takes the focus away from the activity.
            val covered = waitForFocus(scenario, focused = false)
            if (!answer.isDone) Log.i(TAG, "PROMPT_SHOWN focusTaken=$covered")
            try {
                answer.get(120, TimeUnit.SECONDS).also { Log.i(TAG, "HOST_STATE ${scenario.state}") }
            } catch (timeout: TimeoutException) {
                cancellation.cancel()
                throw AssertionError("Nobody answered the prompt", timeout)
            }
        }
    }

    private fun showPrompt(
        activity: Activity,
        cipher: Cipher,
        cancellation: CancellationSignal,
        answer: CompletableFuture<Cipher>,
    ) {
        BiometricPrompt.Builder(activity)
            .setTitle("Vault key probe")
            .setAllowedAuthenticators(BIOMETRIC_STRONG or DEVICE_CREDENTIAL)
            .build()
            .authenticate(
                BiometricPrompt.CryptoObject(cipher),
                cancellation,
                activity.mainExecutor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        // 1 is the screen lock credential, 2 a biometric.
                        Log.i(TAG, "AUTH_OK type=${result.authenticationType}")
                        val authenticated = result.cryptoObject?.cipher
                        if (authenticated != null) {
                            answer.complete(authenticated)
                        } else {
                            answer.completeExceptionally(AssertionError("The result carries no cipher"))
                        }
                    }

                    override fun onAuthenticationFailed() {
                        Log.w(TAG, "AUTH_ATTEMPT_FAILED")
                    }

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                        Log.e(TAG, "AUTH_ERROR code=$errorCode msg=$errString")
                        answer.completeExceptionally(AssertionError("Prompt error $errorCode: $errString"))
                    }
                },
            )
    }

    private fun waitForFocus(scenario: ActivityScenario<MainActivity>, focused: Boolean): Boolean {
        val deadline = SystemClock.elapsedRealtime() + 10_000
        while (SystemClock.elapsedRealtime() < deadline) {
            var current = !focused
            scenario.onActivity { current = it.hasWindowFocus() }
            if (current == focused) return true
            SystemClock.sleep(100)
        }
        return false
    }

    /** Checks the reason too, so that a padding mistake cannot pass for a missing authentication. */
    private fun assertRefused(stage: String, cipher: Cipher, wrapped: ByteArray) {
        val refusal = assertFailsWith<GeneralSecurityException> { cipher.doFinal(wrapped) }
        assertEquals(KeyStoreException.ERROR_USER_AUTHENTICATION_REQUIRED, codeOf(stage, refusal))
    }

    /** The code of the Keystore, also in the log so that a failure says which one it was. */
    private fun codeOf(stage: String, refusal: Exception): Int? {
        val cause = generateSequence<Throwable>(refusal) { it.cause }.filterIsInstance<KeyStoreException>().firstOrNull()
        Log.i(
            TAG,
            "$stage exception=${refusal.javaClass.name} cause=${cause?.javaClass?.name} " +
                "code=${cause?.numericErrorCode} msg=${cause?.message}",
        )
        return cause?.numericErrorCode
    }

    private fun logged(probe: () -> Unit) {
        try {
            probe()
        } catch (failure: Throwable) {
            Log.e(TAG, "FAILED exception=${failure.javaClass.name} msg=${failure.message}", failure)
            throw failure
        }
    }

    private fun levelName(level: Int) = when (level) {
        KeyProperties.SECURITY_LEVEL_SOFTWARE -> "SOFTWARE"
        KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT -> "TRUSTED_ENVIRONMENT"
        KeyProperties.SECURITY_LEVEL_STRONGBOX -> "STRONGBOX"
        KeyProperties.SECURITY_LEVEL_UNKNOWN_SECURE -> "UNKNOWN_SECURE"
        else -> "UNKNOWN($level)"
    }

    private companion object {
        const val TAG = "VaultProbe"
        const val PROVIDER = "AndroidKeyStore"

        /** Outside the `galeria_private_vault` names, so it can never replace or delete a real vault key. */
        const val NAME = "instrumented_test_only_probe"
        const val KEY_ID = "key"

        /** Far more than the few operations a Keystore keeps at once. */
        const val CHECKS = 100
    }
}
