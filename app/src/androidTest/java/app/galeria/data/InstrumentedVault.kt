package app.galeria.data

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File

/**
 * A vault of its own, already open: its files, its index and its keys are not those of the installed app. Its
 * keys are software ones, so nobody has to answer a prompt.
 */
internal class InstrumentedVault {
    val context: Context = object : ContextWrapper(InstrumentationRegistry.getInstrumentation().targetContext) {
        private val folder = File(baseContext.cacheDir, NAME).apply {
            deleteRecursively()
            mkdirs()
        }

        override fun getApplicationContext() = this
        override fun getFilesDir() = folder
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
            super.getSharedPreferences("${NAME}_$name", mode)
    }.also { it.getSharedPreferences("private_vault", Context.MODE_PRIVATE).edit().clear().commit() }

    val keystore = SoftwareVaultKeystore()
    val vault = PrivateVault(context, keystore)
    val session = vault.keys.newVault().let { vault.keys.commit(it, SoftwareVaultKeystore.authenticate(vault.keys.cipher(it.file))) }

    fun delete() {
        context.filesDir.deleteRecursively()
        InstrumentationRegistry.getInstrumentation().targetContext.deleteSharedPreferences("${NAME}_private_vault")
    }

    private companion object {
        const val NAME = "instrumented_test_only_vault"
    }
}
