package my.passman.ui.screens.settings

import android.net.Uri
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import my.passman.R
import my.passman.data.backup.BackupManager
import my.passman.data.backup.NewerBackupFormatException
import my.passman.data.backup.PickedFiles
import my.passman.data.bitwarden.AccountRestrictedBitwardenExportException
import my.passman.data.bitwarden.BitwardenImportResult
import my.passman.data.bitwarden.BitwardenImporter
import my.passman.data.bitwarden.NotABitwardenExportException
import my.passman.data.csv.CsvImportResult
import my.passman.data.csv.CsvImporter
import my.passman.data.csv.NotAPasswordCsvException
import my.passman.ui.AppEvent
import my.passman.ui.AppEventBus
import my.passman.ui.screens.settings.ImportExportViewModel.ImportExportEvent
import my.passman.ui.textOf
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.io.IOException
import javax.crypto.AEADBadTagException
import javax.crypto.BadPaddingException

@OptIn(ExperimentalCoroutinesApi::class)
class ImportExportViewModelTest {
    private val backupManager = mockk<BackupManager>(relaxUnitFun = true)
    private val bitwardenImporter = mockk<BitwardenImporter>()
    private val csvImporter = mockk<CsvImporter>()
    private val pickedFiles = mockk<PickedFiles>(relaxUnitFun = true)
    private val pickedFile = mockk<Uri>()
    private val eventBus = AppEventBus()

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Suppress("UnusedReceiverParameter")
    private fun TestScope.viewModel() = ImportExportViewModel(backupManager, bitwardenImporter, csvImporter, pickedFiles, eventBus)

    private val ImportExportViewModel.state get() = uiState.value

    private fun <T> ReceiveChannel<T>.drain(): List<T> = generateSequence { tryReceive().getOrNull() }.toList()

    private fun toasts() = eventBus.events.drain().map { (it as AppEvent.ShowToast).text }

    private fun toast(
        resId: Int,
        vararg args: Any,
    ) = listOf(textOf(resId, *args))

    @Nested
    inner class Backup {
        @Test
        fun export_asksPasswordThenFileThenWrites() =
            runTest {
                val vm = viewModel()

                val passed = mutableListOf<CharArray>()
                // The ViewModel zeroes the password array after use, and mockk keeps a reference
                // to it, so `coVerify(..., "backup-2026".toCharArray())` would see '\u0000's. Record a
                // copy at call time instead.
                val seen = mutableListOf<String>()
                coEvery { backupManager.exportDatabase(capture(passed)) } answers {
                    seen += String(firstArg<CharArray>())
                    BACKUP
                }
                vm.onExportClick()
                advanceUntilIdle()
                assertTrue(vm.state.passwordDialog != null)
                assertEquals(FilePassword.EXPORT, vm.state.passwordDialog)

                vm.onPasswordEntered("backup-2026")
                advanceUntilIdle()
                assertNull(vm.state.passwordDialog)
                assertEquals(listOf(ImportExportEvent.RequestExportFile), vm.events.drain())

                vm.executeExport(pickedFile)
                advanceUntilIdle()

                coVerify { pickedFiles.write(pickedFile, BACKUP) }
                assertEquals(listOf("backup-2026"), seen)
                assertTrue(passed.single().all { it == '\u0000' })
                assertEquals(toast(R.string.export_success), toasts())
            }

        @Test
        fun export_unwritableFile_showsErrorAndForgetsPassword() =
            runTest {
                // The ViewModel zeroes the password array after use, and mockk keeps a reference
                // to it, so `coVerify(..., "backup-2026".toCharArray())` would see '\u0000's. Record a
                // copy at call time instead.
                val seen = mutableListOf<String>()
                coEvery { backupManager.exportDatabase(any()) } answers {
                    seen += String(firstArg<CharArray>())
                    BACKUP
                }
                coEvery { pickedFiles.write(pickedFile, any()) } throws IOException("disk full")
                val vm = viewModel()
                vm.onExportClick()
                vm.onPasswordEntered("backup-2026")
                advanceUntilIdle()

                vm.executeExport(pickedFile)
                advanceUntilIdle()
                assertEquals(toast(R.string.export_error, "disk full"), toasts())

                vm.executeExport(pickedFile)
                advanceUntilIdle()
                assertEquals(listOf("backup-2026", ""), seen)
            }

        @Test
        fun export_weakPassword_isRefused_andTheDialogStays() =
            runTest {
                val vm = viewModel()
                vm.onExportClick()
                advanceUntilIdle()
                assertFalse(vm.checkPassword("pw").isAcceptable)

                vm.onPasswordEntered("pw")
                advanceUntilIdle()

                assertTrue(vm.state.passwordDialog != null)
                assertEquals(FilePassword.EXPORT, vm.state.passwordDialog)
                assertTrue(vm.events.drain().isEmpty())
            }

        @Test
        fun import_takesThePasswordTheBackupWasMadeWith_whateverTheRules() =
            runTest {
                val vm = viewModel()
                vm.onImportClick()
                advanceUntilIdle()

                val check = vm.checkPassword("pw")

                assertTrue(check.isAcceptable)
                assertNull(check.missingRequirements)
            }

        @Test
        fun dismissPasswordDialog_resetsMode() =
            runTest {
                val vm = viewModel()
                vm.onExportClick()

                vm.dismissPasswordDialog()
                advanceUntilIdle()

                assertNull(vm.state.passwordDialog)
            }

        @Test
        fun passwordWithoutMode_doesNothing() =
            runTest {
                val vm = viewModel()

                vm.onPasswordEntered("pw")
                advanceUntilIdle()

                assertTrue(vm.events.drain().isEmpty())
                coVerify(exactly = 0) { backupManager.importDatabase(any<ByteArray>(), any()) }
            }

        @Test
        fun onImportClick_requestsFile() =
            runTest {
                val vm = viewModel()

                vm.onImportClick()
                advanceUntilIdle()

                assertEquals(listOf(ImportExportEvent.RequestImportFile), vm.events.drain())
            }

        private fun TestScope.importWithPassword(vm: ImportExportViewModel) {
            coEvery { pickedFiles.read(pickedFile) } returns byteArrayOf(1, 2, 3)
            vm.onImportFileSelected(pickedFile)
            advanceUntilIdle()
            assertTrue(vm.state.passwordDialog != null)
            assertEquals(FilePassword.IMPORT, vm.state.passwordDialog)

            vm.onPasswordEntered("pw")
            advanceUntilIdle()
        }

        @Test
        fun import_readsFileAsksPasswordAndRestores() =
            runTest {
                val passed = mutableListOf<CharArray>()
                // The ViewModel zeroes the password array after use, and mockk keeps a reference
                // to it, so `coVerify(..., "pw".toCharArray())` would see '\u0000's. Record a
                // copy at call time instead.
                val seen = mutableListOf<String>()
                coEvery { backupManager.importDatabase(any<ByteArray>(), capture(passed)) } answers {
                    seen += String(secondArg<CharArray>())
                }
                val vm = viewModel()

                importWithPassword(vm)

                coVerify { backupManager.importDatabase(byteArrayOf(1, 2, 3), any()) }
                assertEquals(listOf("pw"), seen)
                assertTrue(passed.single().all { it == '\u0000' })
                assertEquals(toast(R.string.import_success), toasts())
            }

        @Test
        fun import_wrongPassword_showsDedicatedError() =
            runTest {
                coEvery { backupManager.importDatabase(any<ByteArray>(), any()) } throws AEADBadTagException()
                val vm = viewModel()

                importWithPassword(vm)

                assertEquals(toast(R.string.import_error_wrong_password), toasts())
            }

        @Test
        fun import_backupFromNewerApp_asksToUpdate() =
            runTest {
                coEvery { backupManager.importDatabase(any<ByteArray>(), any()) } throws NewerBackupFormatException(2)
                val vm = viewModel()

                importWithPassword(vm)

                assertEquals(toast(R.string.import_error_newer_app), toasts())
            }

        @Test
        fun import_otherFailure_showsMessage() =
            runTest {
                coEvery { backupManager.importDatabase(any<ByteArray>(), any()) } throws IllegalArgumentException("not a backup")
                val vm = viewModel()

                importWithPassword(vm)

                assertEquals(toast(R.string.import_error, "not a backup"), toasts())
            }

        @Test
        fun import_unreadableFile_showsErrorWithoutPasswordDialog() =
            runTest {
                coEvery { pickedFiles.read(pickedFile) } throws IOException("permission denied")
                val vm = viewModel()

                vm.onImportFileSelected(pickedFile)
                advanceUntilIdle()

                assertNull(vm.state.passwordDialog)
                assertEquals(toast(R.string.read_file_error, "permission denied"), toasts())
            }
    }

    @Nested
    inner class Bitwarden {
        @Test
        fun click_requestsFile() =
            runTest {
                val vm = viewModel()

                vm.onBitwardenImportClick()
                advanceUntilIdle()

                assertEquals(listOf(ImportExportEvent.RequestBitwardenFile), vm.events.drain())
            }

        @Test
        fun plainExport_importsWithoutAskingAPassword() =
            runTest {
                coEvery { pickedFiles.read(pickedFile) } returns EXPORT
                coEvery { bitwardenImporter.needsPassword(EXPORT) } returns false
                coEvery { bitwardenImporter.import(EXPORT, null, any()) } returns BitwardenImportResult(imported = 4, skipped = 0)
                val vm = viewModel()

                vm.onBitwardenFileSelected(pickedFile)
                advanceUntilIdle()

                assertNull(vm.state.passwordDialog)
                assertFalse(vm.state.isImporting)
                assertEquals(toast(R.string.bitwarden_import_success, 4), toasts())
            }

        @Test
        fun protectedExport_asksItsPassword_thenImports_andForgetsIt() =
            runTest {
                val passed = mutableListOf<CharArray?>()
                val seen = mutableListOf<String?>()
                coEvery { pickedFiles.read(pickedFile) } returns EXPORT
                coEvery { bitwardenImporter.needsPassword(EXPORT) } returns true
                coEvery { bitwardenImporter.import(EXPORT, captureNullable(passed), any()) } answers {
                    seen += secondArg<CharArray?>()?.let(::String)
                    BitwardenImportResult(imported = 3, skipped = 2)
                }
                val vm = viewModel()

                vm.onBitwardenFileSelected(pickedFile)
                advanceUntilIdle()
                assertEquals(FilePassword.BITWARDEN, vm.state.passwordDialog)
                // The export's own password, whatever this app's rules for new ones.
                assertTrue(vm.checkPassword("pw").isAcceptable)

                vm.onPasswordEntered("pw")
                advanceUntilIdle()

                assertNull(vm.state.passwordDialog)
                assertEquals(listOf<String?>("pw"), seen)
                assertTrue(passed.single()!!.all { it == '\u0000' })
                assertEquals(toast(R.string.bitwarden_import_success_skipped, 3, 2), toasts())
            }

        @Test
        fun protectedExport_wrongPassword_saysSo() =
            runTest {
                coEvery { pickedFiles.read(pickedFile) } returns EXPORT
                coEvery { bitwardenImporter.needsPassword(EXPORT) } returns true
                coEvery { bitwardenImporter.import(EXPORT, any(), any()) } throws BadPaddingException()
                val vm = viewModel()

                vm.onBitwardenFileSelected(pickedFile)
                advanceUntilIdle()
                vm.onPasswordEntered("wrong")
                advanceUntilIdle()

                assertEquals(toast(R.string.import_error_wrong_password), toasts())
            }

        @Test
        fun dismissedPassword_importsNothing() =
            runTest {
                coEvery { pickedFiles.read(pickedFile) } returns EXPORT
                coEvery { bitwardenImporter.needsPassword(EXPORT) } returns true
                val vm = viewModel()
                vm.onBitwardenFileSelected(pickedFile)
                advanceUntilIdle()

                vm.dismissPasswordDialog()
                vm.onPasswordEntered("pw")
                advanceUntilIdle()

                assertNull(vm.state.passwordDialog)
                coVerify(exactly = 0) { bitwardenImporter.import(any(), any(), any()) }
            }

        @Test
        fun accountRestrictedExport_explainsHowToExportAgain() =
            runTest {
                coEvery { pickedFiles.read(pickedFile) } returns EXPORT
                coEvery { bitwardenImporter.needsPassword(EXPORT) } throws AccountRestrictedBitwardenExportException()
                val vm = viewModel()

                vm.onBitwardenFileSelected(pickedFile)
                advanceUntilIdle()

                assertNull(vm.state.passwordDialog)
                assertEquals(toast(R.string.bitwarden_error_account_restricted), toasts())
            }

        @Test
        fun otherFile_isNotAnExport() =
            runTest {
                coEvery { pickedFiles.read(pickedFile) } returns EXPORT
                coEvery { bitwardenImporter.needsPassword(EXPORT) } throws NotABitwardenExportException()
                val vm = viewModel()

                vm.onBitwardenFileSelected(pickedFile)
                advanceUntilIdle()

                assertEquals(toast(R.string.bitwarden_error_not_export), toasts())
            }
    }

    @Nested
    inner class Csv {
        private val result = CsvImportResult(added = 3, existing = 1, skipped = 0)

        private fun TestScope.imported(): ImportExportViewModel {
            coEvery { pickedFiles.read(pickedFile) } returns CSV
            coEvery { csvImporter.import(CSV, any()) } returns result
            val vm = viewModel()
            vm.onCsvFileSelected(pickedFile)
            advanceUntilIdle()
            return vm
        }

        @Test
        fun click_requestsFile() =
            runTest {
                val vm = viewModel()

                vm.onCsvImportClick()
                advanceUntilIdle()

                assertEquals(listOf(ImportExportEvent.RequestCsvFile), vm.events.drain())
            }

        @Test
        fun import_showsWhatCameIn_andOffersToDeleteTheFile() =
            runTest {
                val vm = imported()

                assertEquals(result, vm.state.csvImported)
                assertFalse(vm.state.isImporting)
                assertTrue(toasts().isEmpty())
            }

        @Test
        fun deleting_deletesTheImportedFile() =
            runTest {
                coEvery { pickedFiles.delete(pickedFile) } returns true
                val vm = imported()

                vm.onDeleteImportedCsv()
                advanceUntilIdle()

                assertNull(vm.state.csvImported)
                coVerify(exactly = 1) { pickedFiles.delete(pickedFile) }
                assertEquals(toast(R.string.csv_file_deleted), toasts())
            }

        @Test
        fun fileThatCannotBeDeleted_saysSo() =
            runTest {
                coEvery { pickedFiles.delete(pickedFile) } returns false
                val vm = imported()

                vm.onDeleteImportedCsv()
                advanceUntilIdle()

                assertEquals(toast(R.string.csv_delete_failed), toasts())
            }

        @Test
        fun keeping_leavesTheFile() =
            runTest {
                val vm = imported()

                vm.dismissCsvImported()
                vm.onDeleteImportedCsv()
                advanceUntilIdle()

                assertNull(vm.state.csvImported)
                coVerify(exactly = 0) { pickedFiles.delete(any()) }
            }

        @Test
        fun fileWithoutPasswords_isRefused() =
            runTest {
                coEvery { pickedFiles.read(pickedFile) } returns CSV
                coEvery { csvImporter.import(CSV, any()) } throws NotAPasswordCsvException()
                val vm = viewModel()

                vm.onCsvFileSelected(pickedFile)
                advanceUntilIdle()

                assertNull(vm.state.csvImported)
                assertEquals(toast(R.string.csv_error_not_passwords), toasts())
            }
    }

    private companion object {
        val BACKUP = byteArrayOf(7, 8, 9)
        val EXPORT = "{}".toByteArray()
        val CSV = "name,password".toByteArray()
    }
}
