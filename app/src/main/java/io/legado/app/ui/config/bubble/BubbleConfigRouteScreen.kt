package io.legado.app.ui.config.bubble

import android.net.Uri
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.legado.app.help.config.BubblePackageManager
import io.legado.app.ui.widget.components.filePicker.LocalFilePickerHost
import io.legado.app.ui.widget.components.filePicker.rememberLocalFilePicker
import kotlinx.coroutines.flow.collectLatest
import org.koin.androidx.compose.koinViewModel

@Composable
fun BubbleConfigRouteScreen(
    onBackClick: () -> Unit,
    viewModel: BubbleConfigViewModel = koinViewModel(),
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val filePicker = rememberLocalFilePicker()

    LaunchedEffect(viewModel, context) {
        viewModel.effects.collectLatest { effect ->
            val message = when (effect) {
                is BubbleConfigEffect.Message -> effect.text
                is BubbleConfigEffect.Exported -> effect.message
            }
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }

    BubbleConfigScreen(
        state = state,
        onIntent = viewModel::onIntent,
        onBackClick = onBackClick,
        onImportZip = { extensions ->
            filePicker.pickFile(extensions = extensions) { file ->
                viewModel.onIntent(BubbleConfigIntent.Import(Uri.fromFile(file).toString()))
            }
        },
        onExportZip = { entry ->
            filePicker.saveFile(suggestedName = "${entry.dirName}.zip") { file ->
                viewModel.onIntent(
                    BubbleConfigIntent.Export(entry, Uri.fromFile(file).toString())
                )
            }
        },
    )
    LocalFilePickerHost(filePicker)
}
