package io.legado.app.ui.association

import android.os.Bundle
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.legado.app.R
import io.legado.app.base.BaseComposeActivity
import io.legado.app.feature.rss.source.RssSourceImportDialog
import io.legado.app.lib.dialogs.alert
import io.legado.app.ui.main.MainActivity
import io.legado.app.utils.UrlSafety
import io.legado.app.utils.showDialogFragment
import kotlinx.coroutines.flow.MutableStateFlow
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.Locale

/**
 * 网络一键导入
 * 格式: legado://import/{path}?src={url}
 */
class OnLineImportActivity : BaseComposeActivity(transparent = true, imageBg = false) {

    private val viewModel by viewModels<OnLineImportViewModel>()
    private val rssImportSource = MutableStateFlow<String?>(null)

    @Composable
    override fun Content() {
        val source by rssImportSource.collectAsStateWithLifecycle()
        source?.let { RssSourceImportDialog(it, onClose = ::finish) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        viewModel.successLive.observe(this) {
            when (it.first) {
                "bookSource" -> openComposeBookSourceImport(it.second)
                "rssSource" -> rssImportSource.value = it.second
                "replaceRule" -> showDialogFragment(
                    ImportReplaceRuleDialog(it.second, true)
                )
                "httpTts" -> showDialogFragment(
                    ImportHttpTtsDialog(it.second, true)
                )
                "theme" -> showDialogFragment(
                    ImportThemeDialog(it.second, true)
                )
                "txtRule" -> showDialogFragment(
                    ImportTxtTocRuleDialog(it.second, true)
                )
                "dictRule" -> showDialogFragment(
                    ImportDictRuleDialog(it.second, true)
                )
            }
        }
        viewModel.errorLive.observe(this) {
            finallyDialog(getString(R.string.error), it)
        }
        intent.data?.let {
            val url = it.getQueryParameter("src")
            if (url.isNullOrEmpty()) {
                finish()
                return
            }
            // 深链可被任意应用/网页唤起：只允许公网 http(s) 地址，避免 SSRF 与本地文件读取。
            if (!UrlSafety.isAllowedRemoteUrl(url)) {
                alert(getString(R.string.error), "仅支持导入 http/https 公网链接") {
                    okButton()
                    onDismiss { finish() }
                }
                return
            }
            // 气泡包单独前置：兼容 ARC 的 `legado://import/bubblePackage` 与遗留 `legado:///bubble`，
            // 两者 path 大小写不固定，直接进气泡包导入，不能落到 determineType 的 readConfig 分支
            if (isBubbleImportPath(it.path)) {
                confirmImport(url, "段评气泡包") { importBubblePack(url) }
                return
            }
            when (it.path) {
                "/bookSource" -> openComposeBookSourceImport(url)

                "/rssSource" -> rssImportSource.value = url

                "/replaceRule" -> showDialogFragment(
                    ImportReplaceRuleDialog(url, true)
                )
                "/textTocRule" -> showDialogFragment(
                    ImportTxtTocRuleDialog(url, true)
                )
                "/httpTTS" -> showDialogFragment(
                    ImportHttpTtsDialog(url, true)
                )
                "/dictRule" -> showDialogFragment(
                    ImportDictRuleDialog(url, true)
                )
                "/theme" -> showDialogFragment(
                    ImportThemeDialog(url, true)
                )

                "/readConfig" -> confirmImport(url, "排版配置") {
                    viewModel.getBytes(url) { bytes ->
                        viewModel.importReadConfig(bytes, this::finallyDialog)
                    }
                }
                "/addToBookshelf" -> showDialogFragment(
                    AddToBookshelfDialog(url, true)
                )
                "/importonline" -> when (it.host) {
                    "booksource" -> openComposeBookSourceImport(url)
                    "rsssource" -> rssImportSource.value = url
                    "replace" -> showDialogFragment(
                        ImportReplaceRuleDialog(url, true)
                    )
                    "bubble", "bubblepack" -> confirmImport(url, "段评气泡包") {
                        importBubblePack(url)
                    }
                    else -> confirmImport(url, "链接内容") {
                        viewModel.determineType(url, this::finallyDialog)
                    }
                }
                else -> confirmImport(url, "链接内容") {
                    viewModel.determineType(url, this::finallyDialog)
                }
            }
        }
    }

    /** 无预览界面的导入动作（排版配置、气泡包、按内容判断类型）先弹确认，显示来源主机。 */
    private fun confirmImport(url: String, what: String, action: () -> Unit) {
        val host = url.toHttpUrlOrNull()?.host ?: url
        alert("导入确认", "将从 $host 导入$what，是否继续？") {
            yesButton { action() }
            noButton { finish() }
            onCancelled { finish() }
        }
    }

    /** ARC 的 `legado://import/bubblePackage` 与遗留 `legado:///bubble` 都导向气泡包导入。 */
    private fun isBubbleImportPath(path: String?): Boolean = when (path?.lowercase(Locale.ROOT)) {
        "/bubblepack", "/bubblepackage", "/bubble" -> true
        else -> false
    }

    private fun importBubblePack(url: String) {
        viewModel.getBytes(url) { bytes ->
            viewModel.importBubblePack(bytes, this::finallyDialog)
        }
    }

    private fun finallyDialog(title: String, msg: String) {
        alert(title, msg) {
            okButton()
            onDismiss {
                finish()
            }
        }
    }

    private fun openComposeBookSourceImport(source: String) {
        startActivity(MainActivity.createBookSourceManageIntent(this, source))
        finish()
    }

}
