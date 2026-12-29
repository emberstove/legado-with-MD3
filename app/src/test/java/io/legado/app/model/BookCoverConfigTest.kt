package io.legado.app.model

import android.app.Application
import io.legado.app.help.CacheManager
import io.legado.app.support.InMemoryAppDatabaseFixture
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import splitties.init.injectAsAppCtx

/**
 * BookCover 封面匹配配置读写基线：默认值、归一化、回退默认时清理存储。
 * 仅覆盖纯配置路径，不触发书源搜索与网络。
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class BookCoverConfigTest {

    private companion object {
        // 与 BookCover 内部常量保持一致，用于测试隔离清理。
        const val MATCH_KEY = "legadoCoverMatchConfig"
    }

    private lateinit var fixture: InMemoryAppDatabaseFixture

    @Before
    fun setUp() {
        RuntimeEnvironment.getApplication().injectAsAppCtx()
        fixture = InMemoryAppDatabaseFixture(RuntimeEnvironment.getApplication())
        CacheManager.delete(MATCH_KEY)
    }

    @After
    fun tearDown() {
        CacheManager.delete(MATCH_KEY)
        fixture.close()
    }

    @Test
    fun `cover match config defaults when nothing stored`() {
        val config = BookCover.getCoverMatchConfig()
        assertTrue(config.enabled)
        assertEquals(CoverSourceMatcher.DEFAULT_THRESHOLD, config.threshold)
        assertEquals(CoverSourceMatcher.ConflictStrategy.BEST_SCORE.key, config.conflictStrategy)
    }

    @Test
    fun `cover match config round trip and normalizes invalid values`() {
        BookCover.saveCoverMatchConfig(
            BookCover.CoverMatchConfig(
                enabled = false,
                threshold = 0.42f,
                conflictStrategy = "unknown_strategy",
            )
        )
        val saved = BookCover.getCoverMatchConfig()
        assertFalse(saved.enabled)
        assertEquals(CoverSourceMatcher.MIN_THRESHOLD, saved.threshold)
        assertEquals(CoverSourceMatcher.ConflictStrategy.BEST_SCORE.key, saved.conflictStrategy)

        BookCover.saveCoverMatchConfig(
            BookCover.CoverMatchConfig(
                enabled = true,
                threshold = 1.5f,
                conflictStrategy = CoverSourceMatcher.ConflictStrategy.STRICT_AUTHOR.key,
            )
        )
        val clamped = BookCover.getCoverMatchConfig()
        assertEquals(CoverSourceMatcher.MAX_THRESHOLD, clamped.threshold)
        assertEquals(
            CoverSourceMatcher.ConflictStrategy.STRICT_AUTHOR.key,
            clamped.conflictStrategy,
        )
    }

    @Test
    fun `saving default cover match config clears stored key`() {
        BookCover.saveCoverMatchConfig(
            BookCover.CoverMatchConfig(enabled = false, threshold = 0.7f)
        )
        assertEquals(false, BookCover.getCoverMatchConfig().enabled)

        BookCover.saveCoverMatchConfig(BookCover.CoverMatchConfig())
        assertNull(CacheManager.get(MATCH_KEY, onlyDisk = true))
        assertEquals(BookCover.CoverMatchConfig(), BookCover.getCoverMatchConfig())
    }
}
