package io.legado.app.feature.bookexport

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Upload
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.legado.app.R
import io.legado.app.domain.gateway.BookExportSettingsGateway
import io.legado.app.domain.model.settings.BookExportSettings
import io.legado.app.ui.widget.components.filePicker.LocalFolderPickerHost
import io.legado.app.ui.widget.components.filePicker.rememberLocalFolderPicker
import io.legado.app.utils.ACache
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/**
 * 「在线书转为本地书」的入口弹层：直接复用书架书籍导出的设置页与导出目录，
 * 仅保留 TXT 相关设置，确认按钮文案改为「转化为本地书」。
 * 确认后的入库、替换章节、删除原在线书逻辑仍由转化流程自己处理。
 */
@Composable
fun ConvertToLocalBookSheet(
    show: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    bookExportSettingsGateway: BookExportSettingsGateway = koinInject(),
) {
    val settings by bookExportSettingsGateway.settings
        .collectAsStateWithLifecycle(initialValue = BookExportSettings())
    val scope = rememberCoroutineScope()
    val folderPicker = rememberLocalFolderPicker()
    var folderPath by remember(show) {
        mutableStateOf(ACache.get().getAsString(BOOK_EXPORT_PATH_KEY))
    }
    LocalFolderPickerHost(folderPicker)

    BookExportSettingsSheet(
        show = show,
        onDismissRequest = onDismiss,
        books = emptyList(),
        config = settings,
        onConfigChange = { newConfig ->
            scope.launch { bookExportSettingsGateway.update { newConfig } }
        },
        folderPath = folderPath,
        onPickFolder = {
            folderPicker.launch(startPath = folderPath) { dir ->
                val path = dir.absolutePath
                ACache.get().put(BOOK_EXPORT_PATH_KEY, path)
                folderPath = path
            }
        },
        onExport = onConfirm,
        title = stringResource(R.string.convert_to_local_book),
        settingsTitle = "导出设置",
        exportText = stringResource(R.string.convert_to_local_book),
        exportIcon = Icons.Default.Upload,
        options = BookExportOption.TXT_ONLY,
        initialShowSettings = true,
        showBookList = false,
        forceTextOptions = true,
    )
}
