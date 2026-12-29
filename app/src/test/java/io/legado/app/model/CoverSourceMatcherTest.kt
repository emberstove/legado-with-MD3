package io.legado.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CoverSourceMatcherTest {

    private fun candidate(name: String, author: String, cover: String) =
        CoverSourceMatcher.RawCandidate(name, author, cover)

    @Test
    fun exactMatchWinsOverFuzzyCandidate() {
        val result = CoverSourceMatcher.match(
            bookName = "诡秘之主",
            bookAuthor = "作者：爱潜水的乌贼",
            candidates = listOf(
                candidate("诡秘之主（精校版）", "爱潜水的乌贼", "https://img/fuzzy.jpg"),
                candidate("诡秘之主", "爱潜水的乌贼", "https://img/exact.jpg"),
                candidate("诡秘之主", "其他作者", "https://img/other.jpg"),
            ),
        ) as CoverSourceMatcher.Result.Matched
        assertEquals(false, result.fuzzy)
        assertEquals("https://img/exact.jpg", result.candidate.coverUrl)
        assertTrue(result.candidate.exactTitle)
        assertTrue(result.candidate.exactAuthor)
    }

    @Test
    fun exactTitleFallbackKeepsOriginalPriority() {
        val result = CoverSourceMatcher.match(
            bookName = "诡秘之主",
            bookAuthor = "爱潜水的乌贼",
            candidates = listOf(
                candidate("诡秘之主（精校版）", "爱潜水的乌贼", "https://img/fuzzy.jpg"),
                candidate("诡秘之主", "其他作者", "https://img/exact-title.jpg"),
            ),
        ) as CoverSourceMatcher.Result.Matched
        assertEquals(false, result.fuzzy)
        assertEquals("https://img/exact-title.jpg", result.candidate.coverUrl)
        assertTrue(result.candidate.exactTitle)
        assertEquals(false, result.candidate.exactAuthor)
    }

    @Test
    fun fuzzyMatchNormalizesTitleAndRespectsThreshold() {
        val candidates = listOf(
            candidate("《诡秘之主》（精校版）", "爱潜水的乌贼", "https://img/clean.jpg"),
            candidate("诡秘之主 番外", "爱潜水的乌贼", "https://img/extra.jpg"),
        )
        val strict = CoverSourceMatcher.match(
            bookName = "诡秘之主",
            bookAuthor = "爱潜水的乌贼",
            candidates = candidates,
        ) as CoverSourceMatcher.Result.Matched
        assertTrue(strict.fuzzy)
        assertEquals("https://img/clean.jpg", strict.candidate.coverUrl)
        assertEquals(1, strict.candidates.size)

        val relaxed = CoverSourceMatcher.match(
            bookName = "诡秘之主",
            bookAuthor = "爱潜水的乌贼",
            candidates = candidates,
            options = CoverSourceMatcher.Options(threshold = 0.70f),
        ) as CoverSourceMatcher.Result.Matched
        assertEquals("https://img/clean.jpg", relaxed.candidate.coverUrl)
        assertEquals(2, relaxed.candidates.size)
        assertTrue(relaxed.candidates[0].score >= relaxed.candidates[1].score)
    }

    @Test
    fun thresholdCanRejectOrAcceptCandidate() {
        val candidates = listOf(
            candidate("斗破苍穹外传", "天蚕土豆", "https://img/sequel.jpg"),
        )
        val strict = CoverSourceMatcher.match(
            bookName = "斗破苍穹",
            bookAuthor = "天蚕土豆",
            candidates = candidates,
            options = CoverSourceMatcher.Options(threshold = 0.80f),
        )
        assertEquals(CoverSourceMatcher.Result.NotFound, strict)

        val relaxed = CoverSourceMatcher.match(
            bookName = "斗破苍穹",
            bookAuthor = "天蚕土豆",
            candidates = candidates,
            options = CoverSourceMatcher.Options(threshold = 0.50f),
        )
        assertTrue(relaxed is CoverSourceMatcher.Result.Matched)
    }

    @Test
    fun conflictStrategiesHandleEqualCandidates() {
        val candidates = listOf(
            candidate("诡秘之主（精校版）", "爱潜水的乌贼", "https://img/a.jpg"),
            candidate("诡秘之主（校对版）", "爱潜水的乌贼", "https://img/b.jpg"),
        )
        val best = CoverSourceMatcher.match(
            bookName = "诡秘之主",
            bookAuthor = "爱潜水的乌贼",
            candidates = candidates,
            options = CoverSourceMatcher.Options(
                conflictStrategy = CoverSourceMatcher.ConflictStrategy.BEST_SCORE
            ),
        ) as CoverSourceMatcher.Result.Matched
        assertEquals("https://img/a.jpg", best.candidate.coverUrl)
        assertEquals(2, best.candidates.size)

        val margin = CoverSourceMatcher.match(
            bookName = "诡秘之主",
            bookAuthor = "爱潜水的乌贼",
            candidates = candidates,
            options = CoverSourceMatcher.Options(
                conflictStrategy = CoverSourceMatcher.ConflictStrategy.REQUIRE_MARGIN
            ),
        )
        assertTrue(margin is CoverSourceMatcher.Result.Ambiguous)

        val strictAuthor = CoverSourceMatcher.match(
            bookName = "诡秘之主",
            bookAuthor = "爱潜水的乌贼",
            candidates = candidates,
            options = CoverSourceMatcher.Options(
                conflictStrategy = CoverSourceMatcher.ConflictStrategy.STRICT_AUTHOR
            ),
        )
        assertTrue(strictAuthor is CoverSourceMatcher.Result.Matched)
    }

    @Test
    fun strictAuthorRejectsAuthorMismatchWhenThresholdRelaxed() {
        val candidates = listOf(
            candidate("诡秘之主（精校版）", "其他作者", "https://img/other.jpg"),
        )
        val best = CoverSourceMatcher.match(
            bookName = "诡秘之主",
            bookAuthor = "爱潜水的乌贼",
            candidates = candidates,
            options = CoverSourceMatcher.Options(
                threshold = 0.70f,
                conflictStrategy = CoverSourceMatcher.ConflictStrategy.BEST_SCORE,
            ),
        )
        assertTrue(best is CoverSourceMatcher.Result.Matched)

        val strict = CoverSourceMatcher.match(
            bookName = "诡秘之主",
            bookAuthor = "爱潜水的乌贼",
            candidates = candidates,
            options = CoverSourceMatcher.Options(
                threshold = 0.70f,
                conflictStrategy = CoverSourceMatcher.ConflictStrategy.STRICT_AUTHOR,
            ),
        )
        assertTrue(strict is CoverSourceMatcher.Result.Ambiguous)
    }

    @Test
    fun coverUrlVariantsAreDeduplicatedBeforeConflictCheck() {
        val candidates = listOf(
            candidate("诡秘之主（精校版）", "爱潜水的乌贼", "http://img.example.com/cover.jpg?w=200"),
            candidate("诡秘之主（校对版）", "爱潜水的乌贼", "https://img.example.com/cover.jpg@webp"),
        )
        val result = CoverSourceMatcher.match(
            bookName = "诡秘之主",
            bookAuthor = "爱潜水的乌贼",
            candidates = candidates,
            options = CoverSourceMatcher.Options(
                conflictStrategy = CoverSourceMatcher.ConflictStrategy.REQUIRE_MARGIN
            ),
        ) as CoverSourceMatcher.Result.Matched
        assertEquals(1, result.candidates.size)
    }

    @Test
    fun disabledFuzzyMatchingReturnsNotFoundWithoutExactMatch() {
        val result = CoverSourceMatcher.match(
            bookName = "诡秘之主",
            bookAuthor = "爱潜水的乌贼",
            candidates = listOf(
                candidate("诡秘之主（精校版）", "爱潜水的乌贼", "https://img/a.jpg"),
            ),
            options = CoverSourceMatcher.Options(fuzzyEnabled = false),
        )
        assertEquals(CoverSourceMatcher.Result.NotFound, result)
    }

    @Test
    fun blankCoverOrEmptyCandidatesReturnsNotFound() {
        assertEquals(
            CoverSourceMatcher.Result.NotFound,
            CoverSourceMatcher.match("诡秘之主", "爱潜水的乌贼", emptyList()),
        )
        assertEquals(
            CoverSourceMatcher.Result.NotFound,
            CoverSourceMatcher.match(
                "诡秘之主",
                "爱潜水的乌贼",
                listOf(candidate("诡秘之主", "爱潜水的乌贼", " ")),
            ),
        )
    }

    @Test
    fun normalizationStripsFullWidthAndPunctuation() {
        assertEquals("诡秘之主", CoverSourceMatcher.normalizeTitle("《诡秘之主》（精校版）"))
        assertEquals("abc123", CoverSourceMatcher.normalizeTitle("ＡＢＣ　１２３"))
        assertEquals("爱潜水的乌贼", CoverSourceMatcher.normalizeAuthor("作者：爱潜水的乌贼"))
        assertEquals(
            "https://img.example.com/cover.jpg",
            CoverSourceMatcher.canonicalCoverUrl("HTTP://IMG.Example.com/cover.jpg!cover?x=1#top"),
        )
    }
}
