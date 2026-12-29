package io.legado.app.model

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import androidx.annotation.Keep
import androidx.core.graphics.drawable.toDrawable
import com.bumptech.glide.Glide
import com.bumptech.glide.RequestBuilder
import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.Transformation
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.load.engine.GlideException
import com.bumptech.glide.load.resource.bitmap.CenterCrop
import com.bumptech.glide.load.resource.drawable.DrawableTransitionOptions
import com.bumptech.glide.request.RequestListener
import com.bumptech.glide.request.RequestOptions
import com.bumptech.glide.request.target.Target
import com.bumptech.glide.request.target.Target.SIZE_ORIGINAL
import io.legado.app.R
import io.legado.app.constant.AppPattern
import io.legado.app.data.dao.BookSourceDao
import io.legado.app.data.entities.BaseSource
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookSource
import io.legado.app.domain.gateway.AppShellSettingsGateway
import io.legado.app.domain.gateway.CoverSettingsGateway
import io.legado.app.domain.gateway.MangaSettingsGateway
import io.legado.app.help.CacheManager
import io.legado.app.help.DefaultData
import io.legado.app.help.glide.BlurTransformation
import io.legado.app.help.glide.ImageLoader
import io.legado.app.help.glide.OkHttpModelLoader
import io.legado.app.model.analyzeRule.AnalyzeRule
import io.legado.app.model.analyzeRule.AnalyzeRule.Companion.setCoroutineContext
import io.legado.app.model.analyzeRule.AnalyzeUrl
import io.legado.app.model.webBook.WebBook
import io.legado.app.domain.usecase.CoverAlbumUseCase
import io.legado.app.utils.BitmapUtils
import io.legado.app.utils.GSON
import io.legado.app.utils.fromJsonObject
import io.legado.app.utils.isNightMode
import io.legado.app.utils.sysConfiguration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import splitties.init.appCtx
import java.io.File
import kotlin.random.Random

@Keep
object BookCover : KoinComponent {

    private const val coverRuleConfigKey = "legadoCoverRuleConfig"
    private const val defaultCoverSourceKey = "legadoDefaultCoverSource"
    private const val coverMatchConfigKey = "legadoCoverMatchConfig"
    const val configFileName = "coverRule.json"

    /** 未设置默认封面源时使用的预设书源名称。 */
    const val presetDefaultCoverSourceName = "晋江文学 请使用 3.26 及以上版本"
    private const val sourceSearchTimeoutMs = 20_000L

    private val coverAlbumUseCase: CoverAlbumUseCase by inject()
    private val shellSettingsGateway: AppShellSettingsGateway by inject()
    private val coverSettingsGateway: CoverSettingsGateway by inject()
    private val mangaSettingsGateway: MangaSettingsGateway by inject()
    private val bookSourceDao: BookSourceDao by inject()

    private val isNightTheme: Boolean
        get() = when (shellSettingsGateway.currentSettings.themeMode) {
            "1" -> false
            "2" -> true
            else -> sysConfiguration.isNightMode
        }

    val defaultDrawable: Drawable
        @SuppressLint("UseCompatLoadingForDrawables")
        get() {
            val paths = coverAlbumUseCase.selectedImagePaths(isNightTheme)

            if (paths.isEmpty()) {
                return appCtx.resources.getDrawable(R.drawable.image_cover_default, null)
            }

            val randomPath = paths[Random.nextInt(paths.size)]
            return kotlin.runCatching {
                BitmapUtils.decodeBitmap(randomPath, 600, 900)!!.toDrawable(appCtx.resources)
            }.getOrDefault(appCtx.resources.getDrawable(R.drawable.image_cover_default, null))
        }

    fun getRandomDefaultPath(
        seed: Any? = null,
        isNight: Boolean = isNightTheme
    ): String? {
        val paths = coverAlbumUseCase.selectedImagePaths(isNight)
        if (paths.isEmpty()) return null
        val random = if (seed != null) Random(seed.hashCode()) else Random
        return paths[random.nextInt(paths.size)]
    }

    // 缓存随机封面 Drawable，避免重复解码
    private val randomDrawableCache = mutableMapOf<String, Drawable>()

    fun getRandomDefaultDrawable(
        seed: Any? = null,
        isNight: Boolean = isNightTheme
    ): Drawable {
        val randomPath = getRandomDefaultPath(seed, isNight)
            ?: return appCtx.resources.getDrawable(R.drawable.image_cover_default, null)

        // 生成缓存键
        val cacheKey = "$randomPath-${isNight}"

        // 从缓存中获取，如果没有则解码并缓存
        val drawable = randomDrawableCache.getOrPut(cacheKey) {
            kotlin.runCatching {
                BitmapUtils.decodeBitmap(randomPath, 600, 900)!!.toDrawable(appCtx.resources)
            }.getOrDefault(appCtx.resources.getDrawable(R.drawable.image_cover_default, null))
        }

        // 返回克隆的实例并 mutate，防止多个 View 共享状态（如 bounds）导致显示异常
        return drawable.constantState?.newDrawable()?.mutate() ?: drawable
    }

    /**
     * 加载封面
     */
    fun load(
        context: Context,
        path: String?,
        loadOnlyWifi: Boolean = false,
        sourceOrigin: String? = null,
        onLoadFinish: (() -> Unit)? = null,
    ): RequestBuilder<Drawable> {
        val currentDefault = getRandomDefaultDrawable()
        if (coverSettingsGateway.currentSettings.useDefaultCover) {
            return ImageLoader.load(context, currentDefault)
                .centerCrop()
        }
        var options = RequestOptions().set(OkHttpModelLoader.loadOnlyWifiOption, loadOnlyWifi)
        if (sourceOrigin != null) {
            options = options.set(OkHttpModelLoader.sourceOriginOption, sourceOrigin)
        }
        var builder = ImageLoader.load(context, path)
            .apply(options)
        if (onLoadFinish != null) {
            builder = builder.addListener(object : RequestListener<Drawable> {
                override fun onLoadFailed(
                    e: GlideException?,
                    model: Any?,
                    target: Target<Drawable?>,
                    isFirstResource: Boolean,
                ): Boolean {
                    onLoadFinish.invoke()
                    return false
                }

                override fun onResourceReady(
                    resource: Drawable,
                    model: Any,
                    target: Target<Drawable?>?,
                    dataSource: DataSource,
                    isFirstResource: Boolean,
                ): Boolean {
                    onLoadFinish.invoke()
                    return false
                }
            })
        }
        return builder.placeholder(currentDefault)
            .error(currentDefault)
            .centerCrop()
    }



    /**
     * 加载漫画图片
     */
    fun loadManga(
        context: Context,
        path: String?,
        loadOnlyWifi: Boolean = false,
        sourceOrigin: String? = null,
        transformation: Transformation<Bitmap>? = null,
    ): RequestBuilder<Drawable> {
        var options = RequestOptions().set(OkHttpModelLoader.loadOnlyWifiOption, loadOnlyWifi)
            .set(OkHttpModelLoader.mangaOption, true)
        if (sourceOrigin != null) {
            options = options.set(OkHttpModelLoader.sourceOriginOption, sourceOrigin)
        }
        var builder = ImageLoader.load(context, path)
            .apply(options)
            .override(context.resources.displayMetrics.widthPixels, SIZE_ORIGINAL)
            .diskCacheStrategy(DiskCacheStrategy.ALL)
            .skipMemoryCache(true)
        if (transformation != null) {
            builder = builder.transform(transformation)
        }
        builder = if (mangaSettingsGateway.currentSettings.disableMangaCrossFade) {
            builder
        } else {
            builder.transition(DrawableTransitionOptions.withCrossFade())
        }

        return builder
    }


    fun preloadManga(
        context: Context,
        path: String?,
        loadOnlyWifi: Boolean = false,
        sourceOrigin: String? = null,
    ): RequestBuilder<File?> {
        var options = RequestOptions().set(OkHttpModelLoader.loadOnlyWifiOption, loadOnlyWifi)
            .set(OkHttpModelLoader.mangaOption, true)
        if (sourceOrigin != null) {
            options = options.set(OkHttpModelLoader.sourceOriginOption, sourceOrigin)
        }
        return Glide.with(context)
            .downloadOnly()
            .apply(options)
            .load(path)
    }

    /**
     * 加载模糊封面
     */
    fun loadBlur(
        context: Context,
        path: String?,
        loadOnlyWifi: Boolean = false,
        sourceOrigin: String? = null,
    ): RequestBuilder<Drawable> {
        val currentDefault = getRandomDefaultDrawable()
        val loadBlur = ImageLoader.load(context, currentDefault)
            .transform(BlurTransformation(25), CenterCrop())
        if (coverSettingsGateway.currentSettings.useDefaultCover) {
            return loadBlur
        }
        var options = RequestOptions().set(OkHttpModelLoader.loadOnlyWifiOption, loadOnlyWifi)
        if (sourceOrigin != null) {
            options = options.set(OkHttpModelLoader.sourceOriginOption, sourceOrigin)
        }
        return ImageLoader.load(context, path)
            .apply(options)
            .transform(BlurTransformation(25), CenterCrop())
            .transition(DrawableTransitionOptions.withCrossFade(1500))
            .thumbnail(loadBlur)
    }

    fun getCoverRule(): CoverRule {
        return getConfig() ?: DefaultData.coverRule
    }

    fun getConfig(): CoverRule? {
        return GSON.fromJsonObject<CoverRule>(CacheManager.get(coverRuleConfigKey))
            .getOrNull()
    }

    /** 封面候选（按相似度从高到低）。 */
    data class CoverCandidate(
        val name: String,
        val author: String,
        val coverUrl: String,
        val score: Float,
        val titleScore: Float,
        val authorScore: Float?,
    )

    /** 默认封面源的自动取封面结果，供调用方区分“未启用 / 配置无效 / 加载失败 / 未匹配 / 多候选冲突”。 */
    sealed interface CoverSearchResult {
        data class Found(
            val coverUrl: String,
            val score: Float = 1f,
            val fuzzy: Boolean = false,
            val candidates: List<CoverCandidate> = emptyList(),
        ) : CoverSearchResult
        data object Disabled : CoverSearchResult
        data class Invalid(val validation: CoverRuleValidator.Result) : CoverSearchResult
        data class InvalidSource(val reason: String) : CoverSearchResult
        data object NotFound : CoverSearchResult
        data class Ambiguous(val candidates: List<CoverCandidate>) : CoverSearchResult
        data class Failed(val reason: String) : CoverSearchResult
    }

    /**
     * 封面匹配配置。
     * - [enabled]：无精确匹配时是否启用模糊匹配
     * - [threshold]：书名与综合相似度阈值（0.5..1.0）
     * - [conflictStrategy]：[CoverSourceMatcher.ConflictStrategy.key]
     */
    @Keep
    data class CoverMatchConfig(
        val enabled: Boolean = true,
        val threshold: Float = CoverSourceMatcher.DEFAULT_THRESHOLD,
        val conflictStrategy: String = CoverSourceMatcher.ConflictStrategy.BEST_SCORE.key,
    )

    fun getCoverMatchConfig(): CoverMatchConfig {
        return GSON.fromJsonObject<CoverMatchConfig>(CacheManager.get(coverMatchConfigKey))
            .getOrNull() ?: CoverMatchConfig()
    }

    fun saveCoverMatchConfig(config: CoverMatchConfig) {
        val normalized = config.copy(
            threshold = config.threshold.coerceIn(
                CoverSourceMatcher.MIN_THRESHOLD,
                CoverSourceMatcher.MAX_THRESHOLD,
            ),
            conflictStrategy = CoverSourceMatcher.ConflictStrategy.fromKey(config.conflictStrategy).key,
        )
        if (normalized == CoverMatchConfig()) {
            CacheManager.delete(coverMatchConfigKey)
        } else {
            CacheManager.put(coverMatchConfigKey, GSON.toJson(normalized))
        }
    }

    /**
     * 默认封面源配置。
     * - [MODE_PRESET]：使用预设书源（[presetDefaultCoverSourceName]）
     * - [MODE_SOURCE]：使用用户选定的书源（[sourceUrl] / [sourceName]）
     * - [MODE_RULE]：不使用书源，回退到「封面规则」（搜索 URL + JS 规则）
     */
    @Keep
    data class DefaultCoverSource(
        val mode: String = MODE_PRESET,
        val sourceUrl: String = "",
        val sourceName: String = "",
    ) {
        companion object {
            const val MODE_PRESET = "preset"
            const val MODE_SOURCE = "source"
            const val MODE_RULE = "rule"
        }
    }

    fun getDefaultCoverSource(): DefaultCoverSource {
        return GSON.fromJsonObject<DefaultCoverSource>(CacheManager.get(defaultCoverSourceKey))
            .getOrNull() ?: DefaultCoverSource()
    }

    fun saveDefaultCoverSource(config: DefaultCoverSource) {
        if (config == DefaultCoverSource()) {
            delDefaultCoverSource()
        } else {
            CacheManager.put(defaultCoverSourceKey, GSON.toJson(config))
        }
    }

    fun delDefaultCoverSource() {
        CacheManager.delete(defaultCoverSourceKey)
    }

    suspend fun searchCover(book: Book): CoverSearchResult {
        val config = getDefaultCoverSource()
        return if (config.mode == DefaultCoverSource.MODE_RULE) {
            searchCoverByRule(book)
        } else {
            searchCoverByBookSource(book, config)
        }
    }

    private suspend fun searchCoverByBookSource(
        book: Book,
        config: DefaultCoverSource,
    ): CoverSearchResult {
        val presetMode = config.mode != DefaultCoverSource.MODE_SOURCE
        val source = withContext(Dispatchers.IO) {
            if (presetMode) {
                bookSourceDao.getBookSourceByName(presetDefaultCoverSourceName)
            } else {
                bookSourceDao.getBookSource(config.sourceUrl)
            }
        }
        val displayName = if (presetMode) {
            presetDefaultCoverSourceName
        } else {
            config.sourceName.ifBlank { config.sourceUrl }
        }
        if (source == null) {
            return CoverSearchResult.InvalidSource("书源「$displayName」不存在或已被删除")
        }
        if (!source.enabled) {
            return CoverSearchResult.InvalidSource("书源「${source.bookSourceName}」已被禁用")
        }
        if (source.getSearchRule().coverUrl.isNullOrBlank()) {
            return CoverSearchResult.InvalidSource("书源「${source.bookSourceName}」的搜索规则没有封面字段")
        }
        val searchBooks = try {
            withTimeoutOrNull(sourceSearchTimeoutMs) {
                WebBook.searchBookAwait(source, book.name)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            return CoverSearchResult.Failed(e.localizedMessage ?: e.javaClass.simpleName)
        }
        if (searchBooks == null) {
            return CoverSearchResult.Failed("搜索超时")
        }
        val matchConfig = getCoverMatchConfig()
        val matchResult = CoverSourceMatcher.match(
            bookName = book.name,
            bookAuthor = book.author,
            candidates = searchBooks.map {
                CoverSourceMatcher.RawCandidate(
                    name = it.name,
                    author = it.author,
                    coverUrl = it.coverUrl.orEmpty(),
                )
            },
            options = CoverSourceMatcher.Options(
                fuzzyEnabled = matchConfig.enabled,
                threshold = matchConfig.threshold,
                conflictStrategy = CoverSourceMatcher.ConflictStrategy.fromKey(
                    matchConfig.conflictStrategy
                ),
            ),
        )
        return when (matchResult) {
            is CoverSourceMatcher.Result.Matched -> CoverSearchResult.Found(
                coverUrl = matchResult.candidate.coverUrl,
                score = matchResult.candidate.score.toFloat(),
                fuzzy = matchResult.fuzzy,
                candidates = matchResult.candidates.map { it.toCoverCandidate() },
            )
            is CoverSourceMatcher.Result.Ambiguous -> CoverSearchResult.Ambiguous(
                candidates = matchResult.candidates.map { it.toCoverCandidate() },
            )
            CoverSourceMatcher.Result.NotFound -> CoverSearchResult.NotFound
        }
    }

    private fun CoverSourceMatcher.Candidate.toCoverCandidate() = CoverCandidate(
        name = name,
        author = author,
        coverUrl = coverUrl,
        score = score.toFloat(),
        titleScore = titleScore.toFloat(),
        authorScore = authorScore?.toFloat(),
    )

    private suspend fun searchCoverByRule(book: Book): CoverSearchResult {
        val config = getCoverRule()
        if (!config.enable) return CoverSearchResult.Disabled
        val validation = CoverRuleValidator.validate(config.searchUrl, config.coverRule)
        if (validation != CoverRuleValidator.Result.Valid) {
            return CoverSearchResult.Invalid(validation)
        }
        val coverUrl = try {
            val analyzeUrl = AnalyzeUrl(
                config.searchUrl,
                book.name,
                source = config,
                coroutineContext = currentCoroutineContext(),
                hasLoginHeader = false
            )
            val res = analyzeUrl.getStrResponseAwait()
            val analyzeRule = AnalyzeRule(book)
            analyzeRule.setCoroutineContext(currentCoroutineContext())
            analyzeRule.setContent(res.body)
            analyzeRule.setRedirectUrl(res.url)
            analyzeRule.getString(config.coverRule, isUrl = true).trim()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            return CoverSearchResult.Failed(e.localizedMessage ?: e.javaClass.simpleName)
        }
        return if (coverUrl.isBlank()) {
            CoverSearchResult.NotFound
        } else {
            CoverSearchResult.Found(coverUrl)
        }
    }

    fun saveCoverRule(config: CoverRule) {
        val json = GSON.toJson(config)
        saveCoverRule(json)
    }

    fun saveCoverRule(json: String) {
        CacheManager.put(coverRuleConfigKey, json)
    }

    fun delCoverRule() {
        CacheManager.delete(coverRuleConfigKey)
    }

    @Keep
    data class CoverRule(
        var enable: Boolean = true,
        var searchUrl: String,
        var coverRule: String,
        override var concurrentRate: String? = null,
        override var loginUrl: String? = null,
        override var loginUi: String? = null,
        override var header: String? = null,
        override var jsLib: String? = null,
        override var enabledCookieJar: Boolean? = false,
    ) : BaseSource {

        override fun getTag(): String {
            return searchUrl
        }

        override fun getKey(): String {
            return searchUrl
        }
    }

}
