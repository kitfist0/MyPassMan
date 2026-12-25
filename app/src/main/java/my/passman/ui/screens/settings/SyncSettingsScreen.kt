package my.passman.ui.screens.settings

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import my.passman.R
import my.passman.data.settings.SyncProvider
import my.passman.ui.components.GroupCard
import my.passman.ui.components.HintBanner
import my.passman.ui.components.readableContentWidth
import my.passman.ui.screens.pin.PinMode
import my.passman.ui.screens.pin.PinScreen
import my.passman.ui.screens.pin.PinViewModel
import java.util.UUID

/** The cloud sync page: the provider and account, syncing, the passphrase and the cloud backup. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SyncSettingsScreen(
    viewModel: SyncSettingsViewModel,
    onBack: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    BackHandler { onBack() }

    // The passphrase must not stay on screen behind the recents preview or the lock screen.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { viewModel.hidePassphrase() }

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
                is SyncSettingsViewModel.SyncSettingsEvent.RequestDriveConsent ->
                    driveConsentLauncher.launch(
                        IntentSenderRequest.Builder(event.pendingIntent.intentSender).build(),
                    )

                is SyncSettingsViewModel.SyncSettingsEvent.RequestYandexLogin ->
                    yandexLoginLauncher.launch(event.intent)
            }
        }
    }

    if (state.showSyncPassphraseDialog) {
        val mode = state.syncPassphraseMode
        var passphrase by remember(mode) { mutableStateOf("") }
        var passphraseVisible by remember { mutableStateOf(false) }
        val check = remember(passphrase, mode) { viewModel.checkSyncPassphrase(passphrase) }
        val missingRequirements = check.missingRequirements

        SettingsDialog(
            title =
                stringResource(
                    when (mode) {
                        SyncPassphraseMode.NEW -> R.string.sync_passphrase_title
                        SyncPassphraseMode.EXISTING -> R.string.sync_passphrase_existing_title
                        SyncPassphraseMode.REPLACE -> R.string.sync_passphrase_replace_title
                        SyncPassphraseMode.CHANGE -> R.string.sync_passphrase_change_title
                    },
                ),
            onDismissRequest = { viewModel.dismissSyncPassphraseDialog() },
            actions = {
                TextButton(onClick = { viewModel.dismissSyncPassphraseDialog() }) {
                    Text(stringResource(R.string.cancel))
                }
                TextButton(
                    enabled = check.isAcceptable,
                    onClick = { viewModel.enableSync(passphrase) },
                    colors =
                        if (mode == SyncPassphraseMode.REPLACE || mode == SyncPassphraseMode.CHANGE) {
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
                                SyncPassphraseMode.CHANGE -> R.string.sync_passphrase_change_confirm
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
                            SyncPassphraseMode.CHANGE -> R.string.sync_passphrase_change_message
                        },
                    ),
                )
                if (missingRequirements != null) {
                    Spacer(modifier = Modifier.height(16.dp))
                    PasswordRequirementsList(missingRequirements)
                }
                Spacer(modifier = Modifier.height(16.dp))
                OutlinedTextField(
                    value = passphrase,
                    onValueChange = { passphrase = it },
                    label = { Text(stringResource(R.string.label_secret)) },
                    visualTransformation = if (passphraseVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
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
                            (passphrase.isNotEmpty() && !missingRequirements.isNullOrEmpty()),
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

    state.revealedPassphrase?.let { passphrase ->
        SettingsDialog(
            title = stringResource(R.string.show_passphrase_title),
            onDismissRequest = { viewModel.hidePassphrase() },
            actions = {
                TextButton(onClick = { viewModel.hidePassphrase() }) {
                    Text(stringResource(R.string.close))
                }
            },
        ) {
            Column(modifier = Modifier.padding(horizontal = 24.dp)) {
                Text(stringResource(R.string.show_passphrase_text))
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = passphrase,
                    style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }

    if (state.showDisableSyncDialog) {
        SettingsDialog(
            title = stringResource(R.string.disable_sync_title),
            onDismissRequest = { viewModel.dismissDisableSyncDialog() },
            actions = {
                TextButton(onClick = { viewModel.dismissDisableSyncDialog() }) {
                    Text(stringResource(R.string.cancel))
                }
                TextButton(onClick = { viewModel.confirmDisableSync() }) {
                    Text(stringResource(R.string.disable))
                }
            },
        ) {
            Text(
                text = stringResource(R.string.disable_sync_text),
                modifier = Modifier.padding(horizontal = 24.dp),
            )
        }
    }

    if (state.showDeleteBackupDialog) {
        SettingsDialog(
            title = stringResource(R.string.delete_backup_title),
            onDismissRequest = { viewModel.dismissDeleteBackupDialog() },
            actions = {
                TextButton(onClick = { viewModel.dismissDeleteBackupDialog() }) {
                    Text(stringResource(R.string.cancel))
                }
                TextButton(
                    onClick = { viewModel.confirmDeleteBackup() },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) {
                    Text(stringResource(R.string.delete))
                }
            },
        ) {
            Text(
                text = stringResource(R.string.delete_backup_text),
                modifier = Modifier.padding(horizontal = 24.dp),
            )
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(stringResource(R.string.settings_cloud_sync)) },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back_description))
                        }
                    },
                )
            },
            bottomBar = {
                if (state.syncProvider == SyncProvider.NONE) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp),
                    ) {
                        Button(
                            onClick = { viewModel.connectSelectedProvider() },
                            enabled = !state.isWorking && !state.isConnecting,
                            modifier = Modifier.width(240.dp).height(56.dp),
                        ) {
                            if (state.isConnecting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(24.dp),
                                    strokeWidth = 2.dp,
                                    color = LocalContentColor.current,
                                )
                            } else {
                                Text(
                                    text = stringResource(R.string.sync_settings_connect),
                                    style = MaterialTheme.typography.titleMedium,
                                )
                            }
                        }
                    }
                }
            },
        ) { padding ->
            Column(modifier = Modifier.fillMaxSize().padding(padding)) {
                // Fixed height either way, so the page does not jump when work starts or ends.
                Box(modifier = Modifier.fillMaxWidth().height(4.dp)) {
                    if (state.isWorking || state.isConnecting) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                Column(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            // No horizontal padding, as in Settings: the items' own 16dp inset, and the
                            // text's, puts them under the back arrow.
                            .padding(vertical = 12.dp),
                ) {
                    Column(modifier = Modifier.readableContentWidth()) {
                        if (state.syncProvider == SyncProvider.NONE) {
                            SyncOffContent(
                                selectedProvider = state.selectedProvider,
                                enabled = !state.isWorking && !state.isConnecting,
                                onSelect = viewModel::selectProvider,
                            )
                        } else {
                            state.syncProblem?.let { problem ->
                                Card(
                                    modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth(),
                                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                                ) {
                                    SyncProblemRow(
                                        problem = problem,
                                        onClick = { viewModel.onSyncProblemClick() },
                                        horizontalPadding = 16.dp,
                                    )
                                }
                                Spacer(modifier = Modifier.height(16.dp))
                            }
                            SyncActionsCard(state = state, viewModel = viewModel)
                        }
                    }
                }
            }
        }
        if (state.isVerifyingToRevealPassphrase) {
            // A new session each time, or a PIN screen that already succeeded would pass at once.
            val sessionKey = remember { UUID.randomUUID().toString() }
            val pinViewModel: PinViewModel =
                hiltViewModel(
                    key = "pin-verify-$sessionKey",
                    creationCallback = { factory: PinViewModel.Factory -> factory.create(PinMode.VERIFY) },
                )
            PinScreen(
                viewModel = pinViewModel,
                onBack = { viewModel.cancelRevealPassphrase() },
                onSuccess = { viewModel.onRevealPassphraseVerified() },
            )
        }
    }
}

/** Sync is off: the providers to pick one from; the Connect button below links it. */
@Composable
private fun SyncOffContent(
    selectedProvider: SyncProvider,
    enabled: Boolean,
    onSelect: (SyncProvider) -> Unit,
) {
    // In a hint's usual colors: it says what sync is, with nothing to watch out for.
    HintBanner(
        text = stringResource(R.string.sync_settings_off_message),
        modifier = Modifier.padding(horizontal = 16.dp),
        icon = null,
    )
    Spacer(modifier = Modifier.height(16.dp))
    GroupCard(modifier = Modifier.padding(horizontal = 16.dp)) {
        listOf(SyncProvider.GOOGLE_DRIVE, SyncProvider.YANDEX_DISK).forEachIndexed { index, provider ->
            val selected = provider == selectedProvider
            if (index > 0) HorizontalDivider()
            ListItem(
                headlineContent = { Text(syncProviderLabel(provider)) },
                leadingContent = {
                    Image(
                        painter = painterResource(providerLogo(provider)),
                        contentDescription = null,
                        modifier = Modifier.size(32.dp),
                    )
                },
                trailingContent = {
                    if (selected) {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                },
                // The card's tone shows through, as in Settings.
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier =
                    Modifier.selectable(
                        selected = selected,
                        enabled = enabled,
                        role = Role.RadioButton,
                        onClick = { onSelect(provider) },
                    ),
            )
        }
    }
    Spacer(modifier = Modifier.height(8.dp))
    Text(
        text = stringResource(R.string.sync_settings_one_provider),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp),
    )
    Spacer(modifier = Modifier.height(16.dp))
    // Looks like Settings' PIN hint, but stays: it is a fact about Google Drive, not advice to act on.
    HintBanner(
        text = stringResource(R.string.sync_provider_google_drive_closed_testing),
        modifier = Modifier.padding(horizontal = 16.dp),
        containerColor = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
    )
}

private fun providerLogo(provider: SyncProvider): Int =
    when (provider) {
        SyncProvider.YANDEX_DISK -> R.drawable.ic_provider_yandex_disk
        SyncProvider.GOOGLE_DRIVE, SyncProvider.NONE -> R.drawable.ic_provider_google_drive
    }

@Composable
private fun SyncActionsCard(
    state: SyncSettingsScreenState,
    viewModel: SyncSettingsViewModel,
) {
    val enabled = !state.isWorking
    // In groups as Settings has them: what sync is and does, then what ends it.
    Column(
        modifier = Modifier.padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        GroupCard {
            SyncActionItem(
                title = stringResource(R.string.sync_settings_provider),
                icon = Icons.Outlined.Cloud,
                value =
                    listOfNotNull(syncProviderLabel(state.syncProvider), state.syncAccountEmail?.takeIf { it.isNotBlank() })
                        .joinToString(" · "),
                // Not clickable: to move to another cloud, the user turns sync off and picks again.
                onClick = null,
            )
            HorizontalDivider()
            SyncActionItem(
                title = stringResource(R.string.settings_drive_sync_now),
                icon = Icons.Outlined.Sync,
                value = lastSyncedLabel(state.lastSyncedAt),
                enabled = enabled,
                onClick = { viewModel.syncNow() },
            )
            if (state.canRevealPassphrase) {
                HorizontalDivider()
                SyncActionItem(
                    title = stringResource(R.string.sync_settings_show_passphrase),
                    icon = Icons.Outlined.Visibility,
                    enabled = enabled,
                    onClick = { viewModel.onRevealPassphraseClick() },
                )
            }
            HorizontalDivider()
            SyncActionItem(
                title = stringResource(R.string.sync_settings_change_passphrase),
                icon = Icons.Outlined.Key,
                enabled = enabled,
                onClick = { viewModel.showChangePassphraseDialog() },
            )
        }
        GroupCard {
            SyncActionItem(
                title = stringResource(R.string.sync_settings_disable),
                icon = Icons.Outlined.CloudOff,
                enabled = enabled,
                onClick = { viewModel.showDisableSyncDialog() },
            )
            HorizontalDivider()
            SyncActionItem(
                title = stringResource(R.string.sync_settings_delete_backup),
                icon = Icons.Outlined.DeleteForever,
                enabled = enabled,
                destructive = true,
                onClick = { viewModel.showDeleteBackupDialog() },
            )
        }
    }
}

/**
 * A row of a sync [GroupCard], as Settings' rows look; unlike them it can be shown but not tapped,
 * while sync is busy or when it only says how things are.
 */
@Composable
private fun SyncActionItem(
    title: String,
    icon: ImageVector,
    onClick: (() -> Unit)?,
    value: String? = null,
    enabled: Boolean = true,
    destructive: Boolean = false,
) {
    ListItem(
        headlineContent = { Text(title) },
        leadingContent = { SettingsIcon(icon) },
        supportingContent = value?.let { { Text(it) } },
        // The card's tone shows through, as in Settings.
        colors =
            if (destructive) {
                ListItemDefaults.colors(
                    containerColor = Color.Transparent,
                    headlineColor = MaterialTheme.colorScheme.error,
                    leadingIconColor = MaterialTheme.colorScheme.error,
                )
            } else {
                ListItemDefaults.colors(containerColor = Color.Transparent)
            },
        modifier = if (onClick != null) Modifier.clickable(enabled = enabled, onClick = onClick) else Modifier,
    )
}
