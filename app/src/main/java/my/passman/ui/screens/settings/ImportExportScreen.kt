package my.passman.ui.screens.settings

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import my.passman.R
import my.passman.ui.components.GroupCard
import my.passman.ui.screens.settings.ImportExportViewModel.ImportExportEvent

/** Records in and out through files: this app's backup both ways, and other apps' exports in. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportExportScreen(
    viewModel: ImportExportViewModel,
    onBack: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    BackHandler { onBack() }

    val createDocumentLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument("application/octet-stream"),
        ) { uri -> uri?.let(viewModel::executeExport) }

    val openBackupLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocument(),
        ) { uri -> uri?.let(viewModel::onImportFileSelected) }

    val openBitwardenLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocument(),
        ) { uri -> uri?.let(viewModel::onBitwardenFileSelected) }

    val openCsvLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocument(),
        ) { uri -> uri?.let(viewModel::onCsvFileSelected) }

    LaunchedEffect(viewModel) {
        for (event in viewModel.events) {
            when (event) {
                ImportExportEvent.RequestExportFile -> createDocumentLauncher.launch("mypassman_backup.pman")
                ImportExportEvent.RequestImportFile -> openBackupLauncher.launch(arrayOf("application/octet-stream", "*/*"))
                ImportExportEvent.RequestBitwardenFile -> openBitwardenLauncher.launch(arrayOf("application/json", "*/*"))
                ImportExportEvent.RequestCsvFile -> openCsvLauncher.launch(arrayOf("text/csv", "text/comma-separated-values", "*/*"))
            }
        }
    }

    state.passwordDialog?.let { purpose ->
        val isBitwarden = purpose == FilePassword.BITWARDEN
        var password by remember { mutableStateOf("") }
        var passwordVisible by remember { mutableStateOf(false) }
        val check = remember(password, purpose) { viewModel.checkPassword(password) }
        val missingRequirements = check.missingRequirements

        SettingsDialog(
            title = stringResource(if (isBitwarden) R.string.bitwarden_password_title else R.string.backup_password_title),
            onDismissRequest = { viewModel.dismissPasswordDialog() },
            actions = {
                TextButton(onClick = { viewModel.dismissPasswordDialog() }) {
                    Text(stringResource(R.string.cancel))
                }
                TextButton(
                    enabled = check.isAcceptable,
                    onClick = { viewModel.onPasswordEntered(password) },
                ) {
                    Text(stringResource(R.string.yes))
                }
            },
        ) {
            Column(modifier = Modifier.padding(horizontal = 24.dp)) {
                Text(stringResource(if (isBitwarden) R.string.bitwarden_password_message else R.string.backup_password_message))
                if (missingRequirements != null) {
                    Spacer(modifier = Modifier.height(16.dp))
                    PasswordRequirementsList(missingRequirements)
                }
                Spacer(modifier = Modifier.height(16.dp))
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text(stringResource(R.string.label_secret)) },
                    visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                    trailingIcon = {
                        val image = if (passwordVisible) Icons.Default.Visibility else Icons.Default.VisibilityOff
                        val description =
                            if (passwordVisible) {
                                stringResource(
                                    R.string.hide_secret,
                                )
                            } else {
                                stringResource(R.string.show_secret)
                            }

                        IconButton(onClick = { passwordVisible = !passwordVisible }) {
                            Icon(imageVector = image, contentDescription = description)
                        }
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    isError = password.isNotEmpty() && !missingRequirements.isNullOrEmpty(),
                )
            }
        }
    }

    state.csvImported?.let { result ->
        SettingsDialog(
            title = stringResource(R.string.csv_imported_title),
            onDismissRequest = viewModel::dismissCsvImported,
            actions = {
                TextButton(onClick = viewModel::dismissCsvImported) {
                    Text(stringResource(R.string.csv_keep_file))
                }
                TextButton(onClick = viewModel::onDeleteImportedCsv) {
                    Text(stringResource(R.string.csv_delete_file))
                }
            },
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(stringResource(R.string.csv_imported_counts, result.added, result.existing))
                if (result.skipped > 0) {
                    Text(stringResource(R.string.csv_imported_skipped, result.skipped))
                }
                Text(stringResource(R.string.csv_delete_hint))
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_import_export)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back_description))
                    }
                },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            // Opening a password-protected export takes a moment: its key is slow to make on purpose.
            if (state.isImporting) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                GroupCard {
                    SettingsItem(
                        title = stringResource(R.string.settings_export),
                        icon = Icons.Outlined.Upload,
                        value = stringResource(R.string.settings_export_summary),
                        onClick = viewModel::onExportClick,
                    )
                    HorizontalDivider()
                    SettingsItem(
                        title = stringResource(R.string.settings_import),
                        icon = Icons.Outlined.Download,
                        value = stringResource(R.string.settings_import_summary),
                        onClick = viewModel::onImportClick,
                    )
                }
                GroupCard {
                    SettingsItem(
                        title = stringResource(R.string.bitwarden_import),
                        icon = Icons.Outlined.Shield,
                        value = stringResource(R.string.bitwarden_import_summary),
                        onClick = viewModel::onBitwardenImportClick,
                    )
                    HorizontalDivider()
                    SettingsItem(
                        title = stringResource(R.string.csv_import),
                        icon = Icons.Outlined.TableChart,
                        value = stringResource(R.string.csv_import_summary),
                        onClick = viewModel::onCsvImportClick,
                    )
                }
            }
        }
    }
}
