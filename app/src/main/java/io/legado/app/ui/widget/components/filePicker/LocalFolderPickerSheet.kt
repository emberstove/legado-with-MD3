package io.legado.app.ui.widget.components.filePicker

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.core.content.ContextCompat
import io.legado.app.R
import io.legado.app.constant.AppPattern
import io.legado.app.lib.permission.Permissions
import io.legado.app.lib.permission.PermissionsCompat
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.widget.components.button.series.SmallTonalButton
import io.legado.app.ui.widget.components.icon.AppIcon
import io.legado.app.ui.widget.components.modalBottomSheet.AppModalBottomSheet
import io.legado.app.ui.widget.components.modalBottomSheet.MochiSheetLayout
import io.legado.app.ui.widget.components.text.AppText
import io.legado.app.utils.RealPathUtil
import io.legado.app.utils.toastOnUi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 检查并申请“所有文件访问权限”（Android 11+ 为 MANAGE_EXTERNAL_STORAGE）。
 *
 * 系统文件夹选择器（SAF）在 Android 11+ 上不允许选择内部存储根目录、Download 根目录，
 * 也打不开 Android/data；拿到该权限后应用可以按真实路径浏览 /storage/emulated/0 下的
 * 普通目录（Android/data、Android/obb 除外）。
 */
fun ensureAllFilesAccess(
    context: Context,
    rationaleRes: Int,
    onGranted: () -> Unit,
    onDenied: () -> Unit = {},
) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        if (Environment.isExternalStorageManager()) {
            onGranted()
            return
        }
    } else {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_EXTERNAL_STORAGE,
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            onGranted()
            return
        }
    }
    PermissionsCompat.Builder()
        .addPermissions(*Permissions.Group.STORAGE)
        .rationale(rationaleRes)
        .onGranted { onGranted() }
        .onDenied { onDenied() }
        .request()
}

/**
 * 应用内文件夹选择器：直接按文件系统路径浏览外部存储，不经过系统 SAF 选择器。
 * 选择结果以 file:// 目录 URI 返回，调用方把它当作普通目录根即可。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocalFolderPickerSheet(
    show: Boolean,
    onDismissRequest: () -> Unit,
    startPath: String? = null,
    onFolderSelected: (File) -> Unit,
) {
    if (!show) return
    val context = LocalContext.current
    val root = remember { Environment.getExternalStorageDirectory() }
    var currentDir by remember(show, startPath) {
        mutableStateOf(resolveStartDir(context, startPath, root))
    }
    var entries by remember { mutableStateOf<List<File>>(emptyList()) }
    // 每个目录单独一份 LazyListState，切目录自动回到顶部；不能复用一份再 scrollToItem，
    // 空目录时 LazyColumn 未挂载，scrollToItem 会挂起等待首次布局导致列表永远为空。
    val listState = remember(currentDir) { LazyListState() }

    LaunchedEffect(currentDir) {
        entries = withContext(Dispatchers.IO) { listFolderEntries(currentDir) }
    }

    val relativeSegments = remember(currentDir) {
        currentDir.relativeTo(root).path
            .split(File.separatorChar)
            .filter { it.isNotBlank() }
    }
    val canGoUp = currentDir.absolutePath != root.absolutePath &&
            currentDir.absolutePath.startsWith(root.absolutePath)

    AppModalBottomSheet(
        show = show,
        onDismissRequest = onDismissRequest,
        title = stringResource(R.string.local_folder_picker_title),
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

            if (entries.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(160.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    AppText(
                        text = stringResource(R.string.local_folder_picker_empty),
                        style = LegadoTheme.typography.bodySmall,
                        color = LegadoTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 380.dp)
                        .padding(horizontal = 8.dp),
                ) {
                    items(entries, key = { it.absolutePath }) { entry ->
                        FolderEntryRow(
                            file = entry,
                            onClick = if (entry.isDirectory) {
                                { currentDir = entry }
                            } else {
                                null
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
                SmallTonalButton(
                    onClick = { onFolderSelected(currentDir) },
                    text = stringResource(R.string.select_current_folder),
                    contentColor = LegadoTheme.colorScheme.onPrimaryContainer,
                    containerColor = LegadoTheme.colorScheme.primaryContainer,
                )
            }
        }
    }
}

@Composable
private fun BreadcrumbItem(
    text: String,
    isLast: Boolean,
    onClick: () -> Unit,
) {
    AppText(
        text = text,
        style = LegadoTheme.typography.labelMedium,
        color = if (isLast) {
            LegadoTheme.colorScheme.primary
        } else {
            LegadoTheme.colorScheme.onSurfaceVariant
        },
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .clip(MaterialTheme.shapes.small)
            .then(if (isLast) Modifier else Modifier.clickable(onClick = onClick))
            .padding(horizontal = 6.dp, vertical = 4.dp),
    )
}

@Composable
private fun FolderEntryRow(
    file: File,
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
            color = if (file.isDirectory) {
                LegadoTheme.colorScheme.onSurface
            } else {
                LegadoTheme.colorScheme.onSurfaceVariant
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (file.isDirectory) {
            AppIcon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = LegadoTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
            )
        }
    }
}

private fun resolveStartDir(context: Context, startPath: String?, root: File): File {
    val raw = startPath?.trim().orEmpty()
    if (raw.isEmpty()) return root
    val candidate = runCatching {
        when {
            raw.startsWith("content://") -> RealPathUtil.getTreePath(Uri.parse(raw))
                ?: RealPathUtil.getPath(context, Uri.parse(raw))
            raw.startsWith("file://") -> Uri.parse(raw).path
            else -> raw
        }?.let(::File)
    }.getOrNull()
    return if (candidate != null &&
        candidate.isDirectory &&
        candidate.absolutePath.startsWith(root.absolutePath)
    ) {
        candidate
    } else {
        root
    }
}

private fun listFolderEntries(dir: File): List<File> {
    val children = runCatching { dir.listFiles() }.getOrNull().orEmpty()
    val dirs = ArrayList<File>()
    val files = ArrayList<File>()
    for (child in children) {
        if (child.name.startsWith(".")) continue
        if (child.isDirectory) {
            // Android 11+ 即使有“所有文件访问权限”也读不到这两个目录，避免死胡同
            val path = child.absolutePath
            if (path.endsWith("/Android/data") || path.endsWith("/Android/obb")) continue
            dirs.add(child)
        } else if (child.name.matches(AppPattern.bookFileRegex) ||
            child.name.matches(AppPattern.archiveFileRegex)
        ) {
            files.add(child)
        }
    }
    dirs.sortBy { it.name.lowercase() }
    files.sortBy { it.name.lowercase() }
    return dirs + files
}

/**
 * 系统文件夹选择器的起始位置：优先用已保存的 content tree URI；否则指向内部存储根目录。
 * 不传初始位置时 DocumentsUI 会停在上次记住的位置（可能正是 Android/data 下的空目录），
 * 导致看起来“系统选择器什么都打不开”。
 */
fun systemFolderPickerInitialUri(saved: String?): Uri? {
    val parsed = saved?.let { runCatching { Uri.parse(it) }.getOrNull() }
    if (parsed != null && parsed.scheme == "content") return parsed
    val root = Environment.getExternalStorageDirectory().absolutePath
    val path = when {
        parsed != null && parsed.scheme == "file" -> parsed.path
        saved != null && saved.startsWith("/") -> saved
        else -> null
    }
    val docId = if (path != null && path.startsWith(root)) {
        val relative = path.removePrefix(root).trim('/')
        if (relative.isEmpty()) "primary:" else "primary:$relative"
    } else {
        "primary:"
    }
    return runCatching {
        DocumentsContract.buildDocumentUri(
            "com.android.externalstorage.documents",
            docId
        )
    }.getOrNull()
}

/** 权限被拒时给出可操作提示，避免用户停留在空的文件夹选择器里。 */
fun Context.toastAllFilesAccessDenied() {
    toastOnUi(R.string.local_folder_picker_permission_denied)
}
