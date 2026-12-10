package my.passman.ui.screens.settings

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.automirrored.outlined.Login
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Copyright
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Policy
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import my.passman.R
import my.passman.data.AppTheme
import my.passman.data.SortOrder
import my.passman.data.SyncProblem
import my.passman.data.SyncProvider
import my.passman.ui.components.HintBanner
import my.passman.util.BiometricAuthenticator
import my.passman.util.PasswordValidator
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val PRIVACY_POLICY_URL = "https://github.com/kitfist0/MyPassMan/blob/main/PRIVACY_POLICY.md"
private const val LICENSE_URL = "https://github.com/kitfist0/MyPassMan/blob/main/LICENSE"
private const val SOURCE_CODE_URL = "https://github.com/kitfist0/MyPassMan"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onManageTags: () -> Unit,
    onSetupNewPin: () -> Unit,
    onBack: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val activity = LocalActivity.current as FragmentActivity

    BackHandler {
        onBack()
    }

    val createDocumentLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument("application/octet-stream"),
        ) { uri ->
            uri?.let {
                activity.contentResolver.openOutputStream(it)?.let { os ->
                    viewModel.executeExport(os)
                }
            }
        }

    val openDocumentLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocument(),
        ) { uri ->
            uri?.let {
                activity.contentResolver.openInputStream(it)?.let { isStream ->
                    viewModel.onImportFileSelected(isStream)
                }
            }
        }

    val driveConsentLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.StartIntentSenderForResult(),
        ) { result ->
            viewModel.onDriveConsentResult(result.resultCode == Activity.RESULT_OK)
        }

    val yandexLoginLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.StartActivityForResult(),
        ) { result ->
            viewModel.onYandexLoginResult(result.data)
        }

    LaunchedEffect(viewModel) {
        for (event in viewModel.events) {
            when (event) {
                SettingsViewModel.SettingsEvent.RequestExportFile -> {
                    createDocumentLauncher.launch("mypassman_backup.pman")
                }
                SettingsViewModel.SettingsEvent.RequestImportFile -> {
                    openDocumentLauncher.launch(arrayOf("application/octet-stream", "*/*"))
                }
                is SettingsViewModel.SettingsEvent.RequestDriveConsent -> {
                    driveConsentLauncher.launch(
                        IntentSenderRequest.Builder(event.pendingIntent.intentSender).build(),
                    )
                }
                is SettingsViewModel.SettingsEvent.RequestYandexLogin -> {
                    yandexLoginLauncher.launch(event.intent)
                }
            }
        }
    }

    val sortOrderLabel =
        when (state.sortOrder) {
            SortOrder.BY_NAME -> stringResource(R.string.sort_alphabetical)
            SortOrder.BY_TAG -> stringResource(R.string.sort_tag)
            SortOrder.BY_CREATED -> stringResource(R.string.sort_creation_time)
            SortOrder.BY_MODIFIED -> stringResource(R.string.sort_modified_time)
        }

    val themeLabel =
        when (state.theme) {
            AppTheme.LIGHT -> stringResource(R.string.theme_light)
            AppTheme.DARK -> stringResource(R.string.theme_dark)
            AppTheme.SYSTEM -> stringResource(R.string.theme_system)
        }

    if (state.showThemeDialog) {
        SettingsDialog(
            title = stringResource(R.string.select_theme),
            onDismissRequest = { viewModel.dismissThemeDialog() },
            actions = {
                TextButton(onClick = { viewModel.dismissThemeDialog() }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        ) {
            Column {
                SettingsOptionRow(
                    label = stringResource(R.string.theme_light),
                    selected = state.theme == AppTheme.LIGHT,
                    onClick = {
                        viewModel.onThemeChange(AppTheme.LIGHT)
                        viewModel.dismissThemeDialog()
                    },
                )
                SettingsOptionRow(
                    label = stringResource(R.string.theme_dark),
                    selected = state.theme == AppTheme.DARK,
                    onClick = {
                        viewModel.onThemeChange(AppTheme.DARK)
                        viewModel.dismissThemeDialog()
                    },
                )
                SettingsOptionRow(
                    label = stringResource(R.string.theme_system),
                    selected = state.theme == AppTheme.SYSTEM,
                    onClick = {
                        viewModel.onThemeChange(AppTheme.SYSTEM)
                        viewModel.dismissThemeDialog()
                    },
                )
            }
        }
    }

    if (state.showSortDialog) {
        SettingsDialog(
            title = stringResource(R.string.select_sort),
            onDismissRequest = { viewModel.dismissSortDialog() },
            actions = {
                TextButton(onClick = { viewModel.dismissSortDialog() }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        ) {
            Column {
                SettingsOptionRow(
                    label = stringResource(R.string.sort_alphabetical),
                    selected = state.sortOrder == SortOrder.BY_NAME,
                    onClick = {
                        viewModel.onSortOrderChange(SortOrder.BY_NAME)
                        viewModel.dismissSortDialog()
                    },
                )
                SettingsOptionRow(
                    label = stringResource(R.string.sort_tag),
                    selected = state.sortOrder == SortOrder.BY_TAG,
                    onClick = {
                        viewModel.onSortOrderChange(SortOrder.BY_TAG)
                        viewModel.dismissSortDialog()
                    },
                )
                SettingsOptionRow(
                    label = stringResource(R.string.sort_creation_time),
                    selected = state.sortOrder == SortOrder.BY_CREATED,
                    onClick = {
                        viewModel.onSortOrderChange(SortOrder.BY_CREATED)
                        viewModel.dismissSortDialog()
                    },
                )
                SettingsOptionRow(
                    label = stringResource(R.string.sort_modified_time),
                    selected = state.sortOrder == SortOrder.BY_MODIFIED,
                    onClick = {
                        viewModel.onSortOrderChange(SortOrder.BY_MODIFIED)
                        viewModel.dismissSortDialog()
                    },
                )
            }
        }
    }

    if (state.showAboutDialog) {
        val packageInfo =
            remember {
                runCatching {
                    activity.packageManager.getPackageInfo(activity.packageName, 0)
                }.getOrNull()
            }
        val versionName = packageInfo?.versionName ?: "Unknown"
        val uriHandler = LocalUriHandler.current

        BasicAlertDialog(onDismissRequest = { viewModel.dismissAboutDialog() }) {
            SettingsDialogSurface {
                Column(modifier = Modifier.padding(top = 24.dp, bottom = 8.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 24.dp),
                    ) {
                        Image(
                            painter = painterResource(R.mipmap.ic_midnight),
                            contentDescription = null,
                            modifier = Modifier.size(48.dp),
                        )
                        Spacer(modifier = Modifier.width(16.dp))
                        Column {
                            Text(
                                text = stringResource(R.string.app_name) + " v" + versionName,
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                text = "MidnightDev, 2026",
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                    AboutDialogAction(
                        icon = Icons.Outlined.Policy,
                        label = stringResource(R.string.settings_privacy_policy),
                        onClick = { uriHandler.openUri(PRIVACY_POLICY_URL) },
                    )
                    AboutDialogAction(
                        icon = Icons.Outlined.Copyright,
                        label = stringResource(R.string.about_copyright),
                        onClick = { uriHandler.openUri(LICENSE_URL) },
                    )
                    AboutDialogAction(
                        icon = Icons.Outlined.Code,
                        label = stringResource(R.string.about_source_code),
                        onClick = { uriHandler.openUri(SOURCE_CODE_URL) },
                    )
                    TextButton(
                        onClick = { viewModel.dismissAboutDialog() },
                        modifier = Modifier.align(Alignment.End).padding(horizontal = 16.dp),
                    ) {
                        Text(stringResource(R.string.close))
                    }
                }
            }
        }
    }

    if (state.showDisablePinDialog) {
        SettingsDialog(
            title = stringResource(R.string.disable_pin_title),
            onDismissRequest = { viewModel.dismissDisablePinDialog() },
            actions = {
                TextButton(onClick = { viewModel.dismissDisablePinDialog() }) {
                    Text(stringResource(R.string.cancel))
                }
                TextButton(
                    onClick = { viewModel.confirmDisablePin() },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) {
                    Text(stringResource(R.string.disable))
                }
            },
        ) {
            Text(
                text = stringResource(R.string.disable_pin_text),
                modifier = Modifier.padding(horizontal = 24.dp),
            )
        }
    }

    if (state.showSyncPassphraseDialog) {
        val mode = state.syncPassphraseMode
        var passphrase by remember(mode) { mutableStateOf("") }
        var passphraseVisible by remember { mutableStateOf(false) }
        // An existing backup's passphrase predates nothing we can check, so only a new one is validated.
        val isNewPassphrase = mode != SyncPassphraseMode.EXISTING
        val missingRequirements = remember(passphrase) { PasswordValidator.validate(passphrase) }
        val canConfirm = if (isNewPassphrase) missingRequirements.isEmpty() else passphrase.isNotEmpty()

        SettingsDialog(
            title =
                stringResource(
                    when (mode) {
                        SyncPassphraseMode.NEW -> R.string.sync_passphrase_title
                        SyncPassphraseMode.EXISTING -> R.string.sync_passphrase_existing_title
                        SyncPassphraseMode.REPLACE -> R.string.sync_passphrase_replace_title
                    },
                ),
            onDismissRequest = { viewModel.dismissSyncPassphraseDialog() },
            actions = {
                TextButton(onClick = { viewModel.dismissSyncPassphraseDialog() }) {
                    Text(stringResource(R.string.cancel))
                }
                TextButton(
                    enabled = canConfirm,
                    onClick = { viewModel.enableSync(passphrase) },
                    colors =
                        if (mode == SyncPassphraseMode.REPLACE) {
                            ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                        } else {
                            ButtonDefaults.textButtonColors()
                        },
                ) {
                    Text(
                        stringResource(
                            when (mode) {
                                SyncPassphraseMode.NEW -> R.string.enable
                                SyncPassphraseMode.EXISTING -> R.string.sync_passphrase_existing_confirm
                                SyncPassphraseMode.REPLACE -> R.string.reset_backup_confirm
                            },
                        ),
                    )
                }
            },
        ) {
            Column(modifier = Modifier.padding(horizontal = 24.dp)) {
                Text(
                    stringResource(
                        when (mode) {
                            SyncPassphraseMode.NEW -> R.string.sync_passphrase_message
                            SyncPassphraseMode.EXISTING -> R.string.sync_passphrase_existing_message
                            SyncPassphraseMode.REPLACE -> R.string.sync_passphrase_replace_message
                        },
                    ),
                )
                if (isNewPassphrase) {
                    Spacer(modifier = Modifier.height(16.dp))
                    PasswordRequirementsList(missingRequirements)
                }
                Spacer(modifier = Modifier.height(16.dp))
                OutlinedTextField(
                    value = passphrase,
                    onValueChange = { passphrase = it },
                    label = { Text(stringResource(R.string.label_secret)) },
                    visualTransformation = if (passphraseVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        val image = if (passphraseVisible) Icons.Default.Visibility else Icons.Default.VisibilityOff
                        val description =
                            if (passphraseVisible) {
                                stringResource(R.string.hide_secret)
                            } else {
                                stringResource(R.string.show_secret)
                            }
                        IconButton(onClick = { passphraseVisible = !passphraseVisible }) {
                            Icon(imageVector = image, contentDescription = description)
                        }
                    },
                    supportingText =
                        if (state.isSyncPassphraseWrong) {
                            { Text(stringResource(R.string.sync_passphrase_wrong)) }
                        } else {
                            null
                        },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    isError =
                        state.isSyncPassphraseWrong ||
                            (isNewPassphrase && passphrase.isNotEmpty() && missingRequirements.isNotEmpty()),
                )
                if (mode == SyncPassphraseMode.EXISTING) {
                    TextButton(
                        onClick = { viewModel.onForgotSyncPassphrase() },
                        contentPadding = PaddingValues(horizontal = 0.dp),
                    ) {
                        Text(stringResource(R.string.sync_passphrase_forgot))
                    }
                }
            }
        }
    }

    if (state.showSyncProviderDialog) {
        SettingsDialog(
            title = stringResource(R.string.select_sync_provider),
            onDismissRequest = { viewModel.dismissSyncProviderDialog() },
            actions = {
                TextButton(onClick = { viewModel.dismissSyncProviderDialog() }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        ) {
            Column {
                SettingsOptionRow(
                    label = stringResource(R.string.sync_provider_none),
                    selected = state.syncProvider == SyncProvider.NONE,
                    onClick = { viewModel.onSyncProviderSelected(SyncProvider.NONE) },
                )
                SettingsOptionRow(
                    label = stringResource(R.string.sync_provider_google_drive),
                    selected = state.syncProvider == SyncProvider.GOOGLE_DRIVE,
                    onClick = { viewModel.onSyncProviderSelected(SyncProvider.GOOGLE_DRIVE) },
                )
                SettingsOptionRow(
                    label = stringResource(R.string.sync_provider_yandex_disk),
                    selected = state.syncProvider == SyncProvider.YANDEX_DISK,
                    onClick = { viewModel.onSyncProviderSelected(SyncProvider.YANDEX_DISK) },
                )
            }
        }
    }

    if (state.showBackupPasswordDialog) {
        var password by remember { mutableStateOf("") }
        var passwordVisible by remember { mutableStateOf(false) }
        val missingRequirements = remember(password) { PasswordValidator.validate(password) }
        val isExport = state.backupMode == BackupMode.EXPORT
        val canConfirm = if (isExport) missingRequirements.isEmpty() else password.isNotBlank()

        SettingsDialog(
            title = stringResource(R.string.backup_password_title),
            onDismissRequest = { viewModel.dismissBackupPasswordDialog() },
            actions = {
                TextButton(onClick = { viewModel.dismissBackupPasswordDialog() }) {
                    Text(stringResource(R.string.cancel))
                }
                TextButton(
                    enabled = canConfirm,
                    onClick = { viewModel.onBackupPasswordEntered(password) },
                ) {
                    Text(stringResource(R.string.yes))
                }
            },
        ) {
            Column(modifier = Modifier.padding(horizontal = 24.dp)) {
                Text(stringResource(R.string.backup_password_message))
                if (isExport) {
                    Spacer(modifier = Modifier.height(16.dp))
                    PasswordRequirementsList(missingRequirements)
                }
                Spacer(modifier = Modifier.height(16.dp))
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text(stringResource(R.string.label_secret)) },
                    visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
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
                    isError = isExport && password.isNotEmpty() && missingRequirements.isNotEmpty(),
                )
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back_description))
                    }
                },
            )
        },
    ) { padding ->
        val useTwoColumns = LocalConfiguration.current.screenWidthDp >= 600

        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    // No horizontal padding: the items' own 16dp inset puts their icons under the
                    // back arrow and their text under the title.
                    .padding(vertical = 16.dp),
        ) {
            if (state.showPinHint) {
                HintBanner(
                    text = stringResource(R.string.pin_hint),
                    modifier = Modifier.padding(horizontal = 16.dp),
                    onDismiss = { viewModel.dismissPinHint() },
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                )
                Spacer(modifier = Modifier.height(16.dp))
            }
            // The theme gets a section of its own only when it has more than one item.
            val hasThemeSection = viewModel.isDynamicColorAvailable
            val generalAndThemeCards: @Composable () -> Unit = {
                GeneralSettingsCard(
                    modifier = Modifier.fillMaxWidth(),
                    viewModel = viewModel,
                    state = state,
                    sortOrderLabel = sortOrderLabel,
                    themeLabel = themeLabel.takeUnless { hasThemeSection },
                    onManageTags = onManageTags,
                    onSetupNewPin = onSetupNewPin,
                    isFingerprintAvailable = viewModel.isFingerprintAvailable,
                    activity = activity,
                )
                if (hasThemeSection) {
                    Spacer(modifier = Modifier.height(16.dp))
                    ThemeSettingsCard(
                        modifier = Modifier.fillMaxWidth(),
                        viewModel = viewModel,
                        state = state,
                        themeLabel = themeLabel,
                    )
                }
            }
            SyncSettingsCard(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                viewModel = viewModel,
                state = state,
            )
            Spacer(modifier = Modifier.height(16.dp))
            if (useTwoColumns) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) { generalAndThemeCards() }
                    BackupSettingsCard(modifier = Modifier.weight(1f), viewModel = viewModel)
                }
            } else {
                generalAndThemeCards()
                Spacer(modifier = Modifier.height(16.dp))
                BackupSettingsCard(modifier = Modifier.fillMaxWidth(), viewModel = viewModel)
            }
        }
    }
}

@Composable
private fun GeneralSettingsCard(
    modifier: Modifier,
    viewModel: SettingsViewModel,
    state: SettingsScreenState,
    sortOrderLabel: String,
    // Null when the theme item lives in its own section instead.
    themeLabel: String?,
    onManageTags: () -> Unit,
    onSetupNewPin: () -> Unit,
    isFingerprintAvailable: Boolean,
    activity: FragmentActivity,
) {
    Card(
        modifier = modifier,
        colors =
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
            ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column {
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_sorting)) },
                leadingContent = { SettingsIcon(Icons.AutoMirrored.Outlined.Sort) },
                supportingContent = { Text(sortOrderLabel) },
                modifier = Modifier.clickable { viewModel.showSortDialog() },
            )
            if (themeLabel != null) {
                ThemeListItem(viewModel = viewModel, themeLabel = themeLabel)
            }
            val onPinToggle: (Boolean) -> Unit = { checked ->
                if (checked) {
                    onSetupNewPin()
                } else {
                    viewModel.showDisablePinDialog()
                }
            }
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_pin)) },
                leadingContent = { SettingsIcon(Icons.Outlined.Lock) },
                trailingContent = {
                    Switch(
                        checked = state.isPinEnabled,
                        onCheckedChange = onPinToggle,
                    )
                },
                modifier = Modifier.clickable { onPinToggle(!state.isPinEnabled) },
            )
            if (state.isPinEnabled && isFingerprintAvailable) {
                val enableTitle = stringResource(R.string.fingerprint_enable_title)
                val enableMessage = stringResource(R.string.fingerprint_enable_message)
                val skipText = stringResource(R.string.skip)
                val onFingerprintToggle: (Boolean) -> Unit = { checked ->
                    if (checked) {
                        BiometricAuthenticator.authenticate(
                            activity = activity,
                            title = enableTitle,
                            subtitle = enableMessage,
                            negativeButtonText = skipText,
                            onSuccess = { viewModel.setFingerprintEnabled(true) },
                            onError = {},
                            onFailed = {},
                        )
                    } else {
                        viewModel.setFingerprintEnabled(false)
                    }
                }
                ListItem(
                    headlineContent = { Text(stringResource(R.string.settings_fingerprint)) },
                    leadingContent = { SettingsIcon(Icons.Outlined.Fingerprint) },
                    trailingContent = {
                        Switch(
                            checked = state.isFingerprintEnabled,
                            onCheckedChange = onFingerprintToggle,
                        )
                    },
                    modifier = Modifier.clickable { onFingerprintToggle(!state.isFingerprintEnabled) },
                )
            }
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_manage_tags)) },
                leadingContent = { SettingsIcon(Icons.AutoMirrored.Outlined.Label) },
                modifier = Modifier.clickable { onManageTags() },
            )

            // Autofill Service
            val isAutofillEnabled =
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                    val autofillManager = activity.getSystemService(android.view.autofill.AutofillManager::class.java)
                    autofillManager?.isAutofillSupported == true && autofillManager.hasEnabledAutofillServices()
                } else {
                    false
                }

            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_autofill)) },
                leadingContent = { SettingsIcon(Icons.AutoMirrored.Outlined.Login) },
                trailingContent = {
                    Switch(
                        checked = isAutofillEnabled,
                        onCheckedChange = null, // Click is handled by the ListItem
                    )
                },
                modifier =
                    Modifier.clickable {
                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                            val intent =
                                android.content.Intent(android.provider.Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE).apply {
                                    data = android.net.Uri.parse("package:${activity.packageName}")
                                }
                            runCatching { activity.startActivity(intent) }.onFailure {
                                // Fallback to general autofill settings if ACTION_REQUEST_SET_AUTOFILL_SERVICE is not supported
                                val fallbackIntent = android.content.Intent(android.provider.Settings.ACTION_SETTINGS)
                                activity.startActivity(fallbackIntent)
                            }
                        }
                    },
            )
        }
    }
}

@Composable
private fun ThemeSettingsCard(
    modifier: Modifier,
    viewModel: SettingsViewModel,
    state: SettingsScreenState,
    themeLabel: String,
) {
    Card(
        modifier = modifier,
        colors =
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
            ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column {
            ThemeListItem(viewModel = viewModel, themeLabel = themeLabel)
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_dynamic_color)) },
                leadingContent = { SettingsIcon(Icons.Outlined.AutoAwesome) },
                trailingContent = {
                    Switch(
                        checked = state.isDynamicColorEnabled,
                        onCheckedChange = viewModel::setDynamicColor,
                    )
                },
                modifier = Modifier.clickable { viewModel.setDynamicColor(!state.isDynamicColorEnabled) },
            )
        }
    }
}

@Composable
private fun ThemeListItem(
    viewModel: SettingsViewModel,
    themeLabel: String,
) {
    ListItem(
        headlineContent = { Text(stringResource(R.string.settings_theme)) },
        leadingContent = { SettingsIcon(Icons.Outlined.Palette) },
        supportingContent = { Text(themeLabel) },
        modifier = Modifier.clickable { viewModel.showThemeDialog() },
    )
}

@Composable
private fun SyncSettingsCard(
    modifier: Modifier,
    viewModel: SettingsViewModel,
    state: SettingsScreenState,
) {
    val isSyncEnabled = state.syncProvider != SyncProvider.NONE
    val providerLabel =
        when (state.syncProvider) {
            SyncProvider.NONE -> stringResource(R.string.sync_provider_none)
            SyncProvider.GOOGLE_DRIVE -> stringResource(R.string.sync_provider_google_drive)
            SyncProvider.YANDEX_DISK -> stringResource(R.string.sync_provider_yandex_disk)
        }
    val containerColor =
        if (isSyncEnabled) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.tertiaryContainer
        }
    val contentColor =
        if (isSyncEnabled) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onTertiaryContainer
        }

    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = containerColor),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 90.dp)
                    .clickable { viewModel.showSyncProviderDialog() }
                    .padding(start = 24.dp, end = 8.dp),
        ) {
            Column(modifier = Modifier.weight(1f).padding(vertical = 16.dp)) {
                Text(
                    text =
                        if (isSyncEnabled) {
                            state.syncAccountEmail?.takeIf { it.isNotBlank() } ?: providerLabel
                        } else {
                            stringResource(R.string.settings_cloud_sync)
                        },
                    style = MaterialTheme.typography.headlineSmall,
                    color = contentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (isSyncEnabled) {
                    val lastSyncedLabel =
                        state.lastSyncedAt?.let {
                            stringResource(
                                R.string.settings_drive_sync_last_synced,
                                SimpleDateFormat("d MMM yyyy, HH:mm", Locale.getDefault()).format(Date(it)),
                            )
                        } ?: stringResource(R.string.settings_drive_sync_never)
                    Text(
                        text = lastSyncedLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = contentColor.copy(alpha = 0.75f),
                    )
                } else {
                    Text(text = providerLabel, color = contentColor)
                }
            }
            Box(modifier = Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = if (isSyncEnabled) Icons.Outlined.Cloud else Icons.Outlined.CloudOff,
                    contentDescription = null,
                    tint = contentColor,
                )
            }
        }
        state.syncProblem?.takeIf { isSyncEnabled }?.let { problem ->
            SyncProblemRow(problem = problem, onClick = { viewModel.onSyncProblemClick() })
        }
    }
}

@Composable
private fun SyncProblemRow(
    problem: SyncProblem,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .background(MaterialTheme.colorScheme.errorContainer)
                .padding(horizontal = 24.dp, vertical = 12.dp),
    ) {
        Icon(
            imageVector = Icons.Outlined.ErrorOutline,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onErrorContainer,
        )
        Spacer(modifier = Modifier.width(16.dp))
        Text(
            text =
                stringResource(
                    when (problem) {
                        SyncProblem.INVALID_PASSPHRASE -> R.string.sync_problem_invalid_passphrase
                        SyncProblem.PASSPHRASE_UNAVAILABLE -> R.string.sync_problem_passphrase_unavailable
                        SyncProblem.AUTH_REQUIRED -> R.string.sync_problem_auth_required
                    },
                ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onErrorContainer,
        )
    }
}

@Composable
private fun BackupSettingsCard(
    modifier: Modifier,
    viewModel: SettingsViewModel,
) {
    Card(
        modifier = modifier,
        colors =
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
            ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column {
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_export)) },
                leadingContent = { SettingsIcon(Icons.Outlined.Upload) },
                modifier = Modifier.clickable { viewModel.onExportClick() },
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_import)) },
                leadingContent = { SettingsIcon(Icons.Outlined.Download) },
                modifier = Modifier.clickable { viewModel.onImportClick() },
            )
            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_about)) },
                leadingContent = { SettingsIcon(Icons.Outlined.Info) },
                modifier = Modifier.clickable { viewModel.showAboutDialog() },
            )
        }
    }
}

/** Leading icon of a settings item; decorative, since the item's text already says what it is. */
@Composable
private fun SettingsIcon(imageVector: ImageVector) {
    Icon(imageVector = imageVector, contentDescription = null)
}

@Composable
private fun PasswordRequirementsList(missingRequirements: List<PasswordValidator.PasswordRequirement>) {
    RequirementItem(
        label = stringResource(R.string.password_requirement_min_length),
        isMet = PasswordValidator.PasswordRequirement.MIN_LENGTH !in missingRequirements,
    )
    RequirementItem(
        label = stringResource(R.string.password_requirement_letters_digits),
        isMet = PasswordValidator.PasswordRequirement.LETTERS_AND_DIGITS !in missingRequirements,
    )
    RequirementItem(
        label = stringResource(R.string.password_requirement_symbol),
        isMet = PasswordValidator.PasswordRequirement.HAS_SYMBOL !in missingRequirements,
    )
}

@Composable
private fun RequirementItem(
    label: String,
    isMet: Boolean,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(vertical = 2.dp),
    ) {
        Icon(
            imageVector = if (isMet) Icons.Default.Check else Icons.Default.Close,
            contentDescription = null,
            tint = if (isMet) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error.copy(alpha = 0.6f),
            modifier = Modifier.size(16.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = if (isMet) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SettingsDialogSurface(content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.width(280.dp).heightIn(max = 560.dp),
        shape = AlertDialogDefaults.shape,
        color = AlertDialogDefaults.containerColor,
        tonalElevation = AlertDialogDefaults.TonalElevation,
        content = content,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsDialog(
    title: String,
    onDismissRequest: () -> Unit,
    actions: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    BasicAlertDialog(onDismissRequest = onDismissRequest) {
        SettingsDialogSurface {
            Column(modifier = Modifier.padding(top = 24.dp, bottom = 8.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.padding(horizontal = 24.dp),
                )
                Spacer(modifier = Modifier.height(16.dp))
                Box(modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurfaceVariant) {
                        ProvideTextStyle(MaterialTheme.typography.bodyMedium) { content() }
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    horizontalArrangement = Arrangement.End,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                ) {
                    actions()
                }
            }
        }
    }
}

@Composable
private fun AboutDialogAction(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 24.dp, vertical = 12.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.width(16.dp))
        Text(text = label, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun SettingsOptionRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 8.dp, vertical = 2.dp),
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Text(text = label, modifier = Modifier.padding(start = 8.dp))
    }
}
