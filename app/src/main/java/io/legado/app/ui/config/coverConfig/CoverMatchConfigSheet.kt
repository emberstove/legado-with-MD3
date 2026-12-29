package io.legado.app.ui.config.coverConfig

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.legado.app.R
import io.legado.app.model.CoverSourceMatcher
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.widget.components.AppRadioButton
import io.legado.app.ui.widget.components.AppSlider
import io.legado.app.ui.widget.components.card.NormalCard
import io.legado.app.ui.widget.components.checkBox.CheckboxItem
import io.legado.app.ui.widget.components.modalBottomSheet.AppModalBottomSheet
import io.legado.app.ui.widget.components.text.AppText
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CoverMatchConfigSheet(
    show: Boolean,
    state: CoverMatchUiState,
    onIntent: (CoverConfigIntent) -> Unit,
    onDismissRequest: () -> Unit,
) {
    AppModalBottomSheet(
        show = show,
        onDismissRequest = onDismissRequest,
        title = stringResource(R.string.cover_match),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 24.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CheckboxItem(
                title = stringResource(R.string.cover_match_enable),
                description = stringResource(R.string.cover_match_enable_summary),
                checked = state.enabled,
                onCheckedChange = { onIntent(CoverConfigIntent.SetMatchEnabled(it)) },
            )

            val percent = (state.threshold * 100).roundToInt()
            AppText(
                text = stringResource(R.string.cover_match_threshold, percent),
                style = LegadoTheme.typography.titleSmall,
                modifier = Modifier.padding(top = 4.dp),
            )
            AppSlider(
                value = state.threshold,
                onValueChange = { onIntent(CoverConfigIntent.SetMatchThreshold(it)) },
                onValueChangeFinished = { onIntent(CoverConfigIntent.CommitMatchConfig) },
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(if (state.enabled) 1f else 0.5f),
                enabled = state.enabled,
                valueRange = CoverSourceMatcher.MIN_THRESHOLD..CoverSourceMatcher.MAX_THRESHOLD,
                steps = 9,
            )
            AppText(
                text = stringResource(R.string.cover_match_threshold_summary),
                style = LegadoTheme.typography.bodySmall,
                color = LegadoTheme.colorScheme.onSurfaceVariant,
            )

            AppText(
                text = stringResource(R.string.cover_match_conflict),
                style = LegadoTheme.typography.titleSmall,
                modifier = Modifier.padding(top = 8.dp),
            )
            CoverSourceMatcher.ConflictStrategy.entries.forEach { strategy ->
                MatchStrategyOption(
                    title = stringResource(strategy.titleRes()),
                    summary = stringResource(strategy.summaryRes()),
                    selected = state.conflictStrategy == strategy.key,
                    enabled = state.enabled,
                    onClick = {
                        onIntent(CoverConfigIntent.SetMatchConflictStrategy(strategy.key))
                    },
                )
            }
        }
    }
}

@StringRes
internal fun CoverSourceMatcher.ConflictStrategy.titleRes(): Int = when (this) {
    CoverSourceMatcher.ConflictStrategy.BEST_SCORE ->
        R.string.cover_match_conflict_best_score
    CoverSourceMatcher.ConflictStrategy.REQUIRE_MARGIN ->
        R.string.cover_match_conflict_require_margin
    CoverSourceMatcher.ConflictStrategy.STRICT_AUTHOR ->
        R.string.cover_match_conflict_strict_author
}

@StringRes
internal fun CoverSourceMatcher.ConflictStrategy.summaryRes(): Int = when (this) {
    CoverSourceMatcher.ConflictStrategy.BEST_SCORE ->
        R.string.cover_match_conflict_best_score_summary
    CoverSourceMatcher.ConflictStrategy.REQUIRE_MARGIN ->
        R.string.cover_match_conflict_require_margin_summary
    CoverSourceMatcher.ConflictStrategy.STRICT_AUTHOR ->
        R.string.cover_match_conflict_strict_author_summary
}

@Composable
private fun MatchStrategyOption(
    title: String,
    summary: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    NormalCard(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.5f),
        onClick = if (enabled) onClick else null,
        cornerRadius = 16.dp,
        containerColor = if (selected && enabled) {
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
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                AppText(
                    text = title,
                    style = LegadoTheme.typography.titleSmall,
                )
                AppText(
                    text = summary,
                    style = LegadoTheme.typography.bodySmall,
                    color = LegadoTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
