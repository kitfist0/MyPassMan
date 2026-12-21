package my.passman.ui.screens.edit

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import my.passman.R
import my.passman.data.FLAG_ON
import my.passman.data.FieldKind
import my.passman.data.FieldSpec
import my.passman.data.IsoDate
import my.passman.data.RecordType
import my.passman.data.WifiSecurity
import my.passman.data.isComplete
import my.passman.data.normalize
import my.passman.ui.components.DialogWidthProperties
import my.passman.ui.components.RecordBoundsTransform
import my.passman.ui.components.TagColorDot
import my.passman.ui.components.dialogWidth
import my.passman.ui.records.RecordTypeUi
import my.passman.util.ClipboardUtils
import my.passman.util.DateFormats

@OptIn(ExperimentalMaterial3Api::class, ExperimentalSharedTransitionApi::class)
@Composable
fun EditRecordScreen(
    viewModel: EditRecordViewModel,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    onDelete: () -> Unit,
    onCancel: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val recordId = state.recordId
    val isNewRecord = recordId == null

    LaunchedEffect(Unit) {
        viewModel.exitEvent.receive()
        onCancel()
    }

    BackHandler(enabled = !state.isLoading) {
        viewModel.onBackPressed()
    }

    if (state.showExitDialog) {
        AlertDialog(
            onDismissRequest = { viewModel.dismissExitDialog() },
            properties = DialogWidthProperties,
            modifier = Modifier.dialogWidth(),
            title = { Text(stringResource(R.string.save_changes_title)) },
            text = { Text(stringResource(R.string.save_changes_text)) },
            confirmButton = {
                TextButton(onClick = { viewModel.save() }) {
                    Text(stringResource(R.string.yes))
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.discardChanges() }) {
                    Text(stringResource(R.string.no))
                }
            },
        )
    }

    if (state.showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { viewModel.dismissDeleteDialog() },
            properties = DialogWidthProperties,
            modifier = Modifier.dialogWidth(),
            title = { Text(stringResource(R.string.delete_record_title)) },
            text = { Text(stringResource(R.string.delete_record_text)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.dismissDeleteDialog()
                        viewModel.delete()
                        onDelete()
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) {
                    Text(stringResource(R.string.delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissDeleteDialog() }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(stringResource(if (isNewRecord) RecordTypeUi.newTitle(state.type) else RecordTypeUi.label(state.type)))
                },
                navigationIcon = {
                    IconButton(onClick = { viewModel.onBackPressed() }) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back_description),
                        )
                    }
                },
                actions = {
                    if (recordId != null) {
                        IconButton(onClick = { viewModel.showDeleteDialog() }) {
                            Icon(
                                Icons.Default.Delete,
                                contentDescription = stringResource(R.string.delete_description),
                            )
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            AnimatedVisibility(
                visible = !state.isLoading && !state.isEditing,
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                ExtendedFloatingActionButton(
                    onClick = { viewModel.startEditing() },
                    icon = { Icon(Icons.Default.Edit, contentDescription = null) },
                    text = { Text(stringResource(R.string.edit)) },
                )
            }
            AnimatedVisibility(
                visible = state.isEditing && state.canSave,
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                ExtendedFloatingActionButton(
                    modifier = Modifier.imePadding(),
                    onClick = { viewModel.save() },
                    icon = { Icon(Icons.Default.Check, contentDescription = null) },
                    text = { Text(stringResource(R.string.save)) },
                )
            }
        },
        floatingActionButtonPosition = FabPosition.Center,
    ) { padding ->
        if (state.isLoading) {
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
            }
        } else if (!state.isEditing) {
            RecordDetails(
                state = state,
                sharedTransitionScope = sharedTransitionScope,
                animatedVisibilityScope = animatedVisibilityScope,
                onToggleVisibility = viewModel::toggleFieldVisibility,
                modifier =
                    Modifier
                        .padding(padding)
                        .consumeWindowInsets(padding)
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 96.dp),
            )
        } else {
            Column(
                modifier =
                    Modifier
                        .padding(padding)
                        .consumeWindowInsets(padding)
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                        .padding(16.dp)
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                with(sharedTransitionScope) {
                    OutlinedTextField(
                        value = state.name,
                        onValueChange = viewModel::onNameChange,
                        label = { Text(stringResource(R.string.label_name)) },
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .sharedElement(
                                    rememberSharedContentState(key = if (recordId != null) "name-$recordId" else "new-name"),
                                    animatedVisibilityScope = animatedVisibilityScope,
                                    boundsTransform = RecordBoundsTransform,
                                ),
                        singleLine = true,
                    )
                }

                state.type.fields.forEach { spec ->
                    RecordFieldInput(
                        type = state.type,
                        spec = spec,
                        value = state.field(spec.key),
                        revealed = spec.key in state.revealedFields,
                        canCopy = !isNewRecord,
                        onValueChange = { viewModel.onFieldChange(spec.key, it) },
                        onToggleVisibility = { viewModel.toggleFieldVisibility(spec.key) },
                    )
                }

                OutlinedTextField(
                    value = state.comment,
                    onValueChange = viewModel::onCommentChange,
                    label = { Text(stringResource(R.string.label_comment)) },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                )

                var expanded by remember { mutableStateOf(false) }
                val selectedTag = state.allTags.find { it.uuid == state.selectedTagUuid }

                ExposedDropdownMenuBox(
                    expanded = expanded,
                    onExpandedChange = { expanded = !expanded },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    OutlinedTextField(
                        value = selectedTag?.name ?: stringResource(R.string.no_tag),
                        onValueChange = {},
                        readOnly = true,
                        label = { Text(stringResource(R.string.label_tag)) },
                        leadingIcon = selectedTag?.let { tag -> { TagColorDot(color = tag.color, size = TAG_DOT_SIZE) } },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                        colors = ExposedDropdownMenuDefaults.outlinedTextFieldColors(),
                        modifier =
                            Modifier
                                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, true)
                                .fillMaxWidth(),
                    )

                    ExposedDropdownMenu(
                        expanded = expanded,
                        onDismissRequest = { expanded = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.no_tag)) },
                            // Keeps "No Tag" aligned with the tag names next to their dots.
                            leadingIcon = { Spacer(modifier = Modifier.size(TAG_DOT_SIZE)) },
                            onClick = {
                                viewModel.onTagChange(null)
                                expanded = false
                            },
                        )
                        state.allTags.forEach { tag ->
                            DropdownMenuItem(
                                text = { Text(tag.name) },
                                leadingIcon = { TagColorDot(color = tag.color, size = TAG_DOT_SIZE) },
                                onClick = {
                                    viewModel.onTagChange(tag.uuid)
                                    expanded = false
                                },
                            )
                        }
                    }
                }

                if (recordId != null) {
                    Spacer(modifier = Modifier.height(8.dp))

                    state.created?.let {
                        Text(
                            text =
                                stringResource(
                                    R.string.created_format,
                                    DateFormats.dateTime(it),
                                ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    state.modified?.let {
                        Text(
                            text =
                                stringResource(
                                    R.string.modified_format,
                                    DateFormats.dateTime(it),
                                ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

private val TAG_DOT_SIZE = 12.dp

/** One field of the record's type, entered the way its [FieldSpec.kind] wants. */
@Composable
private fun RecordFieldInput(
    type: RecordType,
    spec: FieldSpec,
    value: String,
    revealed: Boolean,
    canCopy: Boolean,
    onValueChange: (String) -> Unit,
    onToggleVisibility: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val kind = spec.kind
    val label = stringResource(RecordTypeUi.fieldLabel(type, spec.key))
    when (kind) {
        FieldKind.DATE -> {
            DateFieldInput(label = label, value = value, onValueChange = onValueChange, modifier = modifier)
            return
        }
        FieldKind.WIFI_SECURITY -> {
            SecurityFieldInput(label = label, value = value, onValueChange = onValueChange, modifier = modifier)
            return
        }
        FieldKind.FLAG -> {
            FlagFieldInput(label = label, value = value, onValueChange = onValueChange, modifier = modifier)
            return
        }
        else -> Unit
    }
    val context = LocalContext.current
    val copiedToast = fieldCopiedToast(spec.key, label)
    val hidden = kind.concealed && !revealed
    val placeholder = if (kind == FieldKind.URL) "example.com" else RecordTypeUi.placeholder(kind)?.let { stringResource(it) }
    // Kept here, with the cursor: when formatting changes what was typed ("092" into "09/2"),
    // the cursor goes after it, not where the typed text would have put it.
    var input by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    if (input.text != value) input = TextFieldValue(value, TextRange(value.length))
    // Said only once the field is left: while typing, "12/2" is on its way to "12/27".
    var focused by remember { mutableStateOf(false) }
    val incomplete = !focused && !kind.isComplete(value)
    OutlinedTextField(
        value = input,
        onValueChange = { typed ->
            val normalized = kind.normalize(typed.text)
            input = if (normalized == typed.text) typed else TextFieldValue(normalized, TextRange(normalized.length))
            onValueChange(normalized)
        },
        label = { Text(label) },
        placeholder = placeholder?.let { { Text(it) } },
        isError = incomplete,
        supportingText = if (incomplete) ({ Text(stringResource(R.string.expiry_incomplete)) }) else null,
        modifier = modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused },
        visualTransformation =
            when {
                hidden -> PasswordVisualTransformation()
                kind == FieldKind.IBAN -> GroupsOfFour
                else -> VisualTransformation.None
            },
        keyboardOptions =
            KeyboardOptions(
                keyboardType = kind.keyboardType(hidden),
                capitalization = if (kind == FieldKind.IBAN) KeyboardCapitalization.Characters else KeyboardCapitalization.None,
                autoCorrectEnabled = kind == FieldKind.MULTILINE,
                imeAction = if (kind.multiline) ImeAction.Default else ImeAction.Next,
            ),
        // Hidden text is drawn as dots on one line, so a hidden note shows its lines only when revealed.
        singleLine = !kind.multiline || hidden,
        minLines = if (kind.multiline && !hidden) MULTILINE_MIN_LINES else 1,
        trailingIcon = {
            Row {
                if (kind.concealed) {
                    IconButton(onClick = onToggleVisibility) {
                        Icon(
                            if (revealed) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                            contentDescription = stringResource(if (revealed) R.string.hide_secret else R.string.show_secret),
                        )
                    }
                }
                if (canCopy && value.isNotBlank()) {
                    IconButton(
                        onClick = {
                            ClipboardUtils.copyToClipboard(
                                context = context,
                                text = value,
                                label = label.lowercase(),
                                isSensitive = true,
                                toastMessage = copiedToast,
                            )
                        },
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = stringResource(R.string.copy_field, label))
                    }
                }
            }
        },
    )
}

/** A Wi-Fi security, picked from the ones there are. */
@Composable
private fun SecurityFieldInput(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = !expanded },
        modifier = modifier.fillMaxWidth(),
    ) {
        OutlinedTextField(
            value = stringResource(RecordTypeUi.securityLabel(WifiSecurity.of(value))),
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            colors = ExposedDropdownMenuDefaults.outlinedTextFieldColors(),
            modifier =
                Modifier
                    .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, true)
                    .fillMaxWidth(),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            WifiSecurity.entries.forEach { security ->
                DropdownMenuItem(
                    text = { Text(stringResource(RecordTypeUi.securityLabel(security))) },
                    onClick = {
                        onValueChange(security.value)
                        expanded = false
                    },
                )
            }
        }
    }
}

/** A switch the whole row turns, as a settings row does. */
@Composable
private fun FlagFieldInput(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val on = value == FLAG_ON
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .toggleable(value = on, role = Role.Switch, onValueChange = { onValueChange(if (it) FLAG_ON else "") })
                .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Switch(checked = on, onCheckedChange = null)
    }
}

/**
 * Secrets keep a password keyboard while shown too, so the keyboard neither suggests nor remembers them.
 * A secret note is the exception: it needs line breaks, which a password keyboard does not type.
 */
private fun FieldKind.keyboardType(hidden: Boolean): KeyboardType =
    when (this) {
        FieldKind.PASSWORD -> KeyboardType.Password
        FieldKind.SECRET_TEXT -> if (hidden) KeyboardType.Password else KeyboardType.Text
        FieldKind.URL -> KeyboardType.Uri
        FieldKind.EMAIL -> KeyboardType.Email
        FieldKind.PHONE -> KeyboardType.Phone
        FieldKind.CARD_NUMBER, FieldKind.PIN -> KeyboardType.NumberPassword
        FieldKind.EXPIRY, FieldKind.DATE -> KeyboardType.Number
        FieldKind.TEXT, FieldKind.MULTILINE, FieldKind.IBAN, FieldKind.WIFI_SECURITY, FieldKind.FLAG -> KeyboardType.Text
    }

/** Shows "PL61109010140000071219812874" as "PL61 1090 1014 0000 0712 1981 2874", as banks print it. */
private object GroupsOfFour : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val grouped = text.text.chunked(IBAN_GROUP).joinToString(" ")
        val mapping =
            object : OffsetMapping {
                override fun originalToTransformed(offset: Int) = offset + (offset - 1).coerceAtLeast(0) / IBAN_GROUP

                override fun transformedToOriginal(offset: Int) = (offset - offset / (IBAN_GROUP + 1)).coerceIn(0, text.length)
            }
        return TransformedText(AnnotatedString(grouped), mapping)
    }
}

private const val IBAN_GROUP = 4

private const val MULTILINE_MIN_LINES = 3

/**
 * A day, picked from a calendar rather than typed, so it is always a real one in one format:
 * kept as [IsoDate], shown in the user's own way. Clearing it is a button of its own.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateFieldInput(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var picking by rememberSaveable { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }
    // The field can't be typed into: a tap anywhere on it opens the calendar.
    LaunchedEffect(interactionSource) {
        interactionSource.interactions.collect { if (it is PressInteraction.Release) picking = true }
    }
    OutlinedTextField(
        value = if (value.isEmpty()) "" else DateFormats.day(value),
        onValueChange = {},
        readOnly = true,
        label = { Text(label) },
        singleLine = true,
        interactionSource = interactionSource,
        modifier = modifier.fillMaxWidth(),
        trailingIcon = {
            Row {
                if (value.isNotEmpty()) {
                    IconButton(onClick = { onValueChange("") }) {
                        Icon(Icons.Default.Clear, contentDescription = stringResource(R.string.clear_date, label))
                    }
                }
                IconButton(onClick = { picking = true }) {
                    Icon(Icons.Outlined.CalendarMonth, contentDescription = stringResource(R.string.pick_date, label))
                }
            }
        },
    )
    if (picking) {
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = IsoDate.toUtcMillis(value))
        DatePickerDialog(
            onDismissRequest = { picking = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        pickerState.selectedDateMillis?.let { onValueChange(IsoDate.fromUtcMillis(it)) }
                        picking = false
                    },
                    enabled = pickerState.selectedDateMillis != null,
                ) {
                    Text(stringResource(android.R.string.ok))
                }
            },
            dismissButton = {
                TextButton(onClick = { picking = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        ) {
            DatePicker(state = pickerState)
        }
    }
}
