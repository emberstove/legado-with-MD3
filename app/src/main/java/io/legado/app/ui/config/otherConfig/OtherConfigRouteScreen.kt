package io.legado.app.ui.config.otherConfig

import android.app.Activity
import android.net.Uri
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.legado.app.R
import io.legado.app.feature.bookexport.BOOK_EXPORT_PATH_KEY
import io.legado.app.utils.ACache
import io.legado.app.service.WebService
import io.legado.app.ui.widget.components.alert.AppAlertDialog
import io.legado.app.ui.widget.components.filePicker.FilePickerSheet
import io.legado.app.ui.widget.components.filePicker.LocalFolderPickerHost
import io.legado.app.ui.widget.components.filePicker.rememberLocalFolderPicker
import io.legado.app.utils.BatteryOptimizationUtils
import io.legado.app.utils.restart
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import org.koin.androidx.compose.koinViewModel

@Composable
fun OtherConfigRouteScreen(
    onBackClick: () -> Unit,
    viewModel: OtherConfigViewModel = koinViewModel(),
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val state = viewModel.uiState.collectAsStateWithLifecycle().value

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.onIntent(OtherConfigIntent.RefreshBatteryStatus)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val folderPicker = rememberLocalFolderPicker()

    LaunchedEffect(viewModel, context) {
        viewModel.effects.collectLatest { effect ->
            when (effect) {
                OtherConfigEffect.OpenSystemDirectory -> folderPicker.launch(
                    startPath = state.defaultBookTreeUri,
                ) { dir ->
                    viewModel.onIntent(
                        OtherConfigIntent.DefaultBookTreeUriChanged(Uri.fromFile(dir).toString())
                    )
                }
                OtherConfigEffect.OpenTxtArchiveSystemDirectory -> folderPicker.launch(
                    startPath = state.txtArchiveTreeUri,
                ) { dir ->
                    viewModel.onIntent(
                        OtherConfigIntent.TxtArchiveTreeUriChanged(Uri.fromFile(dir).toString())
                    )
                    viewModel.onIntent(OtherConfigIntent.TxtArchiveEnabledChanged(true))
                }
                OtherConfigEffect.OpenConvertToLocalBookDirectory -> folderPicker.launch(
                    startPath = ACache.get().getAsString(BOOK_EXPORT_PATH_KEY),
                ) { dir ->
                    ACache.get().put(BOOK_EXPORT_PATH_KEY, dir.absolutePath)
                }
                OtherConfigEffect.RestartWebService -> {
                    if (WebService.isRun) {
                        WebService.stop(context)
                        WebService.start(context)
                    }
                }
                OtherConfigEffect.RestartApp -> {
                    delay(RESTART_DELAY_MILLIS)
                    context.restart()
                }
            }
        }
    }

    val pendingMessage = state.pendingMessages.firstOrNull()
    LaunchedEffect(pendingMessage?.id, context) {
        val message = pendingMessage ?: return@LaunchedEffect
        if (message.resId != null) {
            Toast.makeText(context, message.resId, Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(context, message.text.orEmpty(), Toast.LENGTH_SHORT).show()
        }
        viewModel.onIntent(OtherConfigIntent.MessageShown(message.id))
    }

    OtherConfigScreen(
        state = state,
        onIntent = viewModel::onIntent,
        onBackClick = onBackClick,
    )

    FilePickerSheet(
        show = state.activeOverlay == OtherConfigOverlay.FilePicker,
        onDismissRequest = { viewModel.onIntent(OtherConfigIntent.DismissOverlay) },
        onSelectLocalDir = {
            viewModel.onIntent(OtherConfigIntent.DismissOverlay)
            viewModel.onIntent(OtherConfigIntent.RequestSystemDirectory)
        },
    )

    FilePickerSheet(
        show = state.activeOverlay == OtherConfigOverlay.TxtArchiveFilePicker,
        onDismissRequest = { viewModel.onIntent(OtherConfigIntent.DismissOverlay) },
        onSelectLocalDir = {
            viewModel.onIntent(OtherConfigIntent.DismissOverlay)
            viewModel.onIntent(OtherConfigIntent.RequestTxtArchiveDirectory)
        },
    )

    FilePickerSheet(
        show = state.activeOverlay == OtherConfigOverlay.ConvertToLocalBookFilePicker,
        onDismissRequest = { viewModel.onIntent(OtherConfigIntent.DismissOverlay) },
        onSelectLocalDir = {
            viewModel.onIntent(OtherConfigIntent.DismissOverlay)
            viewModel.onIntent(OtherConfigIntent.RequestConvertToLocalBookDirectory)
        },
    )

    DirectLinkUploadBottomSheet(
        show = state.activeOverlay == OtherConfigOverlay.DirectLinkUpload,
        state = state,
        onIntent = viewModel::onIntent,
        onDismiss = { viewModel.onIntent(OtherConfigIntent.DismissOverlay) },
    )

    AppAlertDialog(
        show = state.activeOverlay == OtherConfigOverlay.ClearWebViewConfirmation,
        onDismissRequest = { viewModel.onIntent(OtherConfigIntent.DismissOverlay) },
        title = stringResource(R.string.clear_webview_data),
        text = stringResource(R.string.sure_del),
        onConfirm = { viewModel.onIntent(OtherConfigIntent.ConfirmClearWebViewData) },
        onDismiss = { viewModel.onIntent(OtherConfigIntent.DismissOverlay) },
    )

    AppAlertDialog(
        show = state.activeOverlay == OtherConfigOverlay.BatteryOptimizationGuide,
        onDismissRequest = { viewModel.onIntent(OtherConfigIntent.DismissOverlay) },
        title = stringResource(R.string.battery_optimization_dialog_title),
        text = BatteryOptimizationUtils.getBatteryOptimizationGuideText(),
        confirmText = stringResource(R.string.dialog_setting),
        onConfirm = {
            viewModel.onIntent(OtherConfigIntent.DismissOverlay)
            (context as? Activity)?.let(BatteryOptimizationUtils::openBatteryOptimizationSettings)
                ?: BatteryOptimizationUtils.openBatteryOptimizationSettings(context)
        },
        dismissText = stringResource(R.string.cancel),
        onDismiss = { viewModel.onIntent(OtherConfigIntent.DismissOverlay) },
    )

    LocalFolderPickerHost(folderPicker)
}

private const val RESTART_DELAY_MILLIS = 3_000L
