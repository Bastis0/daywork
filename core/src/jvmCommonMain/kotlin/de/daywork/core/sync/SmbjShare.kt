package de.daywork.core.sync

import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.mserref.NtStatus
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2CreateOptions
import com.hierynomus.mssmb2.SMB2Dialect
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.mssmb2.SMBApiException
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.share.DiskShare
import java.util.EnumSet
import java.util.concurrent.TimeUnit

/** [SmbShare] with smbj: SMB 2.1 or newer, encrypted if the server can, otherwise signed; never as a guest. */
internal class SmbjShare private constructor(private val client: SMBClient, private val disk: DiskShare) : SmbShare {
    private fun win(path: String) = path.replace('/', '\\')

    override fun list(dir: String): List<SmbFile> = smb {
        disk.list(win(dir)).filter { it.fileName != "." && it.fileName != ".." }
            .map { SmbFile(it.fileName, it.fileAttributes and DIRECTORY != 0L, it.lastWriteTime.windowsTimeStamp, it.endOfFile) }
    }

    override fun stat(path: String): SmbFile = smb {
        val i = disk.getFileInformation(win(path))
        SmbFile(path.substringAfterLast('/'), i.standardInformation.isDirectory, i.basicInformation.lastWriteTime.windowsTimeStamp, i.standardInformation.endOfFile)
    }

    override fun read(path: String): Pair<ByteArray, SmbFile> = smb {
        disk.openFile(win(path), EnumSet.of(AccessMask.GENERIC_READ), null, SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OPEN, EnumSet.of(SMB2CreateOptions.FILE_NON_DIRECTORY_FILE)).use { f ->
            val bytes = f.inputStream.use { it.readBytes() }
            val i = f.fileInformation   // of the opened file, even if it was replaced meanwhile
            bytes to SmbFile(path.substringAfterLast('/'), false, i.basicInformation.lastWriteTime.windowsTimeStamp, i.standardInformation.endOfFile)
        }
    }

    override fun create(path: String, bytes: ByteArray) = smb {
        disk.openFile(
            win(path), EnumSet.of(AccessMask.GENERIC_WRITE), EnumSet.noneOf(FileAttributes::class.java), EnumSet.noneOf(SMB2ShareAccess::class.java),
            SMB2CreateDisposition.FILE_CREATE, EnumSet.of(SMB2CreateOptions.FILE_NON_DIRECTORY_FILE),
        ).use { f ->
            f.write(bytes, 0)
            f.flush()
        }
    }

    override fun rename(from: String, to: String, replace: Boolean) = smb {
        disk.openFile(
            win(from), EnumSet.of(AccessMask.DELETE), EnumSet.noneOf(FileAttributes::class.java), SMB2ShareAccess.ALL,
            SMB2CreateDisposition.FILE_OPEN, EnumSet.of(SMB2CreateOptions.FILE_NON_DIRECTORY_FILE),
        ).use { it.rename(win(to), replace) }
    }

    override fun mkdir(dir: String) = smb { disk.mkdir(win(dir)) }

    override fun delete(path: String) = smb { disk.rm(win(path)) }

    override fun close() {
        runCatching { client.close() }
    }

    companion object {
        private const val DIRECTORY = 0x10L
        private val DIALECTS = arrayOf(SMB2Dialect.SMB_3_1_1, SMB2Dialect.SMB_3_0_2, SMB2Dialect.SMB_3_0, SMB2Dialect.SMB_2_1)

        fun open(t: SmbTarget, dialects: Array<SMB2Dialect> = DIALECTS, encrypt: Boolean = true): SmbjShare {
            val host = t.host.trim().substringBeforeLast(':', t.host.trim())
            val port = t.host.substringAfterLast(':', "").trim().toIntOrNull() ?: SMBClient.DEFAULT_PORT
            fun attempt(encrypt: Boolean): SmbjShare? {
                val client = SMBClient(
                    SmbConfig.builder().withDialects(*dialects).withSigningRequired(true).withEncryptData(encrypt)
                        .withTimeout(30, TimeUnit.SECONDS).withSoTimeout(30, TimeUnit.SECONDS).build(),
                )
                try {
                    return smb {
                        val c = client.connect(host, port)
                        // smbj fails later instead of going on unencrypted: decide now.
                        if (encrypt && !c.connectionContext.supportsEncryption()) {
                            client.close()
                            return@smb null
                        }
                        val session = c.authenticate(AuthenticationContext(t.user, t.password.toCharArray(), t.domain))
                        if (session.isGuest || session.isAnonymous) throw SmbFailure(SmbError.AUTH, "only guest access")
                        val disk = session.connectShare(t.share) as? DiskShare ?: throw SmbFailure(SmbError.NO_SHARE, "not a file share")
                        SmbjShare(client, disk)
                    }
                } catch (e: SmbFailure) {
                    runCatching { client.close() }
                    throw e
                }
            }
            return (if (encrypt) attempt(encrypt = true) else null) ?: checkNotNull(attempt(encrypt = false))
        }

        private inline fun <T> smb(block: () -> T): T = try {
            block()
        } catch (e: SmbFailure) {
            throw e
        } catch (e: SMBApiException) {
            throw SmbFailure(error(e.status, e.statusCode), "${e.status.name} (${e.statusCode.toString(16)})", e)
        } catch (e: Exception) {   // connection refused, unknown host, timeout, transport
            throw SmbFailure(SmbError.OFFLINE, e::class.simpleName ?: "connection failed", e)
        }

        private fun error(s: NtStatus, code: Long): SmbError = when (s) {
            NtStatus.STATUS_LOGON_FAILURE, NtStatus.STATUS_ACCESS_DENIED, NtStatus.STATUS_PASSWORD_EXPIRED, NtStatus.STATUS_ACCOUNT_DISABLED,
            NtStatus.STATUS_LOGON_TYPE_NOT_GRANTED -> SmbError.AUTH
            NtStatus.STATUS_BAD_NETWORK_NAME -> SmbError.NO_SHARE
            NtStatus.STATUS_OBJECT_NAME_NOT_FOUND, NtStatus.STATUS_OBJECT_PATH_NOT_FOUND, NtStatus.STATUS_NO_SUCH_FILE, NtStatus.STATUS_DELETE_PENDING -> SmbError.NOT_FOUND
            NtStatus.STATUS_OBJECT_NAME_COLLISION -> SmbError.EXISTS
            NtStatus.STATUS_SHARING_VIOLATION, NtStatus.STATUS_FILE_LOCK_CONFLICT -> SmbError.BUSY
            NtStatus.STATUS_DISK_FULL -> SmbError.FULL
            NtStatus.STATUS_USER_SESSION_DELETED, NtStatus.STATUS_NETWORK_NAME_DELETED, NtStatus.STATUS_NETWORK_SESSION_EXPIRED,
            NtStatus.STATUS_CONNECTION_DISCONNECTED, NtStatus.STATUS_CONNECTION_RESET, NtStatus.STATUS_FILE_CLOSED -> SmbError.SESSION_LOST
            NtStatus.STATUS_IO_TIMEOUT, NtStatus.STATUS_BAD_NETWORK_PATH -> SmbError.OFFLINE
            // smbj knows no name for rarer logon problems (locked account, hours, …).
            else -> if (code in 0xC000006AL..0xC0000072L || code == 0xC0000234L) SmbError.AUTH else SmbError.OTHER
        }
    }
}
