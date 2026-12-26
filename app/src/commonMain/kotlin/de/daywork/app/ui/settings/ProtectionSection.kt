package de.daywork.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import de.daywork.app.format.Texts
import de.daywork.app.generated.resources.*
import de.daywork.app.platform.LocalConfirmUser
import de.daywork.app.platform.SecureWindow
import de.daywork.app.settings.SecretStoreKind
import de.daywork.app.state.AppState
import de.daywork.app.state.UiState
import de.daywork.app.ui.Icons
import de.daywork.app.ui.dialogs.FormDialog
import de.daywork.app.ui.theme.colors
import de.daywork.app.ui.typingField
import de.daywork.core.sync.crypto.ProtectionResult
import de.daywork.core.sync.crypto.ProtectionState
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

private enum class Step { ENABLE, ENTER, CHANGE, RESET, OFF, CONFIRM_OFF }

internal const val MIN_PASSWORD = 8

/**
 * Encryption of the files on the sync target (spec "Oberfläche"). Showing, changing, resetting, switching off and setting a new
 * password on a device that already saw protection ask [LocalConfirmUser] first. Passwords live in `remember` only: gone when the section leaves the screen, never in saved
 * instance state.
 */
@Composable
fun ProtectionSection(ui: UiState, state: AppState) {
    if (!ui.sync.configured) return   // the actions need a sync target
    val protection = ui.protection
    val confirm = LocalConfirmUser.current
    val scope = rememberCoroutineScope()
    val reason = stringResource(Res.string.protect_password)
    var dialog by remember { mutableStateOf<Step?>(null) }
    var outcome by remember { mutableStateOf<Pair<Step, ProtectionResult>?>(null) }
    var revealed by remember { mutableStateOf<String?>(null) }
    var typed by remember { mutableStateOf("") }
    LaunchedEffect(protection.state) {
        if (protection.state != ProtectionState.ON) revealed = null
        if (protection.state != ProtectionState.PASSWORD_NEEDED) typed = ""
    }

    fun run(step: Step, action: () -> Deferred<ProtectionResult?>) {
        dialog = null
        outcome = null
        revealed = null
        val result = action()
        scope.launch { outcome = result.await()?.let { step to it } }
    }
    fun gated(then: () -> Unit) {
        scope.launch { if (confirm.confirm(reason)) then() }
    }
    val idle = !protection.busy
    val unprotected = ui.sync.secretKind == SecretStoreKind.FALLBACK_FILE
    // Not left on screen for whoever picks the device up later.
    // The dialogs behind [gated] close too: coming back must ask again. The older screen-lock question pauses the app
    // itself, but before its dialog is open. Desktop asks nothing and pauses on every focus loss: they stay there.
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
        revealed = null
        val gatedEnable = dialog == Step.ENABLE && protection.state != ProtectionState.OFF
        if (confirm.asks && (gatedEnable || dialog == Step.CHANGE || dialog == Step.RESET || dialog == Step.OFF)) dialog = null
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(Res.string.protect_title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
        val reset: @Composable () -> Unit = {
            TextButton(enabled = idle, onClick = { gated { dialog = Step.RESET } }) { Text(stringResource(Res.string.protect_reset)) }
        }
        when (protection.state) {
            ProtectionState.OFF -> {
                Note(stringResource(Res.string.protect_off_note))
                Button(enabled = idle, onClick = { dialog = Step.ENABLE }) { Text(stringResource(Res.string.protect_enable)) }
            }
            ProtectionState.ON -> {
                Text(stringResource(Res.string.protect_on), color = colors.positive)
                for (name in protection.plainDevices) Text(stringResource(Res.string.sync_problem_plain_device, name), color = colors.negative)
                revealed?.let {
                    SecureWindow()
                    Text(stringResource(Res.string.protect_shown, it), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(enabled = idle, onClick = {
                        if (revealed != null) revealed = null else gated { revealed = state.protectionPassword() }
                    }) { Text(stringResource(if (revealed != null) Res.string.protect_hide else Res.string.protect_show)) }
                    OutlinedButton(enabled = idle, onClick = { gated { dialog = Step.CHANGE } }) { Text(stringResource(Res.string.protect_change)) }
                    reset()
                    TextButton(enabled = idle, onClick = { gated { dialog = Step.OFF } }) { Text(stringResource(Res.string.protect_off), color = colors.negative) }
                }
            }
            ProtectionState.PASSWORD_NEEDED -> {
                Text(Texts.passwordNeeded, color = colors.negative)
                Note(stringResource(Res.string.protect_password_needed_note))
                val unlock = {
                    if (idle && typed.isNotEmpty()) {
                        val password = typed
                        run(Step.ENTER) { state.enterProtectionPassword(password) }
                    }
                }
                PasswordInput(stringResource(Res.string.protect_password), typed, { typed = it }, onDone = unlock)
                FallbackWarning(unprotected)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = idle && typed.isNotEmpty(), onClick = unlock) { Text(stringResource(Res.string.protect_unlock)) }
                    reset()
                    // No usable marker on the share: without this the device would be stuck.
                    if (outcome == Step.ENTER to ProtectionResult.CONFLICT) {
                        OutlinedButton(enabled = idle, onClick = { gated { dialog = Step.ENABLE } }) { Text(stringResource(Res.string.protect_setup_here)) }
                    }
                }
            }
            ProtectionState.TAMPERED -> {
                Text(stringResource(Res.string.sync_problem_marker_tampered), color = colors.negative)
                Note(stringResource(Res.string.protect_tampered_note))
                reset()
            }
            ProtectionState.OFF_ELSEWHERE -> {
                Text(stringResource(Res.string.protect_off_elsewhere), color = colors.negative)
                Note(stringResource(Res.string.protect_off_elsewhere_warning))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = idle, onClick = { gated { dialog = Step.ENABLE } }) { Text(stringResource(Res.string.protect_keep)) }
                    TextButton(enabled = idle, onClick = { dialog = Step.CONFIRM_OFF }) { Text(stringResource(Res.string.protect_off_here), color = colors.negative) }
                }
            }
        }
        if (protection.busy) Note(stringResource(Res.string.protect_busy))
        outcome?.let { (step, result) ->
            Text(
                resultText(step, result, protection.state),
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                color = if (result == ProtectionResult.OK) colors.positive else colors.negative,
            )
        }
        if (protection.state == ProtectionState.ON) FallbackWarning(unprotected)
    }

    when (dialog) {
        Step.ENABLE -> NewPasswordDialog(
            stringResource(Res.string.protect_enable), stringResource(Res.string.protect_enable_warning), askOld = false,
            unprotected, onDismiss = { dialog = null },
        ) { _, new -> run(Step.ENABLE) { state.enableProtection(new) } }
        Step.CHANGE -> NewPasswordDialog(
            stringResource(Res.string.protect_change), null, askOld = true, unprotected, onDismiss = { dialog = null },
        ) { old, new -> run(Step.CHANGE) { state.changeProtection(old, new) } }
        Step.RESET -> NewPasswordDialog(
            stringResource(Res.string.protect_reset), stringResource(Res.string.protect_reset_warning), askOld = false,
            unprotected, onDismiss = { dialog = null },
        ) { _, new -> run(Step.RESET) { state.resetProtection(new) } }
        Step.OFF -> SwitchOffDialog(onDismiss = { dialog = null }) { password -> run(Step.OFF) { state.switchOffProtection(password) } }
        Step.CONFIRM_OFF -> ConfirmOffDialog(onDismiss = { dialog = null }) {
            dialog = null
            gated { run(Step.CONFIRM_OFF) { state.confirmOffProtection() } }
        }
        Step.ENTER, null -> Unit
    }
}

@Composable
private fun resultText(step: Step, result: ProtectionResult, state: ProtectionState): String = stringResource(
    when (result) {
        ProtectionResult.OK -> Res.string.protect_ok
        // A device without the password cannot tell an old password from a wrong one: the text names the way out.
        ProtectionResult.WRONG_PASSWORD -> if (step == Step.ENTER) Res.string.protect_wrong_enter else Res.string.protect_wrong
        ProtectionResult.TOO_SHORT -> Res.string.protect_too_short
        ProtectionResult.ALREADY_ON -> Res.string.protect_already_on
        ProtectionResult.OFFLINE -> Res.string.protect_offline
        ProtectionResult.CONFLICT -> when {
            step == Step.ENABLE && state == ProtectionState.PASSWORD_NEEDED -> Res.string.protect_conflict_enable
            step == Step.ENTER -> Res.string.protect_conflict_enter
            else -> Res.string.protect_conflict
        }
    },
)

@Composable
private fun Note(text: String) = Text(text, color = colors.ink2, style = MaterialTheme.typography.bodySmall)

@Composable
private fun NewPasswordDialog(
    title: String, warning: String?, askOld: Boolean, unprotected: Boolean, onDismiss: () -> Unit, onConfirm: (old: String, new: String) -> Unit,
) {
    var old by remember { mutableStateOf("") }
    var new by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    val valid = new.length >= MIN_PASSWORD && new == repeat && (!askOld || old.isNotEmpty())
    FormDialog(title, onDismiss, { onConfirm(old, new) }, confirmText = title, confirmEnabled = valid, enterConfirms = false) {
        if (warning != null) Text(warning)
        if (askOld) PasswordInput(stringResource(Res.string.protect_password_old), old, { old = it })
        PasswordInput(stringResource(Res.string.protect_password_new), new, { new = it })
        PasswordInput(
            stringResource(Res.string.protect_password_repeat), repeat, { repeat = it },
            error = if (repeat.length >= new.length && repeat.isNotEmpty() && repeat != new) stringResource(Res.string.protect_password_mismatch) else null,
            onDone = { if (valid) onConfirm(old, new) },
        )
        Note(stringResource(Res.string.protect_password_rule))
        FallbackWarning(unprotected)
    }
}

/** The fallback store keeps the password without protection by the system. */
@Composable
private fun FallbackWarning(unprotected: Boolean) {
    if (unprotected) Text(stringResource(Res.string.protect_fallback), color = colors.negative, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun SwitchOffDialog(onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var password by remember { mutableStateOf("") }
    val title = stringResource(Res.string.protect_off)
    FormDialog(title, onDismiss, { onConfirm(password) }, confirmText = title, confirmEnabled = password.isNotEmpty(), enterConfirms = false) {
        Text(stringResource(Res.string.protect_off_warning))
        PasswordInput(
            stringResource(Res.string.protect_password), password, { password = it },
            onDone = { if (password.isNotEmpty()) onConfirm(password) },
        )
    }
}

/** Cancel is the default: confirming puts readable data on the sync target. */
@Composable
private fun ConfirmOffDialog(onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val cancel = remember { FocusRequester() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.protect_off)) },
        text = {
            Text(stringResource(Res.string.protect_off_elsewhere_warning))
            LaunchedEffect(Unit) { runCatching { cancel.requestFocus() } }
        },
        confirmButton = { Button(onClick = onDismiss, modifier = Modifier.focusRequester(cancel)) { Text(stringResource(Res.string.cancel)) } },
        dismissButton = { TextButton(onClick = onConfirm) { Text(stringResource(Res.string.protect_off_here), color = colors.negative) } },
    )
}

@Composable
internal fun PasswordInput(label: String, value: String, onChange: (String) -> Unit, error: String? = null, onDone: (() -> Unit)? = null) {
    var visible by remember { mutableStateOf(false) }
    if (visible) SecureWindow()
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) }, singleLine = true, isError = error != null,
        supportingText = error?.let { { Text(it, color = colors.negative) } },
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Password, autoCorrectEnabled = false,
            imeAction = if (onDone != null) ImeAction.Done else ImeAction.Default,
        ),
        keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
        trailingIcon = {
            IconButton(onClick = { visible = !visible }) {
                Icon(
                    if (visible) Icons.EyeOff else Icons.Eye,
                    stringResource(if (visible) Res.string.protect_hide_field else Res.string.protect_show_field, label),
                )
            }
        },
        modifier = Modifier.fillMaxWidth().typingField().semantics { if (error != null) error(error) },
    )
}
