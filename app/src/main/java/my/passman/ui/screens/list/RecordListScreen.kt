package my.passman.ui.screens.list

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.*
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import my.passman.R
import my.passman.data.Record
import my.passman.data.RecordField
import my.passman.data.RecordType
import my.passman.data.Tag
import my.passman.data.TagColor
import my.passman.ui.components.HintBanner
import my.passman.ui.components.RecordBoundsTransform
import my.passman.ui.components.TagColorDot
import my.passman.ui.records.RecordIcon
import my.passman.ui.records.RecordTypeUi
import my.passman.ui.theme.scheme
import my.passman.util.ClipboardUtils

@OptIn(ExperimentalSharedTransitionApi::class, ExperimentalMaterial3Api::class)
@Composable
fun RecordListScreen(
    viewModel: RecordListViewModel,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    /** The record open next to the list, highlighted; null when the record would cover the list. */
    selectedRecordId: Long?,
    /** Opens a new record of the type picked. */
    onAddRecord: (RecordType) -> Unit,
    onEditRecord: (Long) -> Unit,
    onNavigateToSettings: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val searchFocusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val activity = LocalActivity.current
    var showTypePicker by rememberSaveable { mutableStateOf(false) }

    if (showTypePicker) {
        RecordTypePicker(
            onPick = { type ->
                showTypePicker = false
                onAddRecord(type)
            },
            onDismiss = { showTypePicker = false },
        )
    }

    fun closeSearch() {
        focusManager.clearFocus()
        viewModel.onCloseSearch()
    }

    BackHandler(enabled = state.isSearchActive) {
        closeSearch()
    }

    // Exiting here (rather than just navigating in-app) means the app's
    // ViewModelStore is cleared, so the next launch naturally re-checks the PIN
    // via MainViewModel's init block — no separate "lock" state to manage.
    BackHandler(enabled = state.isPinEnabled && !state.isSearchActive) {
        activity?.finish()
    }

    Scaffold(
        topBar = {
            AnimatedVisibility(
                visible = state.isSearchActive,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                LaunchedEffect(Unit) {
                    searchFocusRequester.requestFocus()
                }

                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 3.dp,
                ) {
                    Column(modifier = Modifier.statusBarsPadding()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OutlinedTextField(
                                value = state.searchQuery,
                                onValueChange = { viewModel.updateSearchQuery(it) },
                                modifier =
                                    Modifier
                                        .weight(1f)
                                        .padding(16.dp)
                                        .focusRequester(searchFocusRequester),
                                placeholder = {
                                    val hint =
                                        if (state.records.isEmpty()) {
                                            R.string.search_empty_database
                                        } else {
                                            R.string.search_placeholder
                                        }
                                    Text(stringResource(hint))
                                },
                                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                                singleLine = true,
                            )
                            IconButton(
                                onClick = { closeSearch() },
                                modifier = Modifier.padding(end = 8.dp),
                            ) {
                                Icon(Icons.Default.Close, contentDescription = stringResource(R.string.close))
                            }
                        }
                        if (state.availableTags.isNotEmpty()) {
                            LazyRow(
                                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                items(state.availableTags, key = { it.id }) { tag ->
                                    TagFilterChip(
                                        tag = tag,
                                        selected = state.selectedTagUuid == tag.uuid,
                                        onClick = { viewModel.onTagClick(tag.uuid) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
    ) { padding ->
        val systemBarsPadding = WindowInsets.systemBars.asPaddingValues()

        Box(modifier = Modifier.fillMaxSize()) {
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
            } else if (state.records.isEmpty()) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .padding(padding),
                    contentAlignment = Alignment.Center,
                ) {
                    val searchQueryIsEmpty = state.searchQuery.isEmpty() && state.selectedTagUuid == null
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Default.Inbox,
                            contentDescription = null,
                            modifier = Modifier.size(64.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text =
                                if (searchQueryIsEmpty) {
                                    stringResource(
                                        R.string.no_records,
                                    )
                                } else {
                                    stringResource(R.string.no_matches)
                                },
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (searchQueryIsEmpty) {
                        // Same place as the hint banner above the records grid.
                        HintBanner(
                            text = stringResource(R.string.import_hint),
                            icon = null,
                            textStyle = MaterialTheme.typography.bodyLarge,
                            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                            actionLabel = stringResource(R.string.go_to_settings),
                            onAction = onNavigateToSettings,
                            modifier =
                                Modifier
                                    .align(Alignment.TopCenter)
                                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                                    .padding(
                                        start = 16.dp,
                                        end = 16.dp,
                                        top =
                                            (if (state.isSearchActive) 0.dp else systemBarsPadding.calculateTopPadding()) +
                                                16.dp,
                                    ),
                        )
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 300.dp),
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .padding(padding)
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
                    contentPadding =
                        PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            // When the search bar is visible, Scaffold's own padding already
                            // reserves its full height (which includes the status bar inset).
                            top = (if (state.isSearchActive) 0.dp else systemBarsPadding.calculateTopPadding()) + 16.dp,
                            bottom = systemBarsPadding.calculateBottomPadding() + 96.dp,
                        ),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (state.showLongPressHint) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            HintBanner(
                                text = stringResource(R.string.long_press_hint),
                                onDismiss = { viewModel.dismissLongPressHint() },
                            )
                        }
                    }
                    val groups =
                        if (state.groupedByType) {
                            state.records.groupBy { it.record.type }.toList()
                        } else {
                            listOf(null to state.records)
                        }
                    groups.forEach { (type, records) ->
                        if (type != null) {
                            item(key = "group-$type", span = { GridItemSpan(maxLineSpan) }) {
                                GroupHeader(stringResource(RecordTypeUi.groupLabel(type)), Modifier.animateItem())
                            }
                        }
                        items(records, key = { it.record.id }) { item ->
                            RecordCard(
                                record = item.record,
                                tag = item.tag,
                                sharedTransitionScope = sharedTransitionScope,
                                animatedVisibilityScope = animatedVisibilityScope,
                                isSelected = item.record.id == selectedRecordId,
                                serviceIcon = {
                                    RecordIcon(
                                        item.record,
                                        modifier =
                                            with(sharedTransitionScope) {
                                                Modifier.sharedElement(
                                                    rememberSharedContentState(key = "icon-${item.record.id}"),
                                                    animatedVisibilityScope = animatedVisibilityScope,
                                                    boundsTransform = RecordBoundsTransform,
                                                )
                                            },
                                    )
                                },
                                onClick = {
                                    // Next to the list, the search field stays on screen: without this
                                    // its keyboard would cover the record that just opened.
                                    focusManager.clearFocus()
                                    onEditRecord(item.record.id)
                                },
                            )
                        }
                    }
                }
            }

            if (!state.isSearchActive) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .align(Alignment.TopCenter)
                            .windowInsetsTopHeight(WindowInsets.statusBars)
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)),
                )
            }
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .windowInsetsBottomHeight(WindowInsets.navigationBars)
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)),
            )

            AnimatedVisibility(
                visible = !state.isSearchActive,
                modifier = Modifier.align(Alignment.BottomCenter),
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                Row(
                    modifier =
                        Modifier
                            .navigationBarsPadding()
                            .padding(bottom = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        tonalElevation = 3.dp,
                        shadowElevation = 3.dp,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = onNavigateToSettings,
                                modifier = Modifier.size(56.dp),
                            ) {
                                Icon(Icons.Default.Settings, contentDescription = stringResource(R.string.settings_description))
                            }
                            IconButton(
                                onClick = { viewModel.onSearchClick() },
                                modifier = Modifier.size(56.dp),
                            ) {
                                Icon(Icons.Default.Search, contentDescription = stringResource(R.string.search_description))
                            }
                        }
                    }
                    FloatingActionButton(
                        onClick = {
                            focusManager.clearFocus()
                            showTypePicker = true
                        },
                    ) {
                        Icon(Icons.Default.Add, contentDescription = stringResource(R.string.add_description))
                    }
                }
            }
        }
    }
}

/** Unselected: a dot in the tag's accent. Selected: filled with the tag's color and checked. */
@Composable
private fun TagFilterChip(
    tag: Tag,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val tagColors = tag.color.scheme()
    val outline = MaterialTheme.colorScheme.outline
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(tag.name) },
        leadingIcon = {
            if (selected) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    modifier = Modifier.size(FilterChipDefaults.IconSize),
                )
            } else {
                TagColorDot(color = tag.color)
            }
        },
        colors =
            FilterChipDefaults.filterChipColors(
                selectedContainerColor = tagColors.container,
                selectedLabelColor = tagColors.content,
                selectedLeadingIconColor = tagColors.content,
            ),
        border =
            FilterChipDefaults.filterChipBorder(
                enabled = true,
                selected = selected,
                // The uncolored tag has a transparent fill, so it keeps an outline when selected.
                selectedBorderColor = if (tag.color == TagColor.DEFAULT) outline else Color.Transparent,
                selectedBorderWidth = 1.dp,
            ),
    )
}

@OptIn(ExperimentalSharedTransitionApi::class, ExperimentalFoundationApi::class)
@Composable
fun RecordCard(
    record: Record,
    tag: Tag?,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    isSelected: Boolean = false,
    serviceIcon: @Composable () -> Unit,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    // What a long press copies: a login's password, a card's number, a note's text...
    val copyKey = record.type.copyField?.takeIf { record.field(it).isNotEmpty() }
    val copyLabel = copyKey?.let { stringResource(RecordTypeUi.fieldLabel(record.type, it)) }
    val copiedToast =
        when {
            copyKey == RecordField.PASSWORD -> stringResource(R.string.password_copied)
            copyLabel != null -> stringResource(R.string.field_copied, copyLabel)
            else -> null
        }

    // Close to the background, unlike the default surfaceContainerHighest, and two steps away
    // from the surfaceContainerHigh toolbar pill so the two never blend.
    val containerColor =
        if (isSelected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow
    // A faint wash of the theme's primary color from the top start corner, fading into the
    // container color: depth without changing how light the card is overall.
    val wash = MaterialTheme.colorScheme.primary.copy(alpha = CARD_GRADIENT_TINT)
    val tint = wash.compositeOver(containerColor)
    val gradient = Brush.linearGradient(listOf(tint, containerColor))

    Card(
        modifier = Modifier.fillMaxWidth(),
        // The gradient is drawn by the content, under the ripple.
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
    ) {
        Box(
            modifier =
                Modifier
                    .background(gradient)
                    .combinedClickable(
                        onClick = onClick,
                        onLongClick =
                            copyKey?.let { key ->
                                {
                                    ClipboardUtils.copyToClipboard(
                                        context = context,
                                        text = record.field(key),
                                        label = copyLabel.orEmpty().lowercase(),
                                        isSensitive = true,
                                        toastMessage = copiedToast,
                                    )
                                }
                            },
                    ).padding(16.dp)
                    .fillMaxWidth(),
        ) {
            Row(modifier = Modifier.fillMaxWidth()) {
                serviceIcon()
                Spacer(modifier = Modifier.width(16.dp))
                RecordCardText(record, sharedTransitionScope, animatedVisibilityScope)
                if (tag != null) {
                    // In the row rather than over the text, so a long login stops short of it.
                    Spacer(modifier = Modifier.width(8.dp))
                    RecordTagChip(tag = tag, onClick = onClick, modifier = Modifier.offset(y = (-8).dp))
                }
            }
        }
    }
}

/** How much of the primary color tints a record card's top start corner. */
private const val CARD_GRADIENT_TINT = 0.03f

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun RowScope.RecordCardText(
    record: Record,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
) {
    Column(modifier = Modifier.weight(1f)) {
        with(sharedTransitionScope) {
            Text(
                text = record.name,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .sharedElement(
                            rememberSharedContentState(key = "name-${record.id}"),
                            animatedVisibilityScope = animatedVisibilityScope,
                            boundsTransform = RecordBoundsTransform,
                        ),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            RecordTypeUi.summary(record).forEach { line ->
                if (line.masked) Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = line.text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (line.masked) Color.Unspecified else MaterialTheme.colorScheme.secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = record.comment,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun RecordTagChip(
    tag: Tag,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val tagColors = tag.color.scheme()
    SuggestionChip(
        onClick = onClick,
        label = {
            Text(
                text = tag.name,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        // Capped, so that a long tag name leaves the record's own name and login most of the card.
        modifier = modifier.widthIn(max = 120.dp),
        colors =
            SuggestionChipDefaults.suggestionChipColors(
                containerColor = tagColors.container,
                labelColor = tagColors.content,
            ),
        // A colored fill is its own outline; only the uncolored chip keeps the border.
        border = if (tag.color == TagColor.DEFAULT) SuggestionChipDefaults.suggestionChipBorder(true) else null,
    )
}

/** What a new record will be: picked from a sheet when adding one. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RecordTypePicker(
    onPick: (RecordType) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text(
            text = stringResource(R.string.add_record_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
        )
        RecordType.entries.forEach { type ->
            ListItem(
                headlineContent = { Text(stringResource(RecordTypeUi.label(type))) },
                leadingContent = { Icon(RecordTypeUi.icon(type), contentDescription = null) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.clickable { onPick(type) }.padding(horizontal = 8.dp),
            )
        }
        Spacer(modifier = Modifier.navigationBarsPadding().height(16.dp))
    }
}

/** The heading over a group of records of one type. */
@Composable
private fun GroupHeader(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(start = 4.dp, top = 12.dp, bottom = 4.dp).semantics { heading() },
    )
}
