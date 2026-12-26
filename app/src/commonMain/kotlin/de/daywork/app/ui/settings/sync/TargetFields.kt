package de.daywork.app.ui.settings.sync

import androidx.compose.runtime.Composable
import de.daywork.app.generated.resources.Res
import de.daywork.app.generated.resources.sync_result_auth
import de.daywork.app.generated.resources.sync_result_not_found
import de.daywork.app.generated.resources.sync_target_smb
import de.daywork.app.generated.resources.sync_target_google
import de.daywork.app.generated.resources.sync_target_webdav
import de.daywork.app.settings.SyncCredentials
import de.daywork.app.settings.SyncTarget
import de.daywork.app.state.SyncUi
import org.jetbrains.compose.resources.StringResource

/** The input fields of one sync target; keeps what the user typed. */
interface TargetFields {
    @Composable
    fun Content()

    /**
     * What the fields hold right now (later edits do not change it): turns the stored credentials into the new ones, with
     * secrets the user did not change taken over; null while incomplete.
     */
    fun draft(): (stored: SyncCredentials?) -> SyncCredentials?

    /** Texts for a refused login and a wrong address. */
    val authMessage: StringResource get() = Res.string.sync_result_auth
    val notFoundMessage: StringResource get() = Res.string.sync_result_not_found

    /** The credentials were handed over for saving: forget typed secrets. */
    fun saved()
}

/** One entry of the drop-down. [create] gets the stored target and a callback for every edit. */
class TargetEntry(val target: SyncTarget, val label: StringResource, val create: (SyncUi, onEdit: () -> Unit) -> TargetFields)

/** Targets of this version, in the order of the drop-down. */
val targetEntries: List<TargetEntry> = listOf(
    TargetEntry(SyncTarget.WEBDAV, Res.string.sync_target_webdav) { sync, onEdit -> WebDavFields(sync, onEdit) },
    TargetEntry(SyncTarget.SMB, Res.string.sync_target_smb) { sync, onEdit -> SmbFields(sync, onEdit) },
    TargetEntry(SyncTarget.GOOGLE_DRIVE, Res.string.sync_target_google) { sync, onEdit -> GoogleDriveFields(sync, onEdit) },
)
