package io.legado.app.model

import io.legado.app.constant.AppPattern
import org.mozilla.javascript.CompilerEnvirons
import org.mozilla.javascript.Context
import org.mozilla.javascript.EvaluatorException
import org.mozilla.javascript.Parser

/**
 * 默认封面源（封面规则）的静态校验。
 *
 * 保存前与运行前各校验一次：只做格式/语法检查，不联网、不执行脚本。
 * JS 片段的切分口径与 [io.legado.app.model.analyzeRule.AnalyzeRule] 一致
 * （`<js>…</js>` 或 `@js:` 之后全部视为 JS）。
 */
object CoverRuleValidator {

    sealed interface Result {
        data object Valid : Result
        data object BlankFields : Result
        data object InvalidSearchUrl : Result
        data class InvalidScript(val detail: String) : Result
    }

    fun validate(searchUrl: String, coverRule: String): Result {
        val url = searchUrl.trim()
        val rule = coverRule.trim()
        if (url.isEmpty() || rule.isEmpty()) return Result.BlankFields
        if (!isSupportedSearchUrl(url)) return Result.InvalidSearchUrl
        val syntaxError = findJsSyntaxError(rule)
        return if (syntaxError == null) Result.Valid else Result.InvalidScript(syntaxError)
    }

    /** 搜索 URL 必须是 http(s) 地址、data: 地址，或含 `{{…}}` 模板的地址。 */
    fun isSupportedSearchUrl(searchUrl: String): Boolean {
        val url = searchUrl.trim()
        if (url.isEmpty()) return false
        val lower = url.lowercase()
        return lower.startsWith("http://") ||
            lower.startsWith("https://") ||
            lower.startsWith("data:") ||
            url.contains("{{")
    }

    /** 返回第一段 JS 的语法错误描述；没有 JS 片段或语法正确时返回 null。 */
    fun findJsSyntaxError(coverRule: String): String? {
        val environment = CompilerEnvirons().apply {
            languageVersion = Context.VERSION_ES6
        }
        for (match in AppPattern.JS_PATTERN.findAll(coverRule)) {
            val script = match.groupValues[2].ifEmpty { match.groupValues[1] }
            if (script.isBlank()) continue
            try {
                Parser(environment).parse(script, SCRIPT_NAME, 1)
            } catch (e: EvaluatorException) {
                return e.message ?: e.javaClass.simpleName
            }
        }
        return null
    }

    private const val SCRIPT_NAME = "cover-rule"
}
