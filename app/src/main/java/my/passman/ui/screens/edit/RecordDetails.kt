package my.passman.ui.screens.edit

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import my.passman.R
import my.passman.data.FieldKind
import my.passman.data.FieldSpec
import my.passman.data.Record
import my.passman.data.RecordField
import my.passman.data.RecordType
import my.passman.ui.components.RecordBoundsTransform
import my.passman.ui.components.TagChip
import my.passman.ui.records.RecordIcon
import my.passman.ui.records.RecordTypeUi
import my.passman.util.ClipboardUtils
import my.passman.util.DateFormats

/**
 * An existing record as it is read: its name, the fields it has values for, each to reveal and
 * copy, then its comment and tag. Editing is a separate mode.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun RecordDetails(
    state: EditRecordScreenState,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    onToggleVisibility: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val recordId = state.recordId
    val filled = state.type.fields.filter { state.field(it.key).isNotEmpty() }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            RecordIcon(
                Record(
                    id = recordId ?: 0,
                    uuid = "",
                    created = 0,
                    modified = 0,
                    type = state.type,
                    name = state.name,
                    fields = state.fields,
                ),
                modifier =
                    with(sharedTransitionScope) {
                        Modifier.sharedElement(
                            rememberSharedContentState(key = "icon-$recordId"),
                            animatedVisibilityScope = animatedVisibilityScope,
                            boundsTransform = RecordBoundsTransform,
                        )
                    },
            )
            with(sharedTransitionScope) {
                Text(
                    text = state.name,
                    style = MaterialTheme.typography.headlineSmall,
                    modifier =
                        Modifier.weight(1f).sharedElement(
                            rememberSharedContentState(key = "name-$recordId"),
                            animatedVisibilityScope = animatedVisibilityScope,
                            boundsTransform = RecordBoundsTransform,
                        ),
                )
            }
            state.allTags.find { it.uuid == state.selectedTagUuid }?.let { TagChip(it) }
        }

        if (filled.isNotEmpty()) {
            DetailsCard {
                filled.forEachIndexed { index, spec ->
                    if (index > 0) HorizontalDivider()
                    FieldRow(
                        type = state.type,
                        spec = spec,
                        value = state.field(spec.key),
                        revealed = spec.key in state.revealedFields,
                        onToggleVisibility = { onToggleVisibility(spec.key) },
                    )
                }
            }
        }

        if (state.comment.isNotBlank()) {
            DetailsCard {
                LabeledText(label = stringResource(R.string.label_comment)) {
                    Text(state.comment, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }

        Column(modifier = Modifier.padding(horizontal = 16.dp)) {
            state.created?.let { DateLine(stringResource(R.string.created_format, DateFormats.dateTime(it))) }
            state.modified?.let { DateLine(stringResource(R.string.modified_format, DateFormats.dateTime(it))) }
        }
    }
}

@Composable
private fun DateLine(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun DetailsCard(content: @Composable () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column { content() }
    }
}

@Composable
private fun LabeledText(
    label: String,
    modifier: Modifier = Modifier,
    actions: @Composable () -> Unit = {},
    value: @Composable () -> Unit,
) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            value()
        }
        actions()
    }
}

@Composable
private fun FieldRow(
    type: RecordType,
    spec: FieldSpec,
    value: String,
    revealed: Boolean,
    onToggleVisibility: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val kind = spec.kind
    val label = stringResource(RecordTypeUi.fieldLabel(type, spec.key))
    val copiedToast = fieldCopiedToast(spec.key, label)
    val hidden = kind.concealed && !revealed
    LabeledText(
        label = label,
        modifier = modifier,
        actions = {
            if (kind == FieldKind.URL) {
                IconButton(onClick = { runCatching { uriHandler.openUri(value.withScheme()) } }) {
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = stringResource(R.string.open_website))
                }
            }
            if (kind.concealed) {
                IconButton(onClick = onToggleVisibility) {
                    Icon(
                        if (revealed) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                        contentDescription = stringResource(if (revealed) R.string.hide_secret else R.string.show_secret),
                    )
                }
            }
            IconButton(
                onClick = {
                    ClipboardUtils.copyToClipboard(
                        context = context,
                        // A day is copied as it reads, not as it is kept.
                        text = if (kind == FieldKind.DATE) DateFormats.day(value) else value,
                        label = label.lowercase(),
                        // Not only secrets: an IBAN or a document number is private too.
                        isSensitive = true,
                        toastMessage = copiedToast,
                    )
                },
            ) {
                Icon(Icons.Default.ContentCopy, contentDescription = stringResource(R.string.copy_field, label))
            }
        },
    ) {
        Text(
            text = if (hidden) masked(kind, value) else shown(kind, value),
            style = MaterialTheme.typography.bodyLarge,
            fontFamily = if (kind.concealed && !kind.multiline) FontFamily.Monospace else null,
        )
    }
}

/** What a copy of the field says it copied. */
@Composable
internal fun fieldCopiedToast(
    key: String,
    label: String,
): String =
    when (key) {
        RecordField.USERNAME -> stringResource(R.string.login_copied_toast)
        RecordField.PASSWORD -> stringResource(R.string.password_copied_toast)
        else -> stringResource(R.string.field_copied, label)
    }

/** A hidden value: dots of a fixed length, so they don't tell its length; a card by its last digits. */
private fun masked(
    kind: FieldKind,
    value: String,
): String =
    if (kind == FieldKind.CARD_NUMBER) {
        "•••• " + value.takeLast(VISIBLE_DIGITS)
    } else {
        "•".repeat(MASK_LENGTH)
    }

private fun shown(
    kind: FieldKind,
    value: String,
): String =
    when (kind) {
        FieldKind.CARD_NUMBER, FieldKind.IBAN -> value.chunked(GROUP).joinToString(" ")
        FieldKind.DATE -> DateFormats.day(value)
        else -> value
    }

/** "example.com" opens as https; a site given with its scheme keeps it. */
private fun String.withScheme(): String = if (contains("://")) this else "https://$this"

private const val MASK_LENGTH = 10
private const val VISIBLE_DIGITS = 4
private const val GROUP = 4
