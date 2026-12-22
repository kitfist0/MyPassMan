package my.passman.ui.screens.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Copyright
import androidx.compose.material.icons.outlined.Policy
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import my.passman.R
import my.passman.ui.components.GroupCard

/** What the app is and who makes it, with its policy, license and code a tap away. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(onBack: () -> Unit) {
    BackHandler { onBack() }
    val uriHandler = LocalUriHandler.current

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_about)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back_description))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            AppCard(modifier = Modifier.fillMaxWidth())
            GroupCard {
                SettingsItem(
                    title = stringResource(R.string.settings_privacy_policy),
                    icon = Icons.Outlined.Policy,
                    onClick = { uriHandler.openUri(PRIVACY_POLICY_URL) },
                )
                HorizontalDivider()
                SettingsItem(
                    title = stringResource(R.string.about_copyright),
                    icon = Icons.Outlined.Copyright,
                    onClick = { uriHandler.openUri(LICENSE_URL) },
                )
                HorizontalDivider()
                SettingsItem(
                    title = stringResource(R.string.about_source_code),
                    icon = Icons.Outlined.Code,
                    onClick = { uriHandler.openUri(SOURCE_CODE_URL) },
                )
            }
        }
    }
}

/** The app's name, maker and version, in the colors of Settings' sync card while sync is off. */
@Composable
private fun AppCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val versionName =
        remember {
            runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()
        }
    val contentColor = MaterialTheme.colorScheme.onTertiaryContainer
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 90.dp)
                    .padding(start = 24.dp, end = 16.dp),
        ) {
            Column(modifier = Modifier.weight(1f).padding(vertical = 16.dp)) {
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall, color = contentColor)
                Text(DEVELOPER, color = contentColor)
                versionName?.let {
                    Text(
                        text = stringResource(R.string.about_version, it),
                        style = MaterialTheme.typography.bodySmall,
                        color = contentColor.copy(alpha = 0.75f),
                    )
                }
            }
            Image(
                painter = painterResource(R.mipmap.ic_midnight),
                contentDescription = null,
                modifier = Modifier.size(56.dp).clip(MaterialTheme.shapes.medium),
            )
        }
    }
}

private const val DEVELOPER = "MidnightDev, 2026"
private const val PRIVACY_POLICY_URL = "https://github.com/kitfist0/MyPassMan/blob/main/PRIVACY_POLICY.md"
private const val LICENSE_URL = "https://github.com/kitfist0/MyPassMan/blob/main/LICENSE"
private const val SOURCE_CODE_URL = "https://github.com/kitfist0/MyPassMan"
