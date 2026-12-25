package my.passman.sync

import my.passman.data.settings.SyncProvider

/** A backup file in a cloud, as far as sync needs to know it. */
interface RemoteBackup {
    /** When the vault the file holds last changed, stamped by the device that uploaded it. */
    val contentTimestamp: Long
}

/** One cloud's backup, reached with an access already granted: all [CloudSync] needs to read and write it. */
interface BackupStore<F : RemoteBackup> {
    /** The backup, the newest if there are several, or null if the cloud holds none. */
    suspend fun find(): F?

    suspend fun download(file: F): ByteArray

    /** Writes [encrypted] over [replacing], or as a new backup when that is null, and returns what was stored. */
    suspend fun upload(
        replacing: F?,
        encrypted: ByteArray,
        contentTimestamp: Long,
    ): F

    /** Deletes the backup, duplicates included. A cloud without one is not an error. */
    suspend fun deleteAll()
}

/** What signing in to a cloud gave: its backup, or what the user has to do first. */
sealed interface CloudAccess<out F : RemoteBackup> {
    data class Granted<F : RemoteBackup>(
        val store: BackupStore<F>,
    ) : CloudAccess<F>

    data class Refused(
        val result: SyncResult,
    ) : CloudAccess<Nothing>
}

/** A cloud provider as [CloudSync] sees it: how to sign in, and what its own errors mean. */
interface CloudBackend<F : RemoteBackup> {
    val provider: SyncProvider

    suspend fun open(): CloudAccess<F>

    /** The result an error of this provider's own stands for, such as a rejected login; null for any other failure. */
    fun resultFor(error: Throwable): SyncResult? = null
}
