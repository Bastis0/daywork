package de.daywork.app.ui.settings.sync

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.daywork.app.generated.resources.*
import de.daywork.app.settings.SyncCredentials
import de.daywork.app.state.SyncUi
import de.daywork.app.ui.dialogs.InputField
import de.daywork.app.ui.theme.colors
import org.jetbrains.compose.resources.stringResource

/** Server and share of `\\\\server\\share\\folder`, `smb://server/share/folder` or just `server`. */
fun splitSmbAddress(text: String): Pair<String, String> {
    val t = text.trim()
    val rest = (if (t.startsWith("smb:", ignoreCase = true)) t.drop(4) else t).trimStart('/', '\\')
    val parts = rest.split('/', '\\').filter { it.isNotBlank() }
    return parts.firstOrNull().orEmpty().trim() to parts.drop(1).joinToString("/")
}

/** A network share (NAS, Windows): server, share, login. */
class SmbFields(sync: SyncUi, private val onEdit: () -> Unit) : TargetFields {
    private val saved = sync.saved as? SyncCredentials.Smb
    private var host by mutableStateOf(saved?.host ?: "")
    private var share by mutableStateOf(saved?.share ?: "")
    private var domain by mutableStateOf(saved?.domain ?: "")
    private var user by mutableStateOf(saved?.user ?: "")
    private val password = PasswordField(saved != null, onEdit)

    override val authMessage get() = Res.string.sync_result_auth_smb
    override val notFoundMessage get() = Res.string.sync_result_not_found_smb

    override fun draft(): (SyncCredentials?) -> SyncCredentials? {
        val (server, inAddress) = splitSmbAddress(host)
        val share = listOf(inAddress, splitSmbAddress(share).let { (a, b) -> listOf(a, b).filter { it.isNotEmpty() }.joinToString("/") }).filter { it.isNotEmpty() }.joinToString("/")
        // "COMPANY\\anna" in the user field is the usual way to write a domain login.
        val inUser = user.trim().substringBefore('\\', "")
        val domain = domain.trim().ifEmpty { inUser }
        val user = user.trim().substringAfter('\\')
        val typed = password.value
        return { stored ->
            val pw = typed ?: (stored as? SyncCredentials.Smb)?.password
            if (pw.isNullOrEmpty() || server.isEmpty() || share.isEmpty() || user.isEmpty()) null else SyncCredentials.Smb(server, share, domain, user, pw)
        }
    }

    override fun saved() = password.saved()

    @Composable
    override fun Content() {
        InputField(stringResource(Res.string.smb_server), host, { host = it; onEdit() }, null)
        InputField(stringResource(Res.string.smb_share), share, { share = it; onEdit() }, null)
        InputField(stringResource(Res.string.smb_domain), domain, { domain = it; onEdit() }, null)
        InputField(stringResource(Res.string.sync_user), user, { user = it; onEdit() }, null)
        password.Content(stringResource(Res.string.smb_password), null)
        Text(stringResource(Res.string.smb_hint), color = colors.ink2, style = MaterialTheme.typography.bodySmall)
    }
}
