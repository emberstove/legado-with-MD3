package io.legado.app.ui.config.coverConfig

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SettingsBackupRestore
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.legado.app.R
import io.legado.app.model.BookCover
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.widget.components.AppRadioButton
import io.legado.app.ui.widget.components.AppTextField
import io.legado.app.ui.widget.components.card.NormalCard
import io.legado.app.ui.widget.components.modalBottomSheet.AppModalBottomSheet
import io.legado.app.ui.widget.components.modalBottomSheet.SheetAction
import io.legado.app.ui.widget.components.text.AppText

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CoverSourceConfigSheet(
    show: Boolean,
    state: DefaultCoverSourceUiState,
    onIntent: (CoverConfigIntent) -> Unit,
    onDismissRequest: () -> Unit,
) {
    AppModalBottomSheet(
        show = show,
        onDismissRequest = onDismissRequest,
        title = stringResource(R.string.default_cover_source),
        startSheetAction = SheetAction(
            onClick = { onIntent(CoverConfigIntent.RestorePresetCoverSource) },
            icon = Icons.Default.SettingsBackupRestore,
            contentDescription = stringResource(R.string.restore_default),
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 24.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AppTextField(
                value = state.query,
                onValueChange = { onIntent(CoverConfigIntent.SetSourceQuery(it)) },
                label = stringResource(R.string.search_book_source),
                modifier = Modifier.fillMaxWidth(),
            )
            val query = state.query.trim()
            val filtered = remember(state.sources, query) {
                if (query.isEmpty()) {
                    state.sources
                } else {
                    state.sources.filter {
                        it.name.contains(query, ignoreCase = true) ||
                            it.url.contains(query, ignoreCase = true)
                    }
                }
            }
            val isRule = state.mode == BookCover.DefaultCoverSource.MODE_RULE
            val isPreset = state.mode == BookCover.DefaultCoverSource.MODE_PRESET
            val presetMissing = isPreset && state.selectedUrl.isEmpty()
            val selectedMissing = state.mode == BookCover.DefaultCoverSource.MODE_SOURCE &&
                state.selectedUrl.isNotEmpty() &&
                state.sources.none { it.url == state.selectedUrl }

            SourceOptionItem(
                name = stringResource(R.string.default_cover_source_use_rule),
                selected = isRule,
                onClick = { onIntent(CoverConfigIntent.SelectCoverSource(null)) },
            )
            if (isPreset || selectedMissing) {
                SourceOptionItem(
                    name = when {
                        presetMissing -> stringResource(
                            R.string.default_cover_source_missing,
                            BookCover.presetDefaultCoverSourceName
                        )
                        isPreset -> stringResource(
                            R.string.default_cover_source_preset,
                            BookCover.presetDefaultCoverSourceName
                        )
                        else -> stringResource(
                            R.string.default_cover_source_missing,
                            state.selectedName.ifBlank { state.selectedUrl }
                        )
                    },
                    selected = true,
                    onClick = null,
                )
            }
            filtered.forEach { source ->
                SourceOptionItem(
                    name = source.name,
                    selected = !isPreset &&
                        state.mode == BookCover.DefaultCoverSource.MODE_SOURCE &&
                        state.selectedUrl == source.url,
                    onClick = { onIntent(CoverConfigIntent.SelectCoverSource(source.url)) },
                )
            }
        }
    }
}

@Composable
private fun SourceOptionItem(
    name: String,
    selected: Boolean,
    onClick: (() -> Unit)?,
) {
    NormalCard(
        modifier = Modifier.fillMaxWidth(),
        onClick = onClick,
        cornerRadius = 16.dp,
        containerColor = if (selected) {
            LegadoTheme.colorScheme.secondaryContainer
        } else {
            LegadoTheme.colorScheme.surfaceContainerHigh
        },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AppRadioButton(selected = selected, onClick = null)
            AppText(
                text = name,
                style = LegadoTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
        }
    }
}
