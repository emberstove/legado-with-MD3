package io.legado.app.ui.config.coverConfig

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.legado.app.R
import io.legado.app.data.repository.SearchRepository
import io.legado.app.domain.gateway.BookSearchGateway
import io.legado.app.domain.gateway.CoverSettingsGateway
import io.legado.app.domain.model.settings.CoverSettings
import io.legado.app.domain.usecase.CoverAlbumUseCase
import io.legado.app.help.DefaultData
import io.legado.app.model.BookCover
import io.legado.app.model.CoverRuleValidator
import io.legado.app.model.CoverSourceMatcher
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import splitties.init.appCtx

class CoverConfigViewModel(
    private val coverAlbumUseCase: CoverAlbumUseCase,
    private val settingsGateway: CoverSettingsGateway,
    private val searchRepository: SearchRepository,
    private val bookSearchGateway: BookSearchGateway,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        CoverConfigUiState(settings = settingsGateway.currentSettings)
    )
    val uiState = _uiState.asStateFlow()

    private val _effects = MutableSharedFlow<CoverConfigEffect>(extraBufferCapacity = 16)
    val effects = _effects.asSharedFlow()

    /** 串行化封面匹配配置的读写，避免快速切换时旧快照覆盖新值。 */
    private val matchConfigMutex = Mutex()

    /** 本次页面生命周期内是否已修改过匹配配置；修改后不再用存储值回写 UI，避免并发回读把未落盘的改动回退。 */
    private var matchConfigEdited = false

    /** 串行化默认封面源配置的读写，避免刷新与保存交错导致界面回退到旧值。 */
    private val defaultCoverSourceMutex = Mutex()

    init {
        viewModelScope.launch {
            combine(
                coverAlbumUseCase.albums,
                coverAlbumUseCase.selection,
                settingsGateway.settings,
            ) { albums, selection, settings ->
                settings to CoverAlbumSelectionUiState(
                    albums = albums.map { it.toUi() }.toImmutableList(),
                    selectedAlbumId = selection.albumId,
                )
            }.collect { (settings, albumSelection) ->
                _uiState.update {
                    it.copy(settings = settings, albumSelection = albumSelection)
                }
            }
        }
        viewModelScope.launch {
            searchRepository.enabledSources.collect { parts ->
                val sources = parts.map { CoverSourceOptionUi(it.bookSourceName, it.bookSourceUrl) }
                _uiState.update {
                    it.copy(
                        defaultCoverSource = it.defaultCoverSource.copy(sources = sources)
                    )
                }
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            refreshDefaultCoverSource()
            refreshMatchConfig()
        }
    }

    fun onIntent(intent: CoverConfigIntent) {
        when (intent) {
            is CoverConfigIntent.SetLoadOnlyOnWifi ->
                updateSettings { it.copy(loadOnlyOnWifi = intent.value) }
            is CoverConfigIntent.SetUseDefaultCover ->
                updateSettings { it.copy(useDefaultCover = intent.value) }
            is CoverConfigIntent.SetRestrictCoverRatio ->
                updateSettings { it.copy(restrictCoverRatio = intent.value) }
            is CoverConfigIntent.SetShowShadow ->
                updateSettings { it.copy(showShadow = intent.value) }
            is CoverConfigIntent.SetShowStroke ->
                updateSettings { it.copy(showStroke = intent.value) }
            is CoverConfigIntent.SetUseDefaultColor ->
                updateSettings { it.copy(useDefaultColor = intent.value) }
            is CoverConfigIntent.SetInfoOrientation ->
                updateSettings { it.copy(infoOrientation = intent.value) }
            is CoverConfigIntent.SetExploreFilterState ->
                updateSettings { it.copy(exploreFilterState = intent.value) }
            is CoverConfigIntent.SetShowName ->
                updateSettings { it.copy(showName = intent.value) }
            is CoverConfigIntent.SetShowAuthor ->
                updateSettings { it.copy(showAuthor = intent.value) }
            is CoverConfigIntent.SetShowNameDark ->
                updateSettings { it.copy(showNameDark = intent.value) }
            is CoverConfigIntent.SetShowAuthorDark ->
                updateSettings { it.copy(showAuthorDark = intent.value) }
            is CoverConfigIntent.SetTextColor ->
                updateSettings { it.copy(textColor = intent.value) }
            is CoverConfigIntent.SetShadowColor ->
                updateSettings { it.copy(shadowColor = intent.value) }
            is CoverConfigIntent.SetTextColorDark ->
                updateSettings { it.copy(textColorDark = intent.value) }
            is CoverConfigIntent.SetShadowColorDark ->
                updateSettings { it.copy(shadowColorDark = intent.value) }
            is CoverConfigIntent.ShowSheet -> {
                _uiState.update { it.copy(activeSheet = intent.sheet) }
                when (intent.sheet) {
                    CoverConfigSheet.Rule -> loadRule()
                    CoverConfigSheet.Source -> {
                        _uiState.update {
                            it.copy(
                                defaultCoverSource = it.defaultCoverSource.copy(query = "")
                            )
                        }
                        viewModelScope.launch(Dispatchers.IO) {
                            refreshDefaultCoverSource()
                        }
                    }
                    CoverConfigSheet.Match -> viewModelScope.launch(Dispatchers.IO) {
                        refreshMatchConfig()
                    }
                    else -> Unit
                }
            }
            CoverConfigIntent.DismissSheet ->
                _uiState.update { it.copy(activeSheet = null) }
            is CoverConfigIntent.SelectAlbum -> viewModelScope.launch(Dispatchers.IO) {
                coverAlbumUseCase.selectAlbum(intent.id)
            }
            is CoverConfigIntent.SetRuleEnabled ->
                _uiState.update { it.copy(rule = it.rule.copy(enabled = intent.value)) }
            is CoverConfigIntent.SetRuleSearchUrl ->
                _uiState.update { it.copy(rule = it.rule.copy(searchUrl = intent.value)) }
            is CoverConfigIntent.SetRuleExpression ->
                _uiState.update { it.copy(rule = it.rule.copy(coverRule = intent.value)) }
            CoverConfigIntent.RestoreDefaultRule -> {
                val rule = DefaultData.coverRule
                _uiState.update {
                    it.copy(
                        rule = CoverRuleUiState(rule.enable, rule.searchUrl, rule.coverRule)
                    )
                }
                _effects.tryEmit(CoverConfigEffect.ShowToast(R.string.restore_default))
            }
            CoverConfigIntent.SaveRule -> saveRule()
            is CoverConfigIntent.SetSourceQuery ->
                _uiState.update {
                    it.copy(
                        defaultCoverSource = it.defaultCoverSource.copy(query = intent.value)
                    )
                }
            is CoverConfigIntent.SelectCoverSource ->
                saveDefaultCoverSource(intent.url, preset = false)
            CoverConfigIntent.RestorePresetCoverSource ->
                saveDefaultCoverSource(null, preset = true)
            is CoverConfigIntent.SetMatchEnabled -> {
                matchConfigEdited = true
                _uiState.update {
                    it.copy(match = it.match.copy(enabled = intent.value))
                }
                persistMatchConfig()
            }
            is CoverConfigIntent.SetMatchThreshold -> {
                matchConfigEdited = true
                _uiState.update {
                    it.copy(
                        match = it.match.copy(
                            threshold = CoverSourceMatcher.normalizeThreshold(intent.value)
                        )
                    )
                }
            }
            is CoverConfigIntent.SetMatchConflictStrategy -> {
                matchConfigEdited = true
                val strategyKey = CoverSourceMatcher.ConflictStrategy.fromKey(intent.key).key
                _uiState.update {
                    it.copy(match = it.match.copy(conflictStrategy = strategyKey))
                }
                persistMatchConfig()
            }
            CoverConfigIntent.CommitMatchConfig -> persistMatchConfig()
        }
    }

    private suspend fun refreshMatchConfig() {
        val config = matchConfigMutex.withLock {
            if (matchConfigEdited) null else BookCover.getCoverMatchConfig()
        } ?: return
        _uiState.update {
            it.copy(
                match = CoverMatchUiState(
                    enabled = config.enabled,
                    threshold = config.threshold,
                    conflictStrategy = config.conflictStrategy,
                )
            )
        }
    }

    private fun persistMatchConfig() {
        viewModelScope.launch(Dispatchers.IO) {
            matchConfigMutex.withLock {
                val state = _uiState.value.match
                BookCover.saveCoverMatchConfig(
                    BookCover.CoverMatchConfig(
                        enabled = state.enabled,
                        threshold = state.threshold,
                        conflictStrategy = state.conflictStrategy,
                    )
                )
            }
        }
    }

    private suspend fun refreshDefaultCoverSource() {
        defaultCoverSourceMutex.withLock { refreshDefaultCoverSourceLocked() }
    }

    private suspend fun refreshDefaultCoverSourceLocked() {
        val config = BookCover.getDefaultCoverSource()
        val presetSource = if (config.mode == BookCover.DefaultCoverSource.MODE_PRESET) {
            bookSearchGateway.getBookSourceByName(BookCover.presetDefaultCoverSourceName)
        } else {
            null
        }
        val presetAvailable = presetSource != null && presetSource.enabled
        val label = when (config.mode) {
            BookCover.DefaultCoverSource.MODE_RULE ->
                appCtx.getString(R.string.default_cover_source_use_rule)
            BookCover.DefaultCoverSource.MODE_SOURCE ->
                config.sourceName.ifBlank { config.sourceUrl }
            else -> if (presetAvailable) {
                BookCover.presetDefaultCoverSourceName
            } else {
                appCtx.getString(
                    R.string.default_cover_source_missing,
                    BookCover.presetDefaultCoverSourceName
                )
            }
        }
        val selectedUrl = when (config.mode) {
            BookCover.DefaultCoverSource.MODE_SOURCE -> config.sourceUrl
            BookCover.DefaultCoverSource.MODE_PRESET ->
                if (presetAvailable) presetSource?.bookSourceUrl.orEmpty() else ""
            else -> ""
        }
        val selectedName = when (config.mode) {
            BookCover.DefaultCoverSource.MODE_SOURCE -> config.sourceName
            BookCover.DefaultCoverSource.MODE_PRESET -> BookCover.presetDefaultCoverSourceName
            else -> ""
        }
        _uiState.update {
            it.copy(
                defaultCoverSource = it.defaultCoverSource.copy(
                    mode = config.mode,
                    selectedUrl = selectedUrl,
                    selectedName = selectedName,
                    displayLabel = label,
                )
            )
        }
    }

    private fun saveDefaultCoverSource(url: String?, preset: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            defaultCoverSourceMutex.withLock {
                val config = when {
                    preset -> BookCover.DefaultCoverSource()
                    url == null -> BookCover.DefaultCoverSource(
                        mode = BookCover.DefaultCoverSource.MODE_RULE
                    )
                    else -> {
                        val name = _uiState.value.defaultCoverSource.sources
                            .firstOrNull { it.url == url }?.name ?: url
                        BookCover.DefaultCoverSource(
                            mode = BookCover.DefaultCoverSource.MODE_SOURCE,
                            sourceUrl = url,
                            sourceName = name,
                        )
                    }
                }
                BookCover.saveDefaultCoverSource(config)
                refreshDefaultCoverSourceLocked()
            }
            _uiState.update { it.copy(activeSheet = null) }
        }
    }

    private fun updateSettings(transform: (CoverSettings) -> CoverSettings) {
        viewModelScope.launch { settingsGateway.update(transform) }
    }

    private fun loadRule() {
        viewModelScope.launch(Dispatchers.IO) {
            val rule = BookCover.getCoverRule()
            _uiState.update {
                it.copy(rule = CoverRuleUiState(rule.enable, rule.searchUrl, rule.coverRule))
            }
        }
    }

    private fun saveRule() {
        val state = _uiState.value.rule
        when (val validation = CoverRuleValidator.validate(state.searchUrl, state.coverRule)) {
            CoverRuleValidator.Result.BlankFields -> {
                _effects.tryEmit(CoverConfigEffect.ShowToast(R.string.cover_rule_fields_required))
                return
            }
            CoverRuleValidator.Result.InvalidSearchUrl -> {
                _effects.tryEmit(CoverConfigEffect.ShowToast(R.string.cover_rule_url_invalid))
                return
            }
            is CoverRuleValidator.Result.InvalidScript -> {
                _effects.tryEmit(
                    CoverConfigEffect.ShowMessage(
                        appCtx.getString(R.string.cover_rule_syntax_error, validation.detail)
                    )
                )
                return
            }
            CoverRuleValidator.Result.Valid -> Unit
        }
        viewModelScope.launch(Dispatchers.IO) {
            val rule = BookCover.CoverRule(state.enabled, state.searchUrl, state.coverRule)
            if (rule == DefaultData.coverRule) BookCover.delCoverRule() else BookCover.saveCoverRule(rule)
            _uiState.update { it.copy(activeSheet = null) }
        }
    }
}

internal fun io.legado.app.domain.model.CoverAlbum.toUi() = CoverAlbumItemUi(
    id = id,
    name = name,
    lightImages = lightImages.map {
        CoverAlbumImageUi(id = it.id, path = it.path)
    }.toImmutableList(),
    darkImages = darkImages.map {
        CoverAlbumImageUi(id = it.id, path = it.path)
    }.toImmutableList(),
)
