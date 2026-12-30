package io.legado.app.ui.widget.components.filePicker

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.legado.app.R
import io.legado.app.ui.widget.components.modalBottomSheet.OptionCard
import io.legado.app.ui.widget.components.modalBottomSheet.OptionSheet

enum class FilePickerSheetMode {
    DIR, FILE, EXPORT
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilePickerSheet(
    show: Boolean,
    onDismissRequest: () -> Unit,
    title: String = stringResource(R.string.select_operation),
    onSelectLocalDir: (() -> Unit)? = null,
    onSelectFile: ((List<String>) -> Unit)? = null,
    onSelectFiles: ((List<String>) -> Unit)? = null,
    onManualInput: (() -> Unit)? = null,
    onUpload: (() -> Unit)? = null,
    allowExtensions: Array<String>? = null,
) {
    OptionSheet(
        show = show,
        onDismissRequest = onDismissRequest,
        title = title
    ) {
        val useLocalPicker = FilePickerMode.useLocalPicker

        onSelectLocalDir?.let {
            OptionCard(
                icon = Icons.Default.FolderOpen,
                text = stringResource(
                    if (useLocalPicker) R.string.local_folder_picker else R.string.sys_folder_picker,
                ),
                onClick = it
            )
        }

        onSelectFile?.let {
            OptionCard(
                icon = Icons.AutoMirrored.Filled.InsertDriveFile,
                text = stringResource(
                    if (useLocalPicker) R.string.local_file_picker else R.string.sys_file_picker,
                ),
                onClick = { it(extensionsOf(allowExtensions)) }
            )
        }

        onSelectFiles?.let {
            OptionCard(
                icon = Icons.AutoMirrored.Filled.InsertDriveFile,
                text = stringResource(
                    if (useLocalPicker) R.string.local_file_picker_multi else R.string.sys_file_picker_multi,
                ),
                onClick = { it(extensionsOf(allowExtensions)) }
            )
        }

        onManualInput?.let {
            OptionCard(
                icon = Icons.Default.EditNote,
                text = stringResource(R.string.manual_input),
                onClick = it
            )
        }

        onUpload?.let {
            OptionCard(
                icon = Icons.Default.CloudUpload,
                text = stringResource(R.string.upload_url),
                onClick = it
            )
        }
    }
}

/** 把 [allowExtensions] 规整为应用内选择器使用的扩展名列表（空表示不限制） */
private fun extensionsOf(allowExtensions: Array<String>?): List<String> {
    if (allowExtensions.isNullOrEmpty()) return emptyList()
    return allowExtensions.map { it.trim().trimStart('.').lowercase() }
}
