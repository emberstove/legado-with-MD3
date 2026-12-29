package io.legado.app.model

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CoverRuleValidatorTest {

    @Test
    fun presetDefaultRuleIsValid() {
        val file = File("src/main/assets/defaultData/coverRule.json")
        assertTrue("预设封面规则文件不存在: ${file.absolutePath}", file.exists())
        val json = JsonParser.parseString(file.readText()).asJsonObject
        val searchUrl = json.get("searchUrl").asString
        val coverRule = json.get("coverRule").asString
        assertEquals(CoverRuleValidator.Result.Valid, CoverRuleValidator.validate(searchUrl, coverRule))
    }

    @Test
    fun blankFieldsAreRejected() {
        assertEquals(
            CoverRuleValidator.Result.BlankFields,
            CoverRuleValidator.validate(" ", "@js: book.name"),
        )
        assertEquals(
            CoverRuleValidator.Result.BlankFields,
            CoverRuleValidator.validate("https://example.test/search", "\n"),
        )
    }

    @Test
    fun searchUrlMustBeHttpDataOrTemplate() {
        assertEquals(
            CoverRuleValidator.Result.InvalidSearchUrl,
            CoverRuleValidator.validate("ftp://example.test/search", "@js: book.name"),
        )
        assertEquals(
            CoverRuleValidator.Result.InvalidSearchUrl,
            CoverRuleValidator.validate("example.test/search", "@js: book.name"),
        )
        assertEquals(
            CoverRuleValidator.Result.Valid,
            CoverRuleValidator.validate("https://example.test/search?q={{key}}", "@js: book.name"),
        )
        assertEquals(
            CoverRuleValidator.Result.Valid,
            CoverRuleValidator.validate("{{host}}/search?q={{key}}", "@js: book.name"),
        )
        assertEquals(
            CoverRuleValidator.Result.Valid,
            CoverRuleValidator.validate("data:;base64,{{java.base64Encode(key)}}", "@js: book.name"),
        )
    }

    @Test
    fun jsSyntaxErrorIsReported() {
        val result = CoverRuleValidator.validate(
            "https://example.test/search",
            "@js:\nvar cover = ;",
        )
        assertTrue(result is CoverRuleValidator.Result.InvalidScript)
        assertNotNull((result as CoverRuleValidator.Result.InvalidScript).detail)
    }

    @Test
    fun jsBlockSyntaxErrorIsReported() {
        val result = CoverRuleValidator.validate(
            "https://example.test/search",
            "封面选择<js>if (book.name) { return </js>",
        )
        assertTrue(result is CoverRuleValidator.Result.InvalidScript)
    }

    @Test
    fun validJsAndNonJsRulesPass() {
        assertEquals(
            CoverRuleValidator.Result.Valid,
            CoverRuleValidator.validate(
                "https://example.test/search",
                "@js:let [a, b] = [1, 2]; const f = x => `\${x}`; f(a + b)",
            ),
        )
        // 非 JS 规则（CSS/JSONPath 等）无法静态校验，放行交给运行时
        assertEquals(
            CoverRuleValidator.Result.Valid,
            CoverRuleValidator.validate("https://example.test/search", "$.data.cover"),
        )
        assertNull(CoverRuleValidator.findJsSyntaxError("$.data.cover"))
    }
}
