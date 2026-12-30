package io.legado.app.feature.onboarding

import android.net.Uri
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
import io.legado.app.ui.widget.components.filePicker.LocalFilePickerHost
import io.legado.app.ui.widget.components.filePicker.LocalFolderPickerSheet
import io.legado.app.ui.widget.components.filePicker.rememberLocalFilePicker
import io.legado.app.ui.widget.components.filePicker.ensureAllFilesAccess
import io.legado.app.ui.widget.components.filePicker.toastAllFilesAccessDenied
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

    val filePicker = rememberLocalFilePicker()

    LaunchedEffect(Unit) {
        viewModel.effects.collectLatest { effect ->
            when (effect) {
                OnboardingEffect.NavigateHome -> onNavigateHome()
                OnboardingEffect.Finish -> onFinish()
                OnboardingEffect.OpenBookFolderPicker -> showFolderPicker = true
                OnboardingEffect.OpenRestoreFilePicker ->
                    filePicker.pickFile(extensions = listOf("zip")) { file ->
                        viewModel.onIntent(
                            OnboardingIntent.RestoreLocalFile(Uri.fromFile(file).toString())
                        )
                    }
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
    LocalFilePickerHost(filePicker)
}
