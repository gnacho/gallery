package app.galeria.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.isSensitiveData
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import app.galeria.R

/** A touch outside must not throw away a code that may be half written down. */
private val GateProperties = DialogProperties(dismissOnClickOutside = false, securePolicy = SecureFlagPolicy.SecureOn)

/** Only services that declare themselves accessibility tools, as screen readers do, get to read it. */
private val SensitiveData = Modifier.semantics { isSensitiveData = true }

@Composable
internal fun VaultGateDialog(vault: VaultViewModel) {
    when (val gate = vault.gate) {
        is VaultGate.SetUp -> SetUpDialog(gate, vault)
        is VaultGate.SaveCode -> SaveCodeDialog(gate, vault)
        is VaultGate.Lost -> LostDialog(gate, vault)
        is VaultGate.Prompt, null -> Unit
    }
}

@Composable
private fun SetUpDialog(gate: VaultGate.SetUp, vault: VaultViewModel) {
    val warning = when (gate.kind) {
        VaultSetUp.StartOver -> R.string.vault_start_over_warning
        VaultSetUp.StartOverWithoutKeys -> R.string.vault_start_over_no_keys
        VaultSetUp.Empty, VaultSetUp.Upgrade -> null
    }
    GateDialog(
        vault,
        title = if (warning != null) R.string.vault_lost_start_new else R.string.vault_setup_title,
        accept = R.string.vault_setup_accept,
        onAccept = vault::setUp,
    ) {
        warning?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
        Text(stringResource(R.string.vault_setup_message))
        Text(stringResource(R.string.vault_setup_code))
        Text(stringResource(R.string.vault_setup_uninstall))
        if (gate.kind == VaultSetUp.Upgrade) Text(stringResource(R.string.vault_setup_upgrade))
    }
}

@Composable
private fun SaveCodeDialog(gate: VaultGate.SaveCode, vault: VaultViewModel) = GateDialog(
    vault,
    title = if (gate.replacing) R.string.vault_code_new_title else R.string.vault_code_title,
    accept = R.string.vault_code_saved,
    onAccept = vault::codeSaved,
) {
    Text(stringResource(R.string.vault_code_message))
    // Not selectable, so that it does not end up in the clipboard.
    Text(gate.code, SensitiveData, style = MaterialTheme.typography.titleLarge, fontFamily = FontFamily.Monospace)
    if (gate.error != R.string.vault_code_unsure) {
        Text(stringResource(if (gate.replacing) R.string.vault_code_replace_pending else R.string.vault_code_pending))
    }
    gate.error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
}

@Composable
private fun LostDialog(gate: VaultGate.Lost, vault: VaultViewModel) = GateDialog(
    vault,
    title = R.string.vault_lost_title,
    accept = R.string.vault_recover.takeIf { gate.recoverable },
    acceptEnabled = vault.typedCode.isNotBlank(),
    onAccept = { vault.recover(vault.typedCode) },
) {
    Text(stringResource(if (gate.recoverable) R.string.vault_lost_message else R.string.vault_lost_no_keys))
    if (gate.recoverable) {
        OutlinedTextField(
            value = vault.typedCode,
            onValueChange = vault::typeCode,
            modifier = SensitiveData,
            enabled = !vault.preparing,
            label = { Text(stringResource(R.string.vault_code_title)) },
            isError = gate.error != null,
            supportingText = gate.error?.let { error -> { Text(stringResource(error)) } },
            // Shown as it is typed, but declared a password so that the keyboard neither suggests nor learns.
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Characters,
                autoCorrectEnabled = false,
                keyboardType = KeyboardType.Password,
            ),
        )
    }
    TextButton(enabled = !vault.preparing, onClick = vault::startNewVault) {
        Text(stringResource(R.string.vault_lost_start_new))
    }
}

/** Without [accept] it can only be cancelled. While the keys are being prepared nothing can be pressed. */
@Composable
private fun GateDialog(
    vault: VaultViewModel,
    @StringRes title: Int,
    @StringRes accept: Int?,
    onAccept: () -> Unit,
    acceptEnabled: Boolean = true,
    content: @Composable () -> Unit,
) = AlertDialog(
    onDismissRequest = vault::cancelGate,
    properties = GateProperties,
    title = { Text(stringResource(title)) },
    text = {
        Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(16.dp)) {
            content()
            if (vault.preparing) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    },
    confirmButton = {
        if (accept != null) {
            TextButton(enabled = acceptEnabled && !vault.preparing, onClick = onAccept) { Text(stringResource(accept)) }
        }
    },
    dismissButton = {
        TextButton(enabled = !vault.preparing, onClick = vault::cancelGate) { Text(stringResource(R.string.cancel)) }
    },
)
