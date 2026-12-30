package io.legado.app.ui.rss.source.manage

import android.content.ClipData
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.legado.app.R
import io.legado.app.data.entities.RssSource
import io.legado.app.ui.theme.adaptiveContentPadding
import io.legado.app.ui.widget.components.ActionItem
import io.legado.app.ui.widget.components.DraggableSelectionHandler
import io.legado.app.ui.widget.components.GroupManageBottomSheet
import io.legado.app.ui.widget.components.alert.AppAlertDialog
import io.legado.app.ui.widget.components.button.series.SmallPlainButton
import io.legado.app.ui.widget.components.card.ReorderableSelectionItem
import io.legado.app.ui.widget.components.dialog.TextListInputDialog
import io.legado.app.ui.widget.components.filePicker.FilePickerSheet
import io.legado.app.ui.widget.components.importComponents.BaseImportUiState
import io.legado.app.ui.widget.components.importComponents.BatchImportDialog
import io.legado.app.ui.widget.components.importComponents.SourceInputDialog
import io.legado.app.ui.widget.components.lazylist.FastScrollLazyColumn
import io.legado.app.ui.widget.components.menu.AppAction
import io.legado.app.ui.widget.components.menu.AppActionGroup
import io.legado.app.ui.widget.components.rules.RuleListScaffold
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.flow.Flow
import org.koin.androidx.compose.koinViewModel
import sh.calvin.reorderable.rememberReorderableLazyListState
import android.net.Uri
import java.io.File
import io.legado.app.ui.widget.components.filePicker.LocalFilePickerHost
import io.legado.app.ui.widget.components.filePicker.LocalFolderPickerHost
import io.legado.app.ui.widget.components.filePicker.rememberLocalFilePicker
import io.legado.app.ui.widget.components.filePicker.rememberLocalFolderPicker

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun RssSourceRouteScreen(
    viewModel: RssSourceViewModel = koinViewModel(),
    onBackClick: () -> Unit,
    onEditSource: (RssSource) -> Unit,
    onAddSource: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    RssSourceScreen(
        state = uiState,
        onIntent = viewModel::onIntent,
        effects = viewModel.effects,
        onBackClick = onBackClick,
        onEditSource = onEditSource,
        onAddSource = onAddSource,
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun RssSourceScreen(
    state: RssSourceUiState,
    onIntent: (RssSourceIntent) -> Unit,
    effects: Flow<RssSourceEffect>,
    onBackClick: () -> Unit,
    onEditSource: (RssSource) -> Unit,
    onAddSource: () -> Unit,
) {
    val context = LocalContext.current
    val groups = state.groups

    val rules = state.items
    val selectedIds = state.selectedIds
    val inSelectionMode = selectedIds.isNotEmpty()

    val listState = rememberLazyListState()
    val hapticFeedback = LocalHapticFeedback.current

    var showDeleteRuleDialog by remember { mutableStateOf<RssSource?>(null) }
    var showUrlInput by remember { mutableStateOf(false) }
    var showFilePickerSheet by remember { mutableStateOf(false) }
    var showAddToGroupDialog by remember { mutableStateOf(false) }
    var showRemoveFromGroupDialog by remember { mutableStateOf(false) }
    var showGroupManageSheet by remember { mutableStateOf(false) }

    val reorderableState = rememberReorderableLazyListState(listState) { from, to ->
        onIntent(RssSourceIntent.MoveItem(from.index, to.index))
        hapticFeedback.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
    }

    val clipboardManager = LocalClipboard.current
    val snackbarHostState = remember { SnackbarHostState() }
    val importState = state.importState

    // 返回键/侧滑逐层回退：先关最上层弹窗，再退搜索、清多选，最后才退出页面。
    val hasImportDialog = importState != BaseImportUiState.Idle
    val canStepBack = showDeleteRuleDialog != null || showUrlInput ||
        showAddToGroupDialog || showRemoveFromGroupDialog || showGroupManageSheet ||
        showFilePickerSheet || hasImportDialog || state.isSearch ||
        selectedIds.isNotEmpty()
    val stepBack = {
        when {
            showDeleteRuleDialog != null -> showDeleteRuleDialog = null
            showAddToGroupDialog -> showAddToGroupDialog = false
            showRemoveFromGroupDialog -> showRemoveFromGroupDialog = false
            showGroupManageSheet -> showGroupManageSheet = false
            showFilePickerSheet -> showFilePickerSheet = false
            showUrlInput -> showUrlInput = false
            hasImportDialog -> onIntent(RssSourceIntent.CancelImport)
            state.isSearch -> onIntent(RssSourceIntent.SetSearchMode(false))
            selectedIds.isNotEmpty() -> onIntent(RssSourceIntent.SetSelection(emptySet()))
            else -> onBackClick()
        }
    }
    BackHandler(enabled = canStepBack, onBack = stepBack)

    LaunchedEffect(Unit) {
        effects.collect { event ->
            when (event) {
                is RssSourceEffect.ShowSnackbar -> {
                    val result = snackbarHostState.showSnackbar(
                        message = event.message,
                        actionLabel = event.actionLabel,
                        withDismissAction = true
                    )
                    if (result == SnackbarResult.ActionPerformed && event.url != null) {
                        clipboardManager.setClipEntry(
                            ClipEntry(ClipData.newPlainText("url", event.url))
                        )
                    }
                }
            }
        }
    }

    val filePicker = rememberLocalFilePicker()
    val importLocal = {
        filePicker.pickFile(extensions = listOf("json", "txt")) { file ->
            runCatching { file.readText() }.onSuccess { text ->
                onIntent(RssSourceIntent.Import(text))
            }
        }
    }

    val folderPicker = rememberLocalFolderPicker()

    SourceInputDialog(
        show = showUrlInput,
        title = stringResource(R.string.import_on_line),
        onDismissRequest = { showUrlInput = false },
        onConfirm = {
            showUrlInput = false
            onIntent(RssSourceIntent.Import(it))
        }
    )


    TextListInputDialog(
        show = showAddToGroupDialog,
        title = stringResource(R.string.add_group),
        hint = stringResource(R.string.group_name),
        suggestions = groups,
        onDismissRequest = { showAddToGroupDialog = false },
        onConfirm = { text ->
            onIntent(RssSourceIntent.AddSelectionToGroup(selectedIds, text))
            showAddToGroupDialog = false
            onIntent(RssSourceIntent.SetSelection(emptySet()))
        }
    )

    TextListInputDialog(
        show = showRemoveFromGroupDialog,
        title = stringResource(R.string.remove_group),
        hint = stringResource(R.string.group_name),
        suggestions = groups,
        onDismissRequest = { showRemoveFromGroupDialog = false },
        onConfirm = { text ->
            onIntent(RssSourceIntent.RemoveSelectionFromGroup(selectedIds, text))
            showRemoveFromGroupDialog = false
            onIntent(RssSourceIntent.SetSelection(emptySet()))
        }
    )

    GroupManageBottomSheet(
        show = showGroupManageSheet,
        groups = groups,
        onDismissRequest = { showGroupManageSheet = false },
        onUpdateGroup = { old, new -> onIntent(RssSourceIntent.UpdateGroup(old, new)) },
        onDeleteGroup = { onIntent(RssSourceIntent.DeleteGroup(it)) },
        onDeleteGroups = { onIntent(RssSourceIntent.DeleteGroups(it)) }
    )


    FilePickerSheet(
        show = showFilePickerSheet,
        onDismissRequest = { showFilePickerSheet = false },
        onSelectLocalDir = {
            showFilePickerSheet = false
            folderPicker.launch { dir ->
                onIntent(
                    RssSourceIntent.Export(
                        Uri.fromFile(File(dir, "exportRssSource.json")),
                        rules,
                        selectedIds,
                    )
                )
            }
        },
        onUpload = {
            showFilePickerSheet = false
            onIntent(RssSourceIntent.Upload(selectedIds, rules))
        },
        allowExtensions = arrayOf("json")
    )

    LocalFolderPickerHost(folderPicker)
    LocalFilePickerHost(filePicker)

    BatchImportDialog(
        title = stringResource(R.string.import_rss_source),
        importState = importState,
        onDismissRequest = { onIntent(RssSourceIntent.CancelImport) },
        onToggleItem = { onIntent(RssSourceIntent.ToggleImportItem(it)) },
        onToggleAll = { onIntent(RssSourceIntent.ToggleImportAll(it)) },
        onUpdateItem = { index, source ->
            onIntent(RssSourceIntent.UpdateImportItem(index, source))
        },
        onConfirm = { onIntent(RssSourceIntent.SaveImportedRules) },
        itemTitle = { rule -> rule.sourceName },
        itemSubtitle = { rule ->
            rule.sourceUrl.takeIf { it.isNotBlank() }
        }
    )

    LaunchedEffect(reorderableState.isAnyItemDragging) {
        if (!reorderableState.isAnyItemDragging) {
            onIntent(RssSourceIntent.SaveSortOrder)
        }
    }

    AppAlertDialog(
        data = showDeleteRuleDialog,
        onDismissRequest = { showDeleteRuleDialog = null },
        title = stringResource(R.string.delete),
        text = stringResource(R.string.sure_del),
        confirmText = stringResource(R.string.ok),
        onConfirm = { rule ->
            onIntent(RssSourceIntent.Delete(rule))
            showDeleteRuleDialog = null
        },
        dismissText = stringResource(R.string.cancel),
        onDismiss = { showDeleteRuleDialog = null }
    )

    RuleListScaffold(
        title = stringResource(R.string.rss_source),
        subtitle = state.groupFilterName ?: stringResource(R.string.all),
        state = state,
        onBackClick = stepBack,
        handleDeleteConfirmBack = true,
        onSearchToggle = { active -> onIntent(RssSourceIntent.SetSearchMode(active)) },
        onSearchQueryChange = { onIntent(RssSourceIntent.SetSearchQuery(it)) },
        searchPlaceholder = stringResource(R.string.search_rss_source),
        onClearSelection = { onIntent(RssSourceIntent.SetSelection(emptySet())) },
        onSelectAll = { onIntent(RssSourceIntent.SetSelection(rules.map { it.id }.toSet())) },
        onSelectInvert = {
            val allIds = rules.map { it.id }.toSet()
            onIntent(RssSourceIntent.SetSelection(allIds - selectedIds))
        },
        topBarActions = {},
        selectionSecondaryActions = listOf(
            ActionItem(text = stringResource(R.string.enable), onClick = {
                onIntent(RssSourceIntent.EnableSelection(selectedIds))
                onIntent(RssSourceIntent.SetSelection(emptySet()))
            }),
            ActionItem(text = stringResource(R.string.disable_selection), onClick = {
                onIntent(RssSourceIntent.DisableSelection(selectedIds))
                onIntent(RssSourceIntent.SetSelection(emptySet()))
            }),
            ActionItem(
                text = stringResource(R.string.add_group),
                onClick = { showAddToGroupDialog = true }),
            ActionItem(
                text = stringResource(R.string.remove_group),
                onClick = { showRemoveFromGroupDialog = true }),
            ActionItem(
                text = stringResource(R.string.export),
                onClick = { showFilePickerSheet = true }),
            ActionItem(text = stringResource(R.string.check_selected_interval), onClick = {
                onIntent(RssSourceIntent.CheckSelectedInterval(selectedIds, rules))
            })
        ),
        onDeleteSelected = { ids ->
            @Suppress("UNCHECKED_CAST")
            onIntent(RssSourceIntent.DeleteSelection(ids as Set<String>))
            onIntent(RssSourceIntent.SetSelection(emptySet()))
        },
        onAddClick = { onAddSource() },
        snackbarHostState = snackbarHostState,
        // 导入三项与书源页一样平铺在第一层（不再有「点进去换一层」的伪子菜单）；
        // 过滤与分组项用 selected 标出当前过滤条件，三段之间由 group 自带分段线。
        menuGroups = persistentListOf(
            AppActionGroup(
                id = "rss_source_commands",
                actions = persistentListOf(
                    AppAction("group_manage", stringResource(R.string.group_manage)),
                    AppAction("import_on_line", stringResource(R.string.import_on_line)),
                    AppAction("import_local", stringResource(R.string.import_local)),
                    AppAction(
                        "import_default_rule",
                        stringResource(R.string.import_default_rule),
                    ),
                ),
            ),
            AppActionGroup(
                id = "rss_source_filter",
                actions = persistentListOf(
                    AppAction(
                        "filter_all",
                        stringResource(R.string.all),
                        selected = state.groupFilter == null,
                    ),
                    AppAction(
                        "filter_enabled",
                        stringResource(R.string.enabled),
                        selected = state.groupFilter == RssSourceViewModel.FILTER_ENABLED,
                    ),
                    AppAction(
                        "filter_disabled",
                        stringResource(R.string.disabled),
                        selected = state.groupFilter == RssSourceViewModel.FILTER_DISABLED,
                    ),
                    AppAction(
                        "filter_need_login",
                        stringResource(R.string.need_login),
                        selected = state.groupFilter == RssSourceViewModel.FILTER_LOGIN,
                    ),
                    AppAction(
                        "filter_no_group",
                        stringResource(R.string.no_group),
                        selected = state.groupFilter == RssSourceViewModel.FILTER_NO_GROUP,
                    ),
                ),
            ),
            AppActionGroup(
                id = "rss_source_groups",
                actions = groups.map { group ->
                    val id = "${RssSourceViewModel.PREFIX_GROUP}$group"
                    AppAction(id = id, label = group, selected = state.groupFilter == id)
                }.toImmutableList(),
            ),
        ),
        onMenuAction = { id ->
            when {
                id == "group_manage" -> showGroupManageSheet = true
                id == "import_on_line" -> showUrlInput = true
                id == "import_local" -> importLocal()

                id == "import_default_rule" -> onIntent(RssSourceIntent.ImportDefault)
                id == "filter_all" -> onIntent(RssSourceIntent.SetGroupFilter(null))
                id == "filter_enabled" ->
                    onIntent(RssSourceIntent.SetGroupFilter(RssSourceViewModel.FILTER_ENABLED))

                id == "filter_disabled" ->
                    onIntent(RssSourceIntent.SetGroupFilter(RssSourceViewModel.FILTER_DISABLED))

                id == "filter_need_login" ->
                    onIntent(RssSourceIntent.SetGroupFilter(RssSourceViewModel.FILTER_LOGIN))

                id == "filter_no_group" ->
                    onIntent(RssSourceIntent.SetGroupFilter(RssSourceViewModel.FILTER_NO_GROUP))

                id.startsWith(RssSourceViewModel.PREFIX_GROUP) ->
                    onIntent(RssSourceIntent.SetGroupFilter(id))
            }
        },
    ) { paddingValues ->
        Box(modifier = Modifier.fillMaxSize()) {
            FastScrollLazyColumn(
                modifier = Modifier.fillMaxSize(),
                state = listState,
                contentPadding = adaptiveContentPadding(
                    top = paddingValues.calculateTopPadding(),
                    bottom = paddingValues.calculateBottomPadding() + 120.dp
                ),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(rules, key = { it.id }) { item ->
                    ReorderableSelectionItem(
                        state = reorderableState,
                        key = item.id,
                        reorderIndex = rules.indexOf(item),
                        reorderItemCount = rules.size,
                        onMoveItem = { from, to -> onIntent(RssSourceIntent.MoveItem(from, to)) },
                        title = item.name,
                        subtitle = item.group,
                        isEnabled = item.isEnabled,
                        isSelected = selectedIds.contains(item.id),
                        inSelectionMode = inSelectionMode,
                        onToggleSelection = { onIntent(RssSourceIntent.ToggleSelection(item.id)) },
                        onEnabledChange = { enabled ->
                            onIntent(RssSourceIntent.Update(item.source.copy(enabled = enabled)))
                        },
                        onClickEdit = { onEditSource(item.source) },
                        trailingAction = {
                            SmallPlainButton(
                                onClick = { showDeleteRuleDialog = item.source },
                                icon = Icons.Default.Delete,
                                contentDescription = stringResource(R.string.delete)
                            )
                        }
                    )
                }
            }
            if (inSelectionMode) {
                DraggableSelectionHandler(
                    listState = listState,
                    items = rules,
                    selectedIds = selectedIds,
                    onSelectionChange = { onIntent(RssSourceIntent.SetSelection(it)) },
                    idProvider = { it.id },
                    modifier = Modifier
                        .fillMaxHeight()
                        .width(60.dp)
                        .align(Alignment.TopStart)
                )
            }
        }
    }
}
