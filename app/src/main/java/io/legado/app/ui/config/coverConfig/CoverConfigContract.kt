package io.legado.app.ui.config.coverConfig

import androidx.compose.runtime.Stable
import io.legado.app.domain.model.settings.CoverSettings
import io.legado.app.model.CoverSourceMatcher

@Stable
data class CoverConfigUiState(
    val settings: CoverSettings = CoverSettings(),
    val albumSelection: CoverAlbumSelectionUiState = CoverAlbumSelectionUiState(),
    val activeSheet: CoverConfigSheet? = null,
    val rule: CoverRuleUiState = CoverRuleUiState(),
    val defaultCoverSource: DefaultCoverSourceUiState = DefaultCoverSourceUiState(),
    val match: CoverMatchUiState = CoverMatchUiState(),
)

@Stable
data class CoverMatchUiState(
    val enabled: Boolean = true,
    val threshold: Float = CoverSourceMatcher.DEFAULT_THRESHOLD,
    val conflictStrategy: String = CoverSourceMatcher.ConflictStrategy.BEST_SCORE.key,
)

@Stable
data class CoverSourceOptionUi(
    val name: String,
    val url: String,
)

@Stable
data class DefaultCoverSourceUiState(
    val mode: String = "preset",
    val selectedUrl: String = "",
    val selectedName: String = "",
    val displayLabel: String = "",
    val sources: List<CoverSourceOptionUi> = emptyList(),
    val query: String = "",
)

@Stable
data class CoverRuleUiState(
    val enabled: Boolean = false,
    val searchUrl: String = "",
    val coverRule: String = "",
)

sealed interface CoverConfigSheet {
    data object Rule : CoverConfigSheet
    data object Source : CoverConfigSheet
    data object Match : CoverConfigSheet
    data object Album : CoverConfigSheet
    data class Color(val field: CoverColorField) : CoverConfigSheet
}

enum class CoverColorField {
    Text,
    Shadow,
    TextDark,
    ShadowDark,
}

sealed interface CoverConfigIntent {
    data class SetLoadOnlyOnWifi(val value: Boolean) : CoverConfigIntent
    data class SetUseDefaultCover(val value: Boolean) : CoverConfigIntent
    data class SetRestrictCoverRatio(val value: Boolean) : CoverConfigIntent
    data class SetShowShadow(val value: Boolean) : CoverConfigIntent
    data class SetShowStroke(val value: Boolean) : CoverConfigIntent
    data class SetUseDefaultColor(val value: Boolean) : CoverConfigIntent
    data class SetInfoOrientation(val value: String) : CoverConfigIntent
    data class SetExploreFilterState(val value: Int) : CoverConfigIntent
    data class SetShowName(val value: Boolean) : CoverConfigIntent
    data class SetShowAuthor(val value: Boolean) : CoverConfigIntent
    data class SetShowNameDark(val value: Boolean) : CoverConfigIntent
    data class SetShowAuthorDark(val value: Boolean) : CoverConfigIntent
    data class SetTextColor(val value: Int) : CoverConfigIntent
    data class SetShadowColor(val value: Int) : CoverConfigIntent
    data class SetTextColorDark(val value: Int) : CoverConfigIntent
    data class SetShadowColorDark(val value: Int) : CoverConfigIntent
    data class ShowSheet(val sheet: CoverConfigSheet) : CoverConfigIntent
    data object DismissSheet : CoverConfigIntent
    data class SelectAlbum(val id: String?) : CoverConfigIntent
    data class SetRuleEnabled(val value: Boolean) : CoverConfigIntent
    data class SetRuleSearchUrl(val value: String) : CoverConfigIntent
    data class SetRuleExpression(val value: String) : CoverConfigIntent
    data object RestoreDefaultRule : CoverConfigIntent
    data object SaveRule : CoverConfigIntent
    data class SetSourceQuery(val value: String) : CoverConfigIntent
    data class SelectCoverSource(val url: String?) : CoverConfigIntent
    data object RestorePresetCoverSource : CoverConfigIntent
    data class SetMatchEnabled(val value: Boolean) : CoverConfigIntent
    data class SetMatchThreshold(val value: Float) : CoverConfigIntent
    data class SetMatchConflictStrategy(val key: String) : CoverConfigIntent
    data object CommitMatchConfig : CoverConfigIntent
}

sealed interface CoverConfigEffect {
    data class ShowToast(val stringRes: Int) : CoverConfigEffect
    data class ShowMessage(val message: String) : CoverConfigEffect
}
