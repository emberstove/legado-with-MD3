package io.legado.app.ui.widget.components.filePicker

import android.content.Context
import android.net.Uri
import android.os.Environment
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.legado.app.R
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.widget.components.alert.AppAlertDialog
import io.legado.app.ui.widget.components.button.series.SmallTonalButton
import io.legado.app.ui.widget.components.icon.AppIcon
import io.legado.app.ui.widget.components.modalBottomSheet.AppModalBottomSheet
import io.legado.app.ui.widget.components.modalBottomSheet.MochiSheetLayout
import io.legado.app.ui.widget.components.text.AppText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

enum class LocalFilePickMode {
    /** 单选：点击文件立即返回 */
    SINGLE,

    /** 多选：勾选多个文件后点确定返回 */
    MULTIPLE,

    /** 保存：浏览目录并输入文件名，返回目标文件（不自动创建） */
    SAVE,
}

data class LocalFilePickerRequest(
    val mode: LocalFilePickMode,
    val startPath: String?,
    val extensions: List<String>?,
    val suggestedName: String?,
)

/**
 * 应用内文件选择器的状态持有者：Compose 页面统一用
 * `rememberLocalFilePicker()` + `LocalFilePickerHost(state)` 接入，
 * 自动处理“所有文件访问权限”的申请与拒绝提示，调用方不再需要注册系统
 * OpenDocument / GetContent / CreateDocument / OpenMultipleDocuments 等。
 */
internal data class SystemFilePickerLaunchers(
    val openFile: ActivityResultLauncher<Array<String>>,
    val openFiles: ActivityResultLauncher<Array<String>>,
    val createFile: ActivityResultLauncher<Pair<String, String>>,
)

@Stable
class LocalFilePickerState internal constructor(private val context: Context) {
    var visible by mutableStateOf(false)
        private set
    internal var request by mutableStateOf<LocalFilePickerRequest?>(null)
        private set
    internal var systemLaunchers: SystemFilePickerLaunchers? = null
    private var onPicked: ((List<File>) -> Unit)? = null

    private fun launch(request: LocalFilePickerRequest, onPicked: (List<File>) -> Unit) {
        val launchers = systemLaunchers
        if (!FilePickerMode.useLocalPicker && launchers != null) {
            this.onPicked = onPicked
            when (request.mode) {
                LocalFilePickMode.SINGLE ->
                    launchers.openFile.launch(FilePickerMode.mimeTypesOf(request.extensions))
                LocalFilePickMode.MULTIPLE ->
                    launchers.openFiles.launch(FilePickerMode.mimeTypesOf(request.extensions))
                LocalFilePickMode.SAVE ->
                    launchers.createFile.launch(
                        FilePickerMode.mimeTypeOfName(request.suggestedName) to
                                request.suggestedName.orEmpty(),
                    )
            }
            return
        }
        ensureAllFilesAccess(
            context = context,
            rationaleRes = R.string.local_folder_picker_rationale,
            onGranted = {
                this.request = request
                this.onPicked = onPicked
                visible = true
            },
            onDenied = { context.toastAllFilesAccessDenied() },
        )
    }

    internal fun onSystemFileResult(uris: List<Uri>) {
        val callback = onPicked
        onPicked = null
        if (uris.isEmpty()) return
        val files = uris.mapNotNull { FilePickerMode.resolveFile(context, it) }
        if (files.isNotEmpty()) {
            callback?.invoke(files)
        } else {
            FilePickerMode.toastUnsupported(context)
        }
    }

    /** 选择单个文件，[extensions] 为空表示不限制扩展名 */
    fun pickFile(
        startPath: String? = null,
        extensions: List<String>? = null,
        onPicked: (File) -> Unit,
    ) {
        launch(
            LocalFilePickerRequest(LocalFilePickMode.SINGLE, startPath, extensions, null),
        ) { files -> files.firstOrNull()?.let(onPicked) }
    }

    /** 选择多个文件，[extensions] 为空表示不限制扩展名 */
    fun pickFiles(
        startPath: String? = null,
        extensions: List<String>? = null,
        onPicked: (List<File>) -> Unit,
    ) {
        launch(
            LocalFilePickerRequest(LocalFilePickMode.MULTIPLE, startPath, extensions, null),
            onPicked,
        )
    }

    /** 选择保存位置和文件名，[suggestedName] 为预填文件名（含扩展名） */
    fun saveFile(
        suggestedName: String,
        startPath: String? = null,
        onPicked: (File) -> Unit,
    ) {
        launch(
            LocalFilePickerRequest(LocalFilePickMode.SAVE, startPath, null, suggestedName),
        ) { files -> files.firstOrNull()?.let(onPicked) }
    }

    internal fun dismiss() {
        visible = false
        request = null
        onPicked = null
    }

    internal fun onPicked(files: List<File>) {
        visible = false
        val callback = onPicked
        onPicked = null
        callback?.invoke(files)
    }
}

@Composable
fun rememberLocalFilePicker(): LocalFilePickerState {
    val context = LocalContext.current
    val state = remember(context) { LocalFilePickerState(context) }
    val openFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        state.onSystemFileResult(listOfNotNull(uri))
    }
    val openFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        state.onSystemFileResult(uris)
    }
    val createFile = rememberLauncherForActivityResult(CreateFileContract()) { uri ->
        state.onSystemFileResult(listOfNotNull(uri))
    }
    state.systemLaunchers = SystemFilePickerLaunchers(openFile, openFiles, createFile)
    return state
}

/** 放在页面根部的选择器弹层，与 [rememberLocalFilePicker] 配套使用。 */
@Composable
fun LocalFilePickerHost(state: LocalFilePickerState) {
    val request = state.request ?: return
    LocalFilePickerSheet(
        show = state.visible,
        request = request,
        onDismissRequest = state::dismiss,
        onPicked = state::onPicked,
    )
}

/**
 * 应用内文件选择器：直接按文件系统路径浏览外部存储，不经过系统 SAF 选择器。
 * 选择结果以 [File] 返回，调用方需要时用 `Uri.fromFile(file)` 转成 file:// URI。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocalFilePickerSheet(
    show: Boolean,
    request: LocalFilePickerRequest,
    onDismissRequest: () -> Unit,
    onPicked: (List<File>) -> Unit,
) {
    if (!show) return
    val context = LocalContext.current
    val root = remember { Environment.getExternalStorageDirectory() }
    var currentDir by remember(request) {
        mutableStateOf(resolveStartDir(context, request.startPath, root))
    }
    var entries by remember(request) { mutableStateOf<List<File>>(emptyList()) }
    // 每个目录单独一份 LazyListState，切目录自动回到顶部
    val listState = remember(currentDir) { LazyListState() }
    val selectedPaths = remember(request) { mutableStateListOf<String>() }
    var fileName by remember(request) { mutableStateOf(request.suggestedName.orEmpty()) }
    var overwriteTarget by remember(request) { mutableStateOf<File?>(null) }

    LaunchedEffect(currentDir, request) {
        entries = withContext(Dispatchers.IO) {
            listFilePickerEntries(
                dir = currentDir,
                extensions = request.extensions,
                includeFiles = request.mode != LocalFilePickMode.SAVE,
                showAllFilesInSaveMode = true,
            )
        }
    }

    val relativeSegments = remember(currentDir) {
        currentDir.relativeTo(root).path
            .split(File.separatorChar)
            .filter { it.isNotBlank() }
    }
    val canGoUp = currentDir.absolutePath != root.absolutePath &&
            currentDir.absolutePath.startsWith(root.absolutePath)

    val titleRes = when (request.mode) {
        LocalFilePickMode.SAVE -> R.string.local_file_picker_save_title
        else -> R.string.local_file_picker_title
    }

    AppModalBottomSheet(
        show = show,
        onDismissRequest = onDismissRequest,
        title = stringResource(titleRes),
        mochiLayout = MochiSheetLayout.HalfScreen,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // 路径面包屑：点任意一级直接跳回该层
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BreadcrumbItem(
                    text = stringResource(R.string.internal_storage),
                    isLast = relativeSegments.isEmpty(),
                    onClick = { currentDir = root },
                )
                relativeSegments.forEachIndexed { index, segment ->
                    AppIcon(
                        imageVector = Icons.Default.ChevronRight,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = LegadoTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                    )
                    val target = File(root, relativeSegments.take(index + 1).joinToString(File.separator))
                    BreadcrumbItem(
                        text = segment,
                        isLast = index == relativeSegments.lastIndex,
                        onClick = { currentDir = target },
                    )
                }
            }

            if (request.mode == LocalFilePickMode.SAVE) {
                OutlinedTextField(
                    value = fileName,
                    onValueChange = { fileName = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    singleLine = true,
                    label = { AppText(stringResource(R.string.local_file_picker_name_hint)) },
                )
            }

            if (entries.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(160.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    AppText(
                        text = stringResource(R.string.local_file_picker_empty),
                        style = LegadoTheme.typography.bodySmall,
                        color = LegadoTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .padding(horizontal = 8.dp),
                ) {
                    items(entries, key = { it.absolutePath }) { entry ->
                        val isSelected = selectedPaths.contains(entry.absolutePath)
                        FileEntryRow(
                            file = entry,
                            selectable = !entry.isDirectory && request.mode != LocalFilePickMode.SAVE,
                            checked = isSelected,
                            showCheckbox = request.mode == LocalFilePickMode.MULTIPLE && !entry.isDirectory,
                            onClick = when {
                                entry.isDirectory -> {
                                    { currentDir = entry }
                                }
                                request.mode == LocalFilePickMode.SINGLE -> {
                                    { onPicked(listOf(entry)) }
                                }
                                request.mode == LocalFilePickMode.MULTIPLE -> {
                                    {
                                        if (isSelected) {
                                            selectedPaths.remove(entry.absolutePath)
                                        } else {
                                            selectedPaths.add(entry.absolutePath)
                                        }
                                    }
                                }
                                else -> null
                            },
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SmallTonalButton(
                    onClick = {
                        if (canGoUp) {
                            currentDir = currentDir.parentFile ?: root
                        }
                    },
                    enabled = canGoUp,
                    icon = Icons.AutoMirrored.Filled.ArrowBack,
                    text = stringResource(R.string.parent_folder),
                )
                Spacer(modifier = Modifier.weight(1f))
                SmallTonalButton(
                    onClick = onDismissRequest,
                    text = stringResource(R.string.cancel),
                )
                when (request.mode) {
                    LocalFilePickMode.MULTIPLE -> {
                        SmallTonalButton(
                            onClick = {
                                val picked = selectedPaths.map(::File).filter { it.isFile }
                                if (picked.isNotEmpty()) onPicked(picked)
                            },
                            enabled = selectedPaths.isNotEmpty(),
                            text = stringResource(
                                R.string.local_file_picker_confirm_count,
                                selectedPaths.size,
                            ),
                            contentColor = LegadoTheme.colorScheme.onPrimaryContainer,
                            containerColor = LegadoTheme.colorScheme.primaryContainer,
                        )
                    }
                    LocalFilePickMode.SAVE -> {
                        val trimmedName = fileName.trim()
                        val validName = trimmedName.isNotEmpty() &&
                                !trimmedName.contains('/') &&
                                !trimmedName.contains('\\') &&
                                trimmedName != "." && trimmedName != ".."
                        SmallTonalButton(
                            onClick = {
                                val target = File(currentDir, trimmedName)
                                if (target.exists()) {
                                    overwriteTarget = target
                                } else {
                                    onPicked(listOf(target))
                                }
                            },
                            enabled = validName,
                            text = stringResource(R.string.local_file_picker_save),
                            contentColor = LegadoTheme.colorScheme.onPrimaryContainer,
                            containerColor = LegadoTheme.colorScheme.primaryContainer,
                        )
                    }
                    LocalFilePickMode.SINGLE -> Unit
                }
            }
        }
    }

    AppAlertDialog(
        data = overwriteTarget,
        onDismissRequest = { overwriteTarget = null },
        title = stringResource(R.string.local_file_picker_overwrite_title),
        text = stringResource(
            R.string.local_file_picker_overwrite_message,
            overwriteTarget?.name.orEmpty(),
        ),
        confirmText = stringResource(R.string.ok),
        onConfirm = { target ->
            overwriteTarget = null
            onPicked(listOf(target))
        },
        dismissText = stringResource(R.string.cancel),
        onDismiss = { overwriteTarget = null },
    )
}

@Composable
private fun FileEntryRow(
    file: File,
    selectable: Boolean,
    checked: Boolean,
    showCheckbox: Boolean,
    onClick: (() -> Unit)?,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(
            imageVector = if (file.isDirectory) Icons.Default.Folder else Icons.Outlined.Description,
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = if (file.isDirectory) {
                LegadoTheme.colorScheme.primary
            } else {
                LegadoTheme.colorScheme.onSurfaceVariant
            },
        )
        Spacer(modifier = Modifier.width(12.dp))
        AppText(
            text = file.name,
            style = LegadoTheme.typography.bodyMedium,
            color = when {
                file.isDirectory -> LegadoTheme.colorScheme.onSurface
                selectable -> LegadoTheme.colorScheme.onSurface
                else -> LegadoTheme.colorScheme.onSurfaceVariant
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (showCheckbox) {
            Checkbox(
                checked = checked,
                onCheckedChange = { onClick?.invoke() },
            )
        } else if (file.isDirectory) {
            AppIcon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = LegadoTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
            )
        }
    }
}

internal fun listFilePickerEntries(
    dir: File,
    extensions: List<String>?,
    includeFiles: Boolean,
    showAllFilesInSaveMode: Boolean,
): List<File> {
    val children = runCatching { dir.listFiles() }.getOrNull().orEmpty()
    val dirs = ArrayList<File>()
    val files = ArrayList<File>()
    for (child in children) {
        if (child.name.startsWith(".")) continue
        if (child.isDirectory) {
            val path = child.absolutePath
            if (path.endsWith("/Android/data") || path.endsWith("/Android/obb")) continue
            dirs.add(child)
        } else if (includeFiles && child.matchesExtensions(extensions)) {
            files.add(child)
        } else if (!includeFiles && showAllFilesInSaveMode && child.matchesExtensions(extensions)) {
            // 保存模式：仅作为参考展示已有文件，不可点击
            files.add(child)
        }
    }
    dirs.sortBy { it.name.lowercase() }
    files.sortBy { it.name.lowercase() }
    return dirs + files
}

/** 判断文件扩展名是否匹配；[extensions] 为空或包含 "*" 时不限制 */
fun File.matchesExtensions(extensions: List<String>?): Boolean {
    if (extensions.isNullOrEmpty()) return true
    val ext = extension.lowercase()
    return extensions.any {
        val normalized = it.trim().trimStart('.').lowercase()
        normalized == "*" || normalized == ext
    }
}

/**
 * 非 Compose 页面（Activity / 传统弹窗）使用的应用内文件选择器：
 * 按真实路径浏览外部存储，支持按扩展名过滤，单选文件。
 */
fun showLocalFilePickerDialog(
    context: Context,
    startPath: String? = null,
    extensions: List<String>? = null,
    onPicked: (File) -> Unit,
    systemPicker: (() -> Unit)? = null,
) {
    if (!FilePickerMode.useLocalPicker && systemPicker != null) {
        systemPicker()
        return
    }
    ensureAllFilesAccess(
        context = context,
        rationaleRes = R.string.local_folder_picker_rationale,
        onGranted = {
            LocalFilePickerDialog(context, startPath, extensions, onPicked).show()
        },
        onDenied = { context.toastAllFilesAccessDenied() },
    )
}

private class LocalFilePickerDialog(
    private val context: Context,
    startPath: String?,
    private val extensions: List<String>?,
    private val onPicked: (File) -> Unit,
) {
    private val root = Environment.getExternalStorageDirectory()
    private var currentDir: File = resolveStartDir(context, startPath, root)
    private var entries: List<File> = emptyList()
    private val listView = android.widget.ListView(context)
    private val pathView = android.widget.TextView(context).apply { textSize = 13f }
    private lateinit var dialog: android.app.AlertDialog

    private val adapter = object : android.widget.BaseAdapter() {
        override fun getCount(): Int = entries.size
        override fun getItem(position: Int): Any = entries[position]
        override fun getItemId(position: Int): Long = position.toLong()
        override fun getView(
            position: Int,
            convertView: android.view.View?,
            parent: android.view.ViewGroup,
        ): android.view.View {
            val view = (convertView as? android.widget.TextView) ?: android.widget.TextView(context).apply {
                setPadding(32, 28, 32, 28)
                textSize = 16f
            }
            val entry = entries[position]
            view.text = if (entry.isDirectory) "${entry.name}/" else entry.name
            return view
        }
    }

    fun show() {
        val container = android.widget.LinearLayout(context).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(40, 24, 40, 0)
        }
        container.addView(pathView)
        container.addView(
            listView,
            android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f,
            ),
        )
        listView.adapter = adapter
        listView.setOnItemClickListener { _, _, position, _ ->
            val entry = entries.getOrNull(position) ?: return@setOnItemClickListener
            if (entry.isDirectory) {
                currentDir = entry
                refresh()
            } else {
                onPicked(entry)
                dialog.dismiss()
            }
        }
        dialog = android.app.AlertDialog.Builder(context)
            .setTitle(R.string.local_file_picker_title)
            .setView(container)
            .setNeutralButton(R.string.parent_folder, null)
            .setNegativeButton(R.string.cancel, null)
            .create()
        dialog.show()
        dialog.getButton(android.app.AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
            if (currentDir.absolutePath != root.absolutePath) {
                currentDir = currentDir.parentFile ?: root
                refresh()
            }
        }
        refresh()
    }

    private fun refresh() {
        val relative = currentDir.relativeTo(root).path
            .split(File.separatorChar)
            .filter { it.isNotBlank() }
        pathView.text = buildString {
            append(context.getString(R.string.internal_storage))
            relative.forEach { append(" / ").append(it) }
        }
        dialog.getButton(android.app.AlertDialog.BUTTON_NEUTRAL).isEnabled =
            currentDir.absolutePath != root.absolutePath
        entries = listFilePickerEntries(
            dir = currentDir,
            extensions = extensions,
            includeFiles = true,
            showAllFilesInSaveMode = false,
        )
        adapter.notifyDataSetChanged()
        listView.setSelection(0)
    }
}
