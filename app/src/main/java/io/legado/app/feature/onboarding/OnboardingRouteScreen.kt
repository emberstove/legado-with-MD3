package io.legado.app.feature.onboarding

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.legado.app.R
import io.legado.app.help.config.ThemeConfigStore
import io.legado.app.ui.widget.components.filePicker.FilePickerSheet
import io.legado.app.ui.widget.components.filePicker.LocalFolderPickerSheet
import io.legado.app.ui.widget.components.filePicker.ensureAllFilesAccess
import io.legado.app.ui.widget.components.filePicker.systemFolderPickerInitialUri
import io.legado.app.ui.widget.components.filePicker.toastAllFilesAccessDenied
import io.legado.app.utils.takePersistablePermissionSafely
import io.legado.app.utils.toastOnUi
import kotlinx.coroutines.flow.collectLatest
import org.koin.androidx.compose.koinViewModel

@Composable
fun OnboardingRouteScreen(
    onFinish: () -> Unit,
    onNavigateHome: () -> Unit,
    viewModel: OnboardingViewModel = koinViewModel(),
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var showFolderPicker by remember { mutableStateOf(false) }
    var showLocalFolderPicker by remember { mutableStateOf(false) }

    val folderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            uri.takePersistablePermissionSafely(context, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            viewModel.onIntent(OnboardingIntent.SelectBookFolder(uri.toString()))
        }
    }
    val restoreFilePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.onIntent(OnboardingIntent.RestoreLocalFile(uri.toString()))
        }
    }

    LaunchedEffect(Unit) {
        viewModel.effects.collectLatest { effect ->
            when (effect) {
                OnboardingEffect.NavigateHome -> onNavigateHome()
                OnboardingEffect.Finish -> onFinish()
                OnboardingEffect.OpenBookFolderPicker -> showFolderPicker = true
                OnboardingEffect.OpenRestoreFilePicker ->
                    restoreFilePicker.launch(arrayOf("application/zip"))
                OnboardingEffect.ApplyDayNight -> ThemeConfigStore.applyDayNightLive()
                is OnboardingEffect.ShowToast -> context.toastOnUi(effect.resId)
            }
        }
    }

    OnboardingScreen(
        state = state,
        onIntent = viewModel::onIntent,
    )

    FilePickerSheet(
        show = showFolderPicker,
        onDismissRequest = { showFolderPicker = false },
        onSelectLocalDir = {
            showFolderPicker = false
            ensureAllFilesAccess(
                context = context,
                rationaleRes = R.string.local_folder_picker_rationale,
                onGranted = { showLocalFolderPicker = true },
                onDenied = { context.toastAllFilesAccessDenied() },
            )
        },
        onSelectSysDir = {
            showFolderPicker = false
            folderPicker.launch(systemFolderPickerInitialUri(state.bookFolderUri))
        },
    )

    LocalFolderPickerSheet(
        show = showLocalFolderPicker,
        onDismissRequest = { showLocalFolderPicker = false },
        startPath = state.bookFolderUri,
        onFolderSelected = { dir ->
            showLocalFolderPicker = false
            viewModel.onIntent(
                OnboardingIntent.SelectBookFolder(Uri.fromFile(dir).toString())
            )
        },
    )
}
