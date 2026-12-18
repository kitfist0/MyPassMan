package my.passman.ui

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.material3.adaptive.layout.AnimatedPane
import androidx.compose.material3.adaptive.layout.ListDetailPaneScaffold
import androidx.compose.material3.adaptive.layout.ListDetailPaneScaffoldDefaults
import androidx.compose.material3.adaptive.layout.ListDetailPaneScaffoldRole
import androidx.compose.material3.adaptive.layout.ThreePaneScaffoldDestinationItem
import androidx.compose.material3.adaptive.layout.calculatePaneScaffoldDirectiveWithTwoPanesOnMediumWidth
import androidx.compose.material3.adaptive.layout.calculateThreePaneScaffoldValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import kotlinx.coroutines.flow.drop
import my.passman.R
import my.passman.ui.screens.edit.EditRecordScreen
import my.passman.ui.screens.edit.EditRecordViewModel
import my.passman.ui.screens.list.RecordListScreen
import my.passman.ui.screens.list.RecordListViewModel

/**
 * The record list and the open record. In a narrow window only one of them is shown, as before;
 * from a medium width on (an unfolded foldable, a tablet, a wide desktop window) the record opens
 * next to the list, which stays usable.
 *
 * @param openRecord the record being edited, or null when none is open.
 */
@OptIn(ExperimentalMaterial3AdaptiveApi::class, ExperimentalSharedTransitionApi::class)
@Composable
fun SharedTransitionScope.RecordsListDetail(
    openRecord: Screen.Edit?,
    onNavigate: (Screen) -> Unit,
    onNavigateToSettings: () -> Unit,
) {
    // Keeps panes off a foldable's hinge and decides how many fit side by side.
    val directive = calculatePaneScaffoldDirectiveWithTwoPanesOnMediumWidth(currentWindowAdaptiveInfo())
    val isTwoPane = directive.maxHorizontalPartitions > 1
    val value =
        calculateThreePaneScaffoldValue(
            maxHorizontalPartitions = directive.maxHorizontalPartitions,
            adaptStrategies = ListDetailPaneScaffoldDefaults.adaptStrategies(),
            currentDestination =
                if (openRecord != null) {
                    ThreePaneScaffoldDestinationItem(ListDetailPaneScaffoldRole.Detail, openRecord.sessionKey)
                } else {
                    ThreePaneScaffoldDestinationItem(ListDetailPaneScaffoldRole.List, null)
                },
        )

    val editViewModel: EditRecordViewModel? =
        openRecord?.let { screen ->
            hiltViewModel(
                key = "edit-${screen.recordId}-${screen.sessionKey}",
                creationCallback = { factory: EditRecordViewModel.Factory -> factory.create(screen.recordId, screen.newRecordType) },
            )
        }

    // Where to go once the open record is closed: another record picked in the list while this
    // one was open. The record closes the usual way, so unsaved changes are asked about first.
    var pendingTarget by remember { mutableStateOf<Screen?>(null) }

    fun open(target: Screen.Edit) {
        if (editViewModel == null) {
            onNavigate(target)
        } else {
            pendingTarget = target
            editViewModel.onBackPressed()
        }
    }

    fun closeRecord() {
        val target = pendingTarget ?: Screen.List
        pendingTarget = null
        onNavigate(target)
    }

    if (editViewModel != null) {
        LaunchedEffect(editViewModel) {
            // The save-changes dialog was dismissed without an answer: stay on this record.
            snapshotFlow { editViewModel.uiState.value.showExitDialog }
                .drop(1)
                .collect { shown -> if (!shown) pendingTarget = null }
        }
    }

    ListDetailPaneScaffold(
        directive = directive,
        value = value,
        listPane = {
            AnimatedPane {
                // Side by side, the list and the record are both on screen, so there is nothing
                // to morph between: their own layouts keep the shared elements apart.
                PaneSharedTransitionScope(separate = isTwoPane, outer = this@RecordsListDetail) { scope ->
                    val recordListViewModel: RecordListViewModel = hiltViewModel()
                    RecordListScreen(
                        viewModel = recordListViewModel,
                        sharedTransitionScope = scope,
                        animatedVisibilityScope = this,
                        selectedRecordId = openRecord?.recordId.takeIf { isTwoPane },
                        onAddRecord = { type -> open(Screen.Edit(null, newRecordType = type)) },
                        onEditRecord = { id ->
                            if (!isTwoPane || openRecord?.recordId != id) open(Screen.Edit(id))
                        },
                        onNavigateToSettings = onNavigateToSettings,
                    )
                }
            }
        },
        detailPane = {
            AnimatedPane {
                if (openRecord != null && editViewModel != null) {
                    PaneSharedTransitionScope(separate = isTwoPane, outer = this@RecordsListDetail) { scope ->
                        // A fresh screen per record, so scroll and field state do not carry over.
                        key(openRecord.sessionKey) {
                            EditRecordScreen(
                                viewModel = editViewModel,
                                sharedTransitionScope = scope,
                                animatedVisibilityScope = this,
                                onSave = ::closeRecord,
                                onDelete = ::closeRecord,
                                onCancel = ::closeRecord,
                            )
                        }
                    }
                } else if (isTwoPane) {
                    NoRecordOpen()
                }
            }
        },
    )
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun PaneSharedTransitionScope(
    separate: Boolean,
    outer: SharedTransitionScope,
    content: @Composable (SharedTransitionScope) -> Unit,
) {
    if (separate) {
        SharedTransitionLayout { content(this) }
    } else {
        content(outer)
    }
}

@Composable
private fun NoRecordOpen() {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = Icons.Outlined.Key,
            contentDescription = null,
            modifier = Modifier.size(48.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = stringResource(R.string.no_record_open),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}
