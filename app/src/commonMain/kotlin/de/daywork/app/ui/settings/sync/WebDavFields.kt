package de.daywork.app.ui.settings.sync

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import de.daywork.app.generated.resources.*
import de.daywork.app.settings.SyncCredentials
import de.daywork.app.state.SyncUi
import de.daywork.app.ui.dialogs.InputField
import de.daywork.app.ui.theme.colors
import de.daywork.core.sync.SyncConfig
import org.jetbrains.compose.resources.stringResource

/** Nextcloud or another WebDAV server: URL, user, app password. */
class WebDavFields(sync: SyncUi, private val onEdit: () -> Unit) : TargetFields {
    private val saved = sync.saved as? SyncCredentials.WebDav
    private var url by mutableStateOf(saved?.baseUrl ?: SyncConfig.EXAMPLE_URL)
    private var user by mutableStateOf(saved?.user ?: "")
    private val password = PasswordField(saved != null, onEdit)
    private var helper by mutableStateOf(false)
    private var domain by mutableStateOf("")
    private var helperUser by mutableStateOf("")

    override fun draft(): (SyncCredentials?) -> SyncCredentials? {
        val url = url.trim()
        val user = user.trim()
        val typed = password.value
        return { stored ->
            val pw = typed ?: (stored as? SyncCredentials.WebDav)?.appPassword
            if (pw.isNullOrEmpty() || url.isEmpty() || user.isEmpty()) null else SyncCredentials.WebDav(url, user, pw)
        }
    }

    override fun saved() = password.saved()

    @Composable
    override fun Content() {
        InputField(stringResource(Res.string.sync_url), url, { url = it; onEdit() }, null)
        TextButton(onClick = { helper = !helper }) { Text(stringResource(Res.string.sync_url_helper)) }
        if (helper) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                InputField(stringResource(Res.string.sync_domain), domain, { domain = it }, null, modifier = Modifier.weight(1.4f))
                InputField(stringResource(Res.string.sync_user), helperUser, { helperUser = it }, null, modifier = Modifier.weight(1f))
            }
            OutlinedButton(enabled = domain.isNotBlank() && helperUser.isNotBlank(), onClick = {
                url = SyncConfig.nextcloudUrl(domain, helperUser); if (user.isBlank()) user = helperUser.trim(); helper = false
            }) { Text(stringResource(Res.string.sync_apply)) }
        }
        InputField(stringResource(Res.string.sync_user), user, { user = it; onEdit() }, null)
        password.Content(stringResource(Res.string.sync_password), stringResource(Res.string.sync_password_hint))
    }
}

/** A password that is never shown from storage: "•••• gespeichert" until the user changes it. */
class PasswordField(stored: Boolean, private val onEdit: () -> Unit) {
    private var text by mutableStateOf("")
    private var changing by mutableStateOf(!stored)
    private var visible by mutableStateOf(false)

    /** null: keep the stored one. */
    val value: String? get() = text.takeIf { changing && it.isNotEmpty() }

    fun saved() {
        text = ""
        visible = false
    }

    @Composable
    fun Content(label: String, hint: String?) {
        if (changing) {
            OutlinedTextField(
                value = text, onValueChange = { text = it; onEdit() }, singleLine = true,
                label = { Text(label) },
                visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    TextButton(onClick = { visible = !visible }) {
                        Text(stringResource(if (visible) Res.string.sync_password_hide else Res.string.sync_password_show), style = MaterialTheme.typography.labelSmall)
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            if (hint != null) Text(hint, color = colors.ink2, style = MaterialTheme.typography.bodySmall)
        } else Row(verticalAlignment = Alignment.CenterVertically) {
            Text("$label: ${stringResource(Res.string.sync_password_saved)}", Modifier.weight(1f))
            TextButton(onClick = { changing = true }) { Text(stringResource(Res.string.sync_password_change)) }
        }
    }
}
