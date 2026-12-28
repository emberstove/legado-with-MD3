package io.legado.app.feature.reader.core.transition

enum class ReaderAutoPageVisualMode {
    PROGRESSIVE,
    DISCRETE,
}

/** Keeps e-ink auto paging free of continuous frame updates, matching the legacy reader. */
object ReaderAutoPagePolicy {
    const val MIN_SPEED_SECONDS = 1
    const val MAX_SPEED_SECONDS = 90

    fun visualMode(isEInkMode: Boolean): ReaderAutoPageVisualMode =
        if (isEInkMode) ReaderAutoPageVisualMode.DISCRETE else ReaderAutoPageVisualMode.PROGRESSIVE

    /**
     * 运行时尊重用户已保存的速度值（上限仍为旧版的 120s）；
     * MAX_SPEED_SECONDS = 90 只约束设置页拉条的最高档，不改写历史已存值。
     */
    fun pageDurationMillis(speedSeconds: Int): Long =
        speedSeconds.coerceIn(MIN_SPEED_SECONDS, 120) * 1_000L

    /** Top edge for the legacy one-pixel reveal indicator. */
    fun indicatorTopPx(progressPx: Float, viewportHeightPx: Float): Float =
        (progressPx.coerceIn(0f, viewportHeightPx.coerceAtLeast(0f)) - 1f).coerceAtLeast(0f)
}
