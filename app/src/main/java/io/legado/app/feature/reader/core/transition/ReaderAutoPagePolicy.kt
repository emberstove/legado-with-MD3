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

    /** 与自动翻页设置页上限保持一致，历史 91~120s 值一律压回 90s。 */
    fun pageDurationMillis(speedSeconds: Int): Long =
        speedSeconds.coerceIn(MIN_SPEED_SECONDS, MAX_SPEED_SECONDS) * 1_000L

    /** Top edge for the legacy one-pixel reveal indicator. */
    fun indicatorTopPx(progressPx: Float, viewportHeightPx: Float): Float =
        (progressPx.coerceIn(0f, viewportHeightPx.coerceAtLeast(0f)) - 1f).coerceAtLeast(0f)
}
