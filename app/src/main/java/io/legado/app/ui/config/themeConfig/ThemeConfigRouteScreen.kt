package io.legado.app.ui.config.themeConfig

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.legado.app.constant.EventBus
import io.legado.app.help.LauncherIconHelp
import io.legado.app.help.config.ThemeConfigStore
import io.legado.app.ui.widget.components.filePicker.LocalFilePickerHost
import io.legado.app.ui.widget.components.filePicker.LocalFolderPickerHost
import io.legado.app.ui.widget.components.filePicker.rememberLocalFilePicker
import io.legado.app.ui.widget.components.filePicker.rememberLocalFolderPicker
import io.legado.app.utils.MD5Utils
import io.legado.app.utils.postEvent
import io.legado.app.utils.toastOnUi
import kotlinx.coroutines.flow.collectLatest
import org.koin.androidx.compose.koinViewModel
import java.io.File

@Composable
fun ThemeConfigRouteScreen(
    onBackClick: () -> Unit,
    onNavigateToCustomTheme: () -> Unit,
    onNavigateToThemeManage: () -> Unit,
    viewModel: ThemeConfigViewModel = koinViewModel(),
    useNavigationRail: Boolean = false,
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val folderPicker = rememberLocalFolderPicker()
    val filePicker = rememberLocalFilePicker()

    LaunchedEffect(Unit) {
        viewModel.effects.collectLatest { effect ->
            when (effect) {
                ThemeConfigEffect.ApplyDayNight -> ThemeConfigStore.applyDayNightLive()
                ThemeConfigEffect.NotifyMain -> postEvent(EventBus.NOTIFY_MAIN, true)
                is ThemeConfigEffect.ChangeLauncherIcon ->
                    LauncherIconHelp.changeIcon(effect.value)
                ThemeConfigEffect.OpenFontFolder -> folderPicker.launch(state.fontFolder) { dir ->
                    viewModel.onIntent(
                        ThemeConfigIntent.SetFontFolder(Uri.fromFile(dir).toString())
                    )
                }
                is ThemeConfigEffect.OpenNavigationIcon -> {
                    val destination = effect.destination
                    filePicker.pickFile(extensions = themeImageExtensions) { picked ->
                        runCatching {
                            val iconDir = File(context.filesDir, "nav_icons").apply { mkdirs() }
                            // 以内容摘要命名：同一张图重复选择命中同一路径，不同图片路径不同，
                            // 避免覆盖固定文件名导致 Coil 缓存到旧图、修改后无法即时生效。
                            val digest = picked.inputStream().use(MD5Utils::md5Encode)
                            val destinationFile = File(iconDir, "$digest.png")
                            if (!destinationFile.exists()) {
                                picked.inputStream().use { stream ->
                                    destinationFile.outputStream().use(stream::copyTo)
                                }
                            }
                            viewModel.onIntent(
                                ThemeConfigIntent.SelectNavigationIcon(
                                    destination = destination,
                                    path = destinationFile.absolutePath,
                                )
                            )
                        }
                    }
                }
                is ThemeConfigEffect.OpenBackgroundImage -> {
                    val dark = effect.dark
                    filePicker.pickFile(extensions = themeImageExtensions) { picked ->
                        viewModel.onIntent(
                            ThemeConfigIntent.SelectBackground(
                                Uri.fromFile(picked).toString(),
                                dark,
                            )
                        )
                    }
                }
                is ThemeConfigEffect.OpenContainerBackgroundImage -> {
                    val target = effect.target
                    val dark = effect.dark
                    filePicker.pickFile(extensions = themeImageExtensions) { picked ->
                        viewModel.onIntent(
                            ThemeConfigIntent.SelectContainerBackground(
                                target,
                                dark,
                                Uri.fromFile(picked).toString(),
                            )
                        )
                    }
                }
                is ThemeConfigEffect.ShowToast -> context.toastOnUi(effect.stringRes)
            }
        }
    }

    ThemeConfigScreen(
        state = state,
        onIntent = viewModel::onIntent,
        onBackClick = onBackClick,
        onNavigateToCustomTheme = onNavigateToCustomTheme,
        onNavigateToThemeManage = onNavigateToThemeManage,
        useNavigationRail = useNavigationRail,
    )
    LocalFolderPickerHost(folderPicker)
    LocalFilePickerHost(filePicker)
}

private val themeImageExtensions = listOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "avif")
