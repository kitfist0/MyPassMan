package my.passman.ui.screens.settings

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import my.passman.R
import my.passman.data.backup.BackupManager
import my.passman.data.backup.NewerBackupFormatException
import my.passman.data.backup.PickedFiles
import my.passman.data.bitwarden.AccountRestrictedBitwardenExportException
import my.passman.data.bitwarden.BitwardenImportResult
import my.passman.data.bitwarden.BitwardenImporter
import my.passman.data.bitwarden.NotABitwardenExportException
import my.passman.ui.AppEvent
import my.passman.ui.AppEventBus
import my.passman.ui.Text
import my.passman.ui.textOf
import my.passman.util.runSuspendCatching
import javax.crypto.BadPaddingException
import javax.inject.Inject

/**
 * Moves records in and out of the app through files: this app's encrypted backup both ways, and
 * a Bitwarden JSON export in.
 */
@HiltViewModel
class ImportExportViewModel @Inject constructor(
    private val backupManager: BackupManager,
    private val bitwardenImporter: BitwardenImporter,
    private val pickedFiles: PickedFiles,
    private val eventBus: AppEventBus,
) : ViewModel() {
    private val _uiState = MutableStateFlow(ImportExportState())
    val uiState: StateFlow<ImportExportState> = _uiState.asStateFlow()

    // Only events that open a file picker go through here, collected by the screen alone; toasts
    // go through the shared AppEventBus.
    private val _events = Channel<ImportExportEvent>(Channel.BUFFERED)
    val events: ReceiveChannel<ImportExportEvent> = _events

    sealed class ImportExportEvent {
        data object RequestExportFile : ImportExportEvent()

        data object RequestImportFile : ImportExportEvent()

        data object RequestBitwardenFile : ImportExportEvent()
    }

    private var pendingPassword = charArrayOf()

    /** The picked file, read while its password is asked for. */
    private var pendingFile: ByteArray? = null

    fun onExportClick() {
        _uiState.update { it.copy(passwordDialog = FilePassword.EXPORT) }
    }

    fun onImportClick() {
        viewModelScope.launch { _events.send(ImportExportEvent.RequestImportFile) }
    }

    fun onBitwardenImportClick() {
        viewModelScope.launch { _events.send(ImportExportEvent.RequestBitwardenFile) }
    }

    fun onImportFileSelected(uri: Uri) {
        viewModelScope.launch {
            readFile(uri)?.let { data ->
                pendingFile = data
                _uiState.update { it.copy(passwordDialog = FilePassword.IMPORT) }
            }
        }
    }

    /** Imports an unprotected export straight away; a password-protected one once its password is in. */
    fun onBitwardenFileSelected(uri: Uri) {
        viewModelScope.launch {
            val data = readFile(uri) ?: return@launch
            runSuspendCatching { bitwardenImporter.needsPassword(data) }.fold(
                onSuccess = { needsPassword ->
                    if (needsPassword) {
                        pendingFile = data
                        _uiState.update { it.copy(passwordDialog = FilePassword.BITWARDEN) }
                    } else {
                        importBitwarden(data, password = null)
                    }
                },
                onFailure = { eventBus.send(AppEvent.ShowToast(bitwardenError(it))) },
            )
        }
    }

    /**
     * An export is encrypted with a new password, which must meet every rule; an import is opened
     * with the one it was made with, whatever the rules were then.
     */
    fun checkPassword(password: String): PasswordCheck =
        if (_uiState.value.passwordDialog == FilePassword.EXPORT) {
            PasswordCheck.ofNew(password)
        } else {
            PasswordCheck.ofExisting(password)
        }

    fun onPasswordEntered(password: String) {
        if (!checkPassword(password).isAcceptable) return
        val purpose = _uiState.value.passwordDialog ?: return
        clearPendingPassword()
        pendingPassword = password.toCharArray()
        _uiState.update { it.copy(passwordDialog = null) }

        when (purpose) {
            FilePassword.EXPORT -> viewModelScope.launch { _events.send(ImportExportEvent.RequestExportFile) }
            FilePassword.IMPORT -> takePendingFile()?.let(::importBackup)
            FilePassword.BITWARDEN -> takePendingFile()?.let { importBitwarden(it, pendingPassword) }
        }
    }

    fun dismissPasswordDialog() {
        _uiState.update { it.copy(passwordDialog = null) }
        clearPendingPassword()
        pendingFile = null
    }

    fun executeExport(uri: Uri) {
        viewModelScope.launch {
            val result =
                runSuspendCatching {
                    // `finally`, not code after the call: the password must be wiped even if the
                    // coroutine is cancelled mid-backup (runSuspendCatching rethrows cancellation).
                    // It is done with once the backup is encrypted, before the file is written.
                    val data =
                        try {
                            backupManager.exportDatabase(pendingPassword)
                        } finally {
                            clearPendingPassword()
                        }
                    pickedFiles.write(uri, data)
                }
            result.fold(
                onSuccess = { eventBus.send(AppEvent.ShowToast(textOf(R.string.export_success))) },
                onFailure = { e ->
                    eventBus.send(AppEvent.ShowToast(textOf(R.string.export_error, e.message.toString())))
                },
            )
        }
    }

    private fun importBackup(data: ByteArray) {
        importing(
            action = { backupManager.importDatabase(data, pendingPassword) },
            success = { textOf(R.string.import_success) },
            error = { e ->
                when (e) {
                    is BadPaddingException -> textOf(R.string.import_error_wrong_password)
                    is NewerBackupFormatException -> textOf(R.string.import_error_newer_app)
                    else -> textOf(R.string.import_error, e.message.toString())
                }
            },
        )
    }

    private fun importBitwarden(
        data: ByteArray,
        password: CharArray?,
    ) {
        importing(
            action = { bitwardenImporter.import(data, password) },
            success = ::bitwardenSuccess,
            error = ::bitwardenError,
        )
    }

    /** Runs an import with the busy indicator up, wiping the password whatever happens. */
    private fun <T> importing(
        action: suspend () -> T,
        success: (T) -> Text,
        error: (Throwable) -> Text,
    ) {
        _uiState.update { it.copy(isImporting = true) }
        viewModelScope.launch {
            // `finally`, not code after the call: the password must be wiped even if the
            // coroutine is cancelled mid-import (runSuspendCatching rethrows cancellation).
            val result =
                try {
                    runSuspendCatching { action() }
                } finally {
                    clearPendingPassword()
                    _uiState.update { it.copy(isImporting = false) }
                }
            eventBus.send(AppEvent.ShowToast(result.fold(onSuccess = success, onFailure = error)))
        }
    }

    private fun bitwardenSuccess(result: BitwardenImportResult): Text =
        if (result.skipped == 0) {
            textOf(R.string.bitwarden_import_success, result.imported)
        } else {
            textOf(R.string.bitwarden_import_success_skipped, result.imported, result.skipped)
        }

    private fun bitwardenError(e: Throwable): Text =
        when (e) {
            is BadPaddingException -> textOf(R.string.import_error_wrong_password)
            is AccountRestrictedBitwardenExportException -> textOf(R.string.bitwarden_error_account_restricted)
            is NotABitwardenExportException -> textOf(R.string.bitwarden_error_not_export)
            else -> textOf(R.string.import_error, e.message.toString())
        }

    private suspend fun readFile(uri: Uri): ByteArray? =
        runSuspendCatching { pickedFiles.read(uri) }
            .onFailure { e -> eventBus.send(AppEvent.ShowToast(textOf(R.string.read_file_error, e.message.toString()))) }
            .getOrNull()

    private fun takePendingFile(): ByteArray? = pendingFile.also { pendingFile = null }

    /**
     * Wipes the file password from memory. Reassigning `charArrayOf()` alone only drops the
     * reference and leaves the old characters readable until GC — always go through here.
     */
    private fun clearPendingPassword() {
        pendingPassword.fill('\u0000')
        pendingPassword = charArrayOf()
    }
}

data class ImportExportState(
    /** What the open password dialog asks for, if one is open. */
    val passwordDialog: FilePassword? = null,
    val isImporting: Boolean = false,
)

/** What a file password is for: a new backup's, an old backup's, or a Bitwarden export's. */
enum class FilePassword {
    EXPORT,
    IMPORT,
    BITWARDEN,
}
