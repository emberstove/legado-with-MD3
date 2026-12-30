package io.legado.app.ui.config.themeManage

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.legado.app.R
import io.legado.app.help.config.ThemePackageManager
import io.legado.app.ui.widget.components.filePicker.LocalFilePickerHost
import io.legado.app.ui.widget.components.filePicker.rememberLocalFilePicker
import io.legado.app.utils.toastOnUi
import kotlinx.coroutines.flow.collectLatest
import org.koin.androidx.compose.koinViewModel

@Composable
fun ThemeManageRouteScreen(
    onBackClick: () -> Unit,
    viewModel: ThemeManageViewModel = koinViewModel(),
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val filePicker = rememberLocalFilePicker()

    LaunchedEffect(Unit) {
        viewModel.effects.collectLatest { effect ->
            when (effect) {
                is ThemeManageEffect.OpenExportDocument -> {
                    val target = effect.theme
                    val name = target?.name ?: "materado_theme_${System.currentTimeMillis()}"
                    filePicker.saveFile(suggestedName = "$name.${ThemePackageManager.FILE_EXTENSION}") { file ->
                        viewModel.onIntent(
                            ThemeManageIntent.ExportPackage(
                                uri = Uri.fromFile(file).toString(),
                                themeName = target?.name,
                                themeData = target?.data,
                                savedTheme = target,
                            )
                        )
                    }
                }
                ThemeManageEffect.OpenImportPackage -> filePicker.pickFile(
                    extensions = listOf("zip"),
                ) { file ->
                    viewModel.onIntent(ThemeManageIntent.ImportPackage(Uri.fromFile(file).toString()))
                }
                ThemeManageEffect.OpenImportLegacyJson -> filePicker.pickFile(
                    extensions = listOf("json"),
                ) { file ->
                    viewModel.onIntent(ThemeManageIntent.ImportLegacyJson(Uri.fromFile(file).toString()))
                }
                is ThemeManageEffect.LegacyMigrationFinished -> {
                    val message = if (effect.failedCount == 0) {
                        context.getString(R.string.theme_manage_migrate_success, effect.migratedCount)
                    } else {
                        context.getString(
                            R.string.theme_manage_migrate_partial,
                            effect.migratedCount,
                            effect.failedCount,
                        )
                    }
                    context.toastOnUi(message)
                }
                is ThemeManageEffect.ShowResult -> {
                    val message = buildString {
                        append(context.getString(effect.messageRes))
                        effect.detail?.takeIf(String::isNotBlank)?.let {
                            append('\n')
                            append(it)
                        }
                    }
                    context.toastOnUi(message)
                }
            }
        }
    }

    ThemeManageScreen(
        state = state,
        onIntent = viewModel::onIntent,
        onBackClick = onBackClick,
    )
    LocalFilePickerHost(filePicker)
}
