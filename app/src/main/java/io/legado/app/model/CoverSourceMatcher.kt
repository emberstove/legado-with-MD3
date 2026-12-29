package io.legado.app.model

import io.legado.app.constant.AppPattern
import java.text.Normalizer
import kotlin.math.max

/**
 * 默认封面源的候选匹配器（纯 Kotlin，不依赖 Android，便于单测）。
 *
 * 匹配优先级：
 * 1. 精确匹配（书名 + 作者，其次仅书名），与历史行为完全一致，命中即返回，不经过阈值与冲突策略；
 * 2. 无精确匹配且启用模糊匹配时，按书名/作者文本相似度打分，过滤阈值后按策略处理多候选冲突。
 *
 * 封面图像 URL 的轻微差异（协议、大小写、查询参数、`@`/`!` 处理后缀等）通过
 * [canonicalCoverUrl] 归一后去重，避免同一张封面的不同 URL 变体被误判为冲突候选。
 */
object CoverSourceMatcher {

    const val DEFAULT_THRESHOLD = 0.80f
    const val MIN_THRESHOLD = 0.50f
    const val MAX_THRESHOLD = 1.00f

    /** 冲突判定时最高分需要领先次高分的最小差值。 */
    const val CONFLICT_MARGIN = 0.05

    /** 将阈值收敛到 [MIN_THRESHOLD]..[MAX_THRESHOLD]，供匹配、存储与界面共用。 */
    fun normalizeThreshold(value: Float): Float =
        value.coerceIn(MIN_THRESHOLD, MAX_THRESHOLD)

    private const val TITLE_WEIGHT = 0.75
    private const val AUTHOR_WEIGHT = 0.25
    private const val MISSING_AUTHOR_FACTOR = 0.95

    private val noiseRegex = Regex(
        "无弹窗|最新章节|全文阅读|免费阅读|全本完结|txt下载|精校版|校对版|连载中|已完结",
        RegexOption.IGNORE_CASE,
    )
    private val symbolRegex = Regex("[\\p{P}\\p{S}\\s]+")

    enum class ConflictStrategy(val key: String) {
        /** 取综合分最高者；同分优先作者更接近，再按搜索顺序。 */
        BEST_SCORE("best_score"),

        /** 最高分需领先次高分至少 [CONFLICT_MARGIN]，否则视为冲突不采用。 */
        REQUIRE_MARGIN("require_margin"),

        /** 要求作者相似度也达到阈值，否则视为冲突不采用。 */
        STRICT_AUTHOR("strict_author");

        companion object {
            fun fromKey(key: String?): ConflictStrategy =
                entries.firstOrNull { it.key == key } ?: BEST_SCORE
        }
    }

    data class Options(
        val fuzzyEnabled: Boolean = true,
        val threshold: Float = DEFAULT_THRESHOLD,
        val conflictStrategy: ConflictStrategy = ConflictStrategy.BEST_SCORE,
    )

    /** 书源搜索返回的原始候选。 */
    data class RawCandidate(
        val name: String,
        val author: String,
        val coverUrl: String,
    )

    data class Candidate(
        val name: String,
        val author: String,
        val coverUrl: String,
        val score: Double,
        val titleScore: Double,
        val authorScore: Double?,
        val exactTitle: Boolean,
        val exactAuthor: Boolean,
    )

    sealed interface Result {
        data class Matched(
            val candidate: Candidate,
            val fuzzy: Boolean,
            val candidates: List<Candidate>,
        ) : Result

        /** 多个候选分数接近或未满足策略要求，未自动采用，交由用户决定。 */
        data class Ambiguous(val candidates: List<Candidate>) : Result

        data object NotFound : Result
    }

    fun match(
        bookName: String,
        bookAuthor: String,
        candidates: List<RawCandidate>,
        options: Options = Options(),
    ): Result {
        val usable = candidates.mapNotNull { raw ->
            val coverUrl = raw.coverUrl.trim()
            if (coverUrl.isEmpty()) null else raw.copy(coverUrl = coverUrl)
        }
        if (usable.isEmpty()) return Result.NotFound

        val targetAuthor = bookAuthor.replace(AppPattern.authorRegex, "").trim()

        // 1) 精确匹配：保持原有顺序与判定口径（先书名+作者，再仅书名），命中即返回。
        val exactBothIndex = usable.indexOfFirst {
            it.name == bookName &&
                it.author.replace(AppPattern.authorRegex, "").trim() == targetAuthor
        }
        val exactTitleIndex = if (exactBothIndex >= 0) {
            exactBothIndex
        } else {
            usable.indexOfFirst { it.name == bookName }
        }
        if (exactBothIndex >= 0 || exactTitleIndex >= 0) {
            val raw = usable[if (exactBothIndex >= 0) exactBothIndex else exactTitleIndex]
            val exactBoth = exactBothIndex >= 0
            val candidate = Candidate(
                name = raw.name,
                author = raw.author,
                coverUrl = raw.coverUrl,
                score = 1.0,
                titleScore = 1.0,
                authorScore = if (exactBoth) 1.0 else null,
                exactTitle = true,
                exactAuthor = exactBoth,
            )
            return Result.Matched(candidate, fuzzy = false, candidates = listOf(candidate))
        }

        // 2) 模糊匹配：仅在无精确匹配且启用时生效。
        if (!options.fuzzyEnabled) return Result.NotFound

        val threshold = normalizeThreshold(options.threshold).toDouble()
        val normTargetTitle = normalizeTitle(bookName)
        val normTargetAuthor = normalizeAuthor(bookAuthor)
        if (normTargetTitle.isEmpty()) return Result.NotFound
        val targetTitle = TargetText(normTargetTitle)
        val targetAuthorText = TargetText(normTargetAuthor)

        val scored = usable.mapIndexedNotNull { index, raw ->
            val titleScore = textSimilarity(targetTitle, normalizeTitle(raw.name))
            val candAuthor = normalizeAuthor(raw.author)
            val authorScore = if (targetAuthorText.normalized.isNotEmpty() && candAuthor.isNotEmpty()) {
                textSimilarity(targetAuthorText, candAuthor)
            } else {
                null
            }
            val score = when {
                authorScore != null -> TITLE_WEIGHT * titleScore + AUTHOR_WEIGHT * authorScore
                normTargetAuthor.isEmpty() -> titleScore
                else -> titleScore * MISSING_AUTHOR_FACTOR
            }
            if (titleScore < threshold || score < threshold) {
                null
            } else {
                IndexedCandidate(
                    index = index,
                    candidate = Candidate(
                        name = raw.name,
                        author = raw.author,
                        coverUrl = raw.coverUrl,
                        score = score,
                        titleScore = titleScore,
                        authorScore = authorScore,
                        exactTitle = false,
                        exactAuthor = false,
                    ),
                )
            }
        }

        if (scored.isEmpty()) return Result.NotFound

        val ranked = scored
            .sortedWith(
                compareByDescending<IndexedCandidate> { it.candidate.score }
                    .thenByDescending { it.candidate.authorScore ?: -1.0 }
                    .thenBy { it.index }
            )
            .distinctBy { canonicalCoverUrl(it.candidate.coverUrl) }
            .map { it.candidate }

        val top = ranked.first()
        return when (options.conflictStrategy) {
            ConflictStrategy.BEST_SCORE -> Result.Matched(top, fuzzy = true, candidates = ranked)
            ConflictStrategy.REQUIRE_MARGIN -> {
                val second = ranked.getOrNull(1)
                if (second != null && top.score - second.score < CONFLICT_MARGIN) {
                    Result.Ambiguous(ranked)
                } else {
                    Result.Matched(top, fuzzy = true, candidates = ranked)
                }
            }
            ConflictStrategy.STRICT_AUTHOR -> {
                val authorOk = normTargetAuthor.isNotEmpty() &&
                    top.authorScore != null &&
                    top.authorScore >= threshold
                if (authorOk) {
                    Result.Matched(top, fuzzy = true, candidates = ranked)
                } else {
                    Result.Ambiguous(ranked)
                }
            }
        }
    }

    private data class IndexedCandidate(
        val index: Int,
        val candidate: Candidate,
    )

    /** 预计算目标串的归一化结果与 bigram 计数，避免对每个候选重复构建目标侧。 */
    private class TargetText(val normalized: String) {
        val bigrams: Map<String, Int> =
            if (normalized.length >= 2) countBigrams(normalized) else emptyMap()
    }

    /** 书名归一化：全角转半角、小写、去常见站点噪声词与标点空白。 */
    internal fun normalizeTitle(title: String): String {
        val nfkc = Normalizer.normalize(title, Normalizer.Form.NFKC).lowercase()
        val strippedNoise = noiseRegex.replace(nfkc, "")
        return symbolRegex.replace(strippedNoise, "")
    }

    /** 作者归一化：沿用 authorRegex 去“作者：/著”，再全角转半角、小写、去标点空白。 */
    internal fun normalizeAuthor(author: String): String {
        val cleaned = author.replace(AppPattern.authorRegex, "")
        val nfkc = Normalizer.normalize(cleaned, Normalizer.Form.NFKC).lowercase()
        return symbolRegex.replace(nfkc, "")
    }

    /**
     * 文本相似度：归一化 Levenshtein 比率与二元字符 Dice 系数的均值，范围 0..1。
     * 两者各占一半，兼顾单字差异与字序/长度差异。
     */
    private fun textSimilarity(target: TargetText, other: String): Double {
        val a = target.normalized
        if (a == other) return if (a.isEmpty()) 0.0 else 1.0
        if (a.isEmpty() || other.isEmpty()) return 0.0
        val lev = 1.0 - levenshtein(a, other).toDouble() / max(a.length, other.length)
        val dice = if (a.length < 2 || other.length < 2) lev else bigramDice(target, other)
        return (lev * 0.5 + dice * 0.5).coerceIn(0.0, 1.0)
    }

    private fun levenshtein(a: String, b: String): Int {
        val prev = IntArray(b.length + 1) { it }
        val cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            val ca = a[i - 1]
            for (j in 1..b.length) {
                val cost = if (ca == b[j - 1]) 0 else 1
                cur[j] = minOf(
                    cur[j - 1] + 1,
                    prev[j] + 1,
                    prev[j - 1] + cost,
                )
            }
            System.arraycopy(cur, 0, prev, 0, cur.size)
        }
        return prev[b.length]
    }

    private fun countBigrams(text: String): Map<String, Int> {
        val counts = HashMap<String, Int>()
        for (i in 0 until text.length - 1) {
            val key = text.substring(i, i + 2)
            counts[key] = (counts[key] ?: 0) + 1
        }
        return counts
    }

    private fun bigramDice(target: TargetText, other: String): Double {
        val otherBigrams = countBigrams(other)
        var common = 0
        for ((key, countA) in target.bigrams) {
            val countB = otherBigrams[key] ?: continue
            common += minOf(countA, countB)
        }
        val total = (target.normalized.length - 1) + (other.length - 1)
        return if (total == 0) 0.0 else 2.0 * common / total
    }

    /**
     * 封面 URL 归一化（仅用于候选去重/冲突判定，不改变最终返回给用户的原始 URL）：
     * 统一 https、主机小写、去查询参数与 fragment、去路径末段的 `@`/`!` 图片处理后缀、去末尾斜杠。
     */
    internal fun canonicalCoverUrl(url: String): String {
        var u = url.trim()
        if (u.startsWith("http://", ignoreCase = true)) {
            u = "https://" + u.substring(7)
        }
        val queryIndex = u.indexOf('?')
        if (queryIndex >= 0) u = u.substring(0, queryIndex)
        val fragmentIndex = u.indexOf('#')
        if (fragmentIndex >= 0) u = u.substring(0, fragmentIndex)
        val lastSlash = u.lastIndexOf('/')
        val atIndex = u.lastIndexOf('@')
        if (atIndex > lastSlash) u = u.substring(0, atIndex)
        val bangIndex = u.lastIndexOf('!')
        if (bangIndex > lastSlash && bangIndex < u.length) u = u.substring(0, bangIndex)
        val schemeEnd = u.indexOf("://")
        if (schemeEnd >= 0) {
            val hostStart = schemeEnd + 3
            val pathStart = u.indexOf('/', hostStart).let { if (it < 0) u.length else it }
            u = u.substring(0, hostStart).lowercase() +
                u.substring(hostStart, pathStart).lowercase() +
                u.substring(pathStart)
        }
        return u.trimEnd('/')
    }
}
