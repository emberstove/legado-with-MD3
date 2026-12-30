package io.legado.app.feature.bookexport

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.legado.app.R
import io.legado.app.data.entities.Book
import io.legado.app.domain.model.manga.MangaExportFormat
import io.legado.app.domain.model.settings.BookExportSettings
import io.legado.app.help.book.isImage
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.widget.components.AppTextField
import io.legado.app.ui.widget.components.alert.AppAlertDialog
import io.legado.app.ui.widget.components.button.series.MediumTonalButton
import io.legado.app.ui.widget.components.modalBottomSheet.AppModalBottomSheet
import io.legado.app.ui.widget.components.modalBottomSheet.SheetAction
import io.legado.app.ui.widget.components.settingItem.TinyClickableSettingItem
import io.legado.app.ui.widget.components.settingItem.TinyDropdownSettingItem
import io.legado.app.ui.widget.components.settingItem.TinySwitchSettingItem
import io.legado.app.ui.widget.components.text.AppText

/** 书架书籍导出与「转为本地书」共用的导出目录缓存键 */
const val BOOK_EXPORT_PATH_KEY = "exportBookPath"

/** 导出设置页中可单独开启/隐藏的配置项，供书架导出与「转为本地书」共用。 */
enum class BookExportOption {
    Format,
    Charset,
    CustomCharset,
    Folder,
    FileName,
    UseReplace,
    CustomExport,
    ChapterName,
    WebDav,
    PictureFile,
    ParallelExport,
    MangaFormat;

    companion object {
        val ALL: Set<BookExportOption> = entries.toSet()

        /** 「转为本地书」仅需 TXT 相关设置：不导出 epub、WebDav、插图或自定义 epub。 */
        val TXT_ONLY: Set<BookExportOption> = setOf(
            Charset,
            CustomCharset,
            Folder,
            FileName,
            UseReplace,
            ChapterName,
            ParallelExport,
        )
    }
}

/**
 * 书架「书籍导出」与「在线书转为本地书」共用的导出设置底部弹层。
 * 两种流程共用同一套导出目录、文件名模板、编码、替换净化等设置；
 * 差异仅由 [options]、[title]、[exportText] 与确认后的回调决定。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookExportSettingsSheet(
    show: Boolean,
    onDismissRequest: () -> Unit,
    books: List<Book>,
    config: BookExportSettings,
    onConfigChange: (BookExportSettings) -> Unit,
    folderPath: String?,
    onPickFolder: () -> Unit,
    onExport: () -> Unit,
    title: String = stringResource(R.string.export),
    settingsTitle: String = stringResource(R.string.export_settings_title),
    exportText: String = stringResource(R.string.export),
    exportIcon: ImageVector = Icons.Default.Upload,
    options: Set<BookExportOption> = BookExportOption.ALL,
    initialShowSettings: Boolean = false,
    /** 为 true 时常驻设置列表，隐藏左上角切换按钮，由 [endSheetAction] 直接确认。 */
    inlineSettingsOnly: Boolean = false,
    endSheetAction: SheetAction? = null,
    showBookList: Boolean = true,
    forceTextOptions: Boolean = false,
) {
    var showSettings by remember(show) { mutableStateOf(initialShowSettings) }
    var showExportFileNameDialog by remember { mutableStateOf(false) }
    var showCharsetDialog by remember { mutableStateOf(false) }
    var exportFileNameInput by remember { mutableStateOf(config.bookExportFileName.orEmpty()) }
    var exportCharsetInput by remember { mutableStateOf(config.exportCharset) }

    LaunchedEffect(show) {
        if (!show) {
            showSettings = initialShowSettings
            showExportFileNameDialog = false
            showCharsetDialog = false
        }
    }

    val exportTypes = remember { arrayListOf("txt", "epub") }
    val commonCharsets = remember { listOf("UTF-8", "GBK", "GB2312", "GB18030", "Big5", "UTF-16") }
    val exportFolderText = stringResource(R.string.export_folder)
    val exportFileNameText = stringResource(R.string.export_file_name)
    val exportFileNameHintText = stringResource(R.string.export_file_name_template_hint)
    val exportFileNameHelpText = stringResource(R.string.export_file_name_template_help)

    val hasTextBooks = remember(books, forceTextOptions) {
        forceTextOptions || books.any { !it.isImage }
    }
    val hasMangaBooks = remember(books) { books.any { it.isImage } }
    val showingSettings = inlineSettingsOnly || showSettings
    val hasSettings = options.contains(BookExportOption.Folder) ||
            options.contains(BookExportOption.FileName) ||
            options.contains(BookExportOption.MangaFormat) ||
            (hasTextBooks && options.any {
                it != BookExportOption.Folder && it != BookExportOption.FileName &&
                        it != BookExportOption.MangaFormat
            })

    AppModalBottomSheet(
        show = show,
        onDismissRequest = {
            showSettings = initialShowSettings
            onDismissRequest()
        },
        title = if (showingSettings) settingsTitle else title,
        startSheetAction = if (hasSettings && !inlineSettingsOnly) {
            SheetAction(
                onClick = { showSettings = !showSettings },
                icon = if (showSettings) Icons.Default.Upload else Icons.Default.Settings,
                contentDescription = if (showSettings) title else settingsTitle,
            )
        } else null,
        endSheetAction = endSheetAction,
    ) {
        AnimatedContent(
            targetState = showingSettings,
            transitionSpec = {
                fadeIn() togetherWith fadeOut() using SizeTransform(clip = false)
            },
            label = "ExportSheetPage",
        ) { settings ->
            if (settings) {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (hasTextBooks && options.contains(BookExportOption.Format)) {
                        item {
                            TinyDropdownSettingItem(
                                title = stringResource(R.string.export_type),
                                selectedValue = config.exportType.toString(),
                                displayEntries = exportTypes.toTypedArray(),
                                entryValues = exportTypes.indices.map(Int::toString).toTypedArray(),
                                onValueChange = { type ->
                                    onConfigChange(config.copy(exportType = type.toInt()))
                                },
                            )
                        }
                    }
                    if (hasTextBooks && options.contains(BookExportOption.Charset)) {
                        item {
                            TinyDropdownSettingItem(
                                title = stringResource(R.string.export_charset),
                                selectedValue = config.exportCharset,
                                displayEntries = commonCharsets.toTypedArray(),
                                entryValues = commonCharsets.toTypedArray(),
                                onValueChange = { charset ->
                                    onConfigChange(config.copy(exportCharset = charset))
                                },
                            )
                        }
                    }
                    if (hasTextBooks && options.contains(BookExportOption.CustomCharset)) {
                        item {
                            TinyClickableSettingItem(
                                title = stringResource(R.string.custom_charset),
                                description = config.exportCharset,
                                onClick = {
                                    exportCharsetInput = config.exportCharset
                                    showCharsetDialog = true
                                },
                            )
                        }
                    }
                    if (options.contains(BookExportOption.Folder)) {
                        item {
                            TinyClickableSettingItem(
                                title = exportFolderText,
                                description = folderPath ?: stringResource(R.string.not_selected),
                                onClick = onPickFolder,
                            )
                        }
                    }
                    if (options.contains(BookExportOption.FileName)) {
                        item {
                            TinyClickableSettingItem(
                                title = exportFileNameText,
                                description = config.bookExportFileName.orEmpty(),
                                onClick = {
                                    exportFileNameInput = config.bookExportFileName.orEmpty()
                                    showExportFileNameDialog = true
                                },
                            )
                        }
                    }
                    if (hasTextBooks && options.contains(BookExportOption.UseReplace)) {
                        item {
                            TinySwitchSettingItem(
                                title = stringResource(R.string.replace_purify),
                                checked = config.exportUseReplace,
                                onCheckedChange = {
                                    onConfigChange(config.copy(exportUseReplace = it))
                                },
                            )
                        }
                    }
                    if (hasTextBooks && options.contains(BookExportOption.CustomExport)) {
                        item {
                            TinySwitchSettingItem(
                                title = stringResource(R.string.custom_export),
                                checked = config.enableCustomExport,
                                onCheckedChange = {
                                    onConfigChange(config.copy(enableCustomExport = it))
                                },
                            )
                        }
                    }
                    if (hasTextBooks && options.contains(BookExportOption.ChapterName)) {
                        item {
                            TinySwitchSettingItem(
                                title = stringResource(R.string.export_include_chapter_name),
                                checked = !config.exportNoChapterName,
                                onCheckedChange = {
                                    onConfigChange(config.copy(exportNoChapterName = !it))
                                },
                            )
                        }
                    }
                    if (hasTextBooks && options.contains(BookExportOption.WebDav)) {
                        item {
                            TinySwitchSettingItem(
                                title = stringResource(R.string.export_to_web_dav),
                                checked = config.exportToWebDav,
                                onCheckedChange = {
                                    onConfigChange(config.copy(exportToWebDav = it))
                                },
                            )
                        }
                    }
                    if (hasTextBooks && options.contains(BookExportOption.PictureFile)) {
                        item {
                            TinySwitchSettingItem(
                                title = stringResource(R.string.export_picture_file),
                                checked = config.exportPictureFile,
                                onCheckedChange = {
                                    onConfigChange(config.copy(exportPictureFile = it))
                                },
                            )
                        }
                    }
                    if (hasTextBooks && options.contains(BookExportOption.ParallelExport)) {
                        item {
                            TinySwitchSettingItem(
                                title = stringResource(R.string.parallel_export_book),
                                checked = config.parallelExportBook,
                                onCheckedChange = {
                                    onConfigChange(config.copy(parallelExportBook = it))
                                },
                            )
                        }
                    }
                    if (hasMangaBooks && options.contains(BookExportOption.MangaFormat)) {
                        item {
                            TinyDropdownSettingItem(
                                title = stringResource(R.string.feature_manga_export_format),
                                selectedValue = config.mangaExportFormat.value,
                                displayEntries = arrayOf(
                                    stringResource(R.string.feature_manga_export_folder),
                                    stringResource(R.string.feature_manga_export_cbz),
                                ),
                                entryValues = arrayOf(
                                    MangaExportFormat.Folder.value,
                                    MangaExportFormat.Cbz.value,
                                ),
                                onValueChange = { value ->
                                    onConfigChange(
                                        config.copy(
                                            mangaExportFormat = MangaExportFormat.fromValue(value),
                                        ),
                                    )
                                },
                            )
                        }
                    }
                }
            } else {
                Column(modifier = Modifier.fillMaxWidth()) {
                    if (hasMangaBooks && options.contains(BookExportOption.MangaFormat)) {
                        AppText(
                            text = stringResource(R.string.feature_manga_export_cached_only),
                            style = LegadoTheme.typography.bodySmall,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                    }
                    if (showBookList) {
                        AppText(
                            text = stringResource(R.string.export_books_count, books.size),
                            style = LegadoTheme.typography.titleSmallEmphasized,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            items(books.size, key = { books[it].bookUrl }) { index ->
                                val book = books[index]
                                AppText(
                                    text = book.name,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 8.dp),
                                )
                            }
                        }
                    }
                    MediumTonalButton(
                        onClick = onExport,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp),
                        icon = exportIcon,
                        text = exportText,
                    )
                }
            }
        }
    }

    AppAlertDialog(
        show = showExportFileNameDialog,
        onDismissRequest = { showExportFileNameDialog = false },
        title = stringResource(R.string.export_file_name),
        content = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AppText(text = exportFileNameHelpText)
                AppTextField(
                    value = exportFileNameInput,
                    onValueChange = { exportFileNameInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = exportFileNameText,
                    placeholder = { AppText(exportFileNameHintText) },
                    placeholderText = exportFileNameHintText,
                )
            }
        },
        confirmText = stringResource(android.R.string.ok),
        onConfirm = {
            onConfigChange(config.copy(bookExportFileName = exportFileNameInput))
            showExportFileNameDialog = false
        },
        dismissText = stringResource(android.R.string.cancel),
        onDismiss = { showExportFileNameDialog = false },
    )

    AppAlertDialog(
        show = showCharsetDialog,
        onDismissRequest = { showCharsetDialog = false },
        title = stringResource(R.string.set_charset),
        content = {
            AppTextField(
                value = exportCharsetInput,
                onValueChange = { exportCharsetInput = it },
                modifier = Modifier.fillMaxWidth(),
                label = stringResource(R.string.set_charset),
            )
        },
        confirmText = stringResource(android.R.string.ok),
        onConfirm = {
            onConfigChange(config.copy(exportCharset = exportCharsetInput.ifBlank { "UTF-8" }))
            showCharsetDialog = false
        },
        dismissText = stringResource(android.R.string.cancel),
        onDismiss = { showCharsetDialog = false },
    )
}
