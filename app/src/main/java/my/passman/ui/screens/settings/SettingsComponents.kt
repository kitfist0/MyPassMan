package my.passman.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import my.passman.R
import my.passman.data.settings.SyncProblem
import my.passman.data.settings.SyncProvider
import my.passman.ui.components.DialogWidthProperties
import my.passman.ui.components.dialogWidth
import my.passman.util.DateFormats
import my.passman.util.PasswordValidator

// Building blocks shared by Settings and its sync page.

@Composable
internal fun syncProviderLabel(provider: SyncProvider): String =
    stringResource(
        when (provider) {
            SyncProvider.NONE -> R.string.sync_provider_none
            SyncProvider.GOOGLE_DRIVE -> R.string.sync_provider_google_drive
            SyncProvider.YANDEX_DISK -> R.string.sync_provider_yandex_disk
        },
    )

/**
 * Cloud sync at a glance: the linked account and when it last synced, or that sync is off, plus
 * the problem stuck sync has, if any.
 */
@Composable
internal fun SyncSummaryCard(
    syncProvider: SyncProvider,
    accountEmail: String?,
    lastSyncedAt: Long?,
    problem: SyncProblem?,
    onClick: () -> Unit,
    onProblemClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isSyncEnabled = syncProvider != SyncProvider.NONE
    val providerLabel = syncProviderLabel(syncProvider)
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
                    .clickable(onClick = onClick)
                    .padding(start = 24.dp, end = 8.dp),
        ) {
            Column(modifier = Modifier.weight(1f).padding(vertical = 16.dp)) {
                Text(
                    text =
                        if (isSyncEnabled) {
                            accountEmail?.takeIf { it.isNotBlank() } ?: providerLabel
                        } else {
                            stringResource(R.string.settings_cloud_sync)
                        },
                    style = MaterialTheme.typography.headlineSmall,
                    color = contentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (isSyncEnabled) {
                    Text(
                        text = lastSyncedLabel(lastSyncedAt),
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
        problem?.takeIf { isSyncEnabled }?.let {
            SyncProblemRow(problem = it, onClick = onProblemClick)
        }
    }
}

/** "Last synced: <when>", or that this device never synced. */
@Composable
internal fun lastSyncedLabel(lastSyncedAt: Long?): String =
    lastSyncedAt?.let {
        stringResource(
            R.string.settings_drive_sync_last_synced,
            DateFormats.dateTime(it),
        )
    } ?: stringResource(R.string.settings_drive_sync_never)

/** The problem stuck sync has; tapping it starts the fix. */
@Composable
internal fun SyncProblemRow(
    problem: SyncProblem,
    onClick: () -> Unit,
    horizontalPadding: Dp = 24.dp,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .background(MaterialTheme.colorScheme.errorContainer)
                .padding(horizontal = horizontalPadding, vertical = 12.dp),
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
                        SyncProblem.APP_UPDATE_REQUIRED -> R.string.sync_problem_app_update_required
                    },
                ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onErrorContainer,
        )
    }
}

/** Leading icon of a settings item; decorative, since the item's text already says what it is. */
@Composable
internal fun SettingsIcon(imageVector: ImageVector) {
    Icon(imageVector = imageVector, contentDescription = null)
}

/** One row of a settings [my.passman.ui.components.GroupCard]: what it sets, its current [value], and a switch if it has one. */
@Composable
internal fun SettingsItem(
    title: String,
    icon: ImageVector,
    onClick: () -> Unit,
    value: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    ListItem(
        headlineContent = { Text(title) },
        leadingContent = { SettingsIcon(icon) },
        supportingContent = value?.let { { Text(it) } },
        trailingContent = trailing,
        // The card's tone shows through, as behind a record's fields.
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(onClick = onClick),
    )
}

@Composable
internal fun PasswordRequirementsList(missingRequirements: List<PasswordValidator.PasswordRequirement>) {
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
internal fun SettingsDialogSurface(content: @Composable () -> Unit) {
    Surface(
        // The width comes from the dialog: see dialogWidth.
        modifier = Modifier.heightIn(max = 560.dp),
        shape = AlertDialogDefaults.shape,
        color = AlertDialogDefaults.containerColor,
        tonalElevation = AlertDialogDefaults.TonalElevation,
        content = content,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsDialog(
    title: String,
    onDismissRequest: () -> Unit,
    actions: @Composable () -> Unit,
    compact: Boolean = false,
    content: @Composable () -> Unit,
) {
    BasicAlertDialog(
        onDismissRequest = onDismissRequest,
        modifier = Modifier.dialogWidth(compact),
        properties = DialogWidthProperties,
    ) {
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
internal fun SettingsOptionRow(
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
