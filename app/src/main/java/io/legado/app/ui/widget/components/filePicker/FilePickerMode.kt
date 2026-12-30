package io.legado.app.ui.widget.components.filePicker

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.webkit.MimeTypeMap
import androidx.activity.result.contract.ActivityResultContract
import io.legado.app.R
import io.legado.app.domain.gateway.OtherSettingsGateway
import io.legado.app.utils.RealPathUtil
import io.legado.app.utils.toastOnUi
import org.koin.core.context.GlobalContext
import java.io.File

/**
 * 文件/文件夹选择器的模式分派：
 * 开关关闭（默认）走系统 SAF 选择器，开启走应用内按真实路径浏览的选择器。
 * 两种模式都把结果统一为 [File]，因此各业务入口无需感知模式差异。
 */
internal object FilePickerMode {

    val useLocalPicker: Boolean
        get() = runCatching {
            GlobalContext.get().get<OtherSettingsGateway>().currentSettings.useLocalFilePicker
        }.getOrDefault(false)

    /** 系统 OpenDocument / OpenMultipleDocuments 使用的 MIME 类型数组 */
    fun mimeTypesOf(extensions: List<String>?): Array<String> {
        if (extensions.isNullOrEmpty()) return arrayOf("*/*")
        val map = MimeTypeMap.getSingleton()
        return extensions
            .mapNotNull { ext -> map.getMimeTypeFromExtension(ext.trim().trimStart('.').lowercase()) }
            .distinct()
            .toTypedArray()
            .ifEmpty { arrayOf("*/*") }
    }

    /** 系统 CreateDocument 使用的 MIME 类型 */
    fun mimeTypeOfName(suggestedName: String?): String {
        val ext = suggestedName?.substringAfterLast('.', "")?.lowercase().orEmpty()
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            ?: "application/octet-stream"
    }

    /** 系统 OpenDocumentTree 的初始目录 */
    fun initialTreeUri(startPath: String?): Uri? {
        val raw = startPath?.trim().orEmpty()
        if (raw.isEmpty()) return null
        if (raw.startsWith("content://")) {
            val uri = Uri.parse(raw)
            return uri.takeIf { it.authority == "com.android.externalstorage.documents" }
        }
        val path = if (raw.startsWith("file://")) Uri.parse(raw).path else raw
        val root = Environment.getExternalStorageDirectory().absolutePath
        // 非外部存储路径（如应用私有目录）不能拼成 primary: 的 tree URI，否则 DocumentsUI 打不开
        if (path.isNullOrEmpty() || !path.startsWith(root)) return null
        val relative = path.removePrefix(root).trimStart('/')
        if (relative.isEmpty()) return null
        val encoded = Uri.encode("primary:$relative", "/")
        return Uri.parse("content://com.android.externalstorage.documents/tree/$encoded")
    }

    fun resolveFile(context: Context, uri: Uri): File? {
        val path = if (uri.scheme == "file") uri.path else RealPathUtil.getPath(context, uri)
        val file = path?.let(::File) ?: return null
        // 打开模式下文件应已存在；保存模式下目标文件尚未创建，但父目录必须存在
        return file.takeIf { it.exists() || it.parentFile?.isDirectory == true }
    }

    fun resolveDir(context: Context, uri: Uri): File? {
        val path = if (uri.scheme == "file") {
            uri.path
        } else {
            RealPathUtil.getTreePath(uri) ?: RealPathUtil.getPath(context, uri)
        }
        return path?.let(::File)?.takeIf { it.isDirectory }
    }

    fun toastUnsupported(context: Context) {
        context.toastOnUi(R.string.file_picker_sys_path_unsupported)
    }
}

/** 动态指定 MIME 类型的系统「创建文档」契约 */
internal class CreateFileContract : ActivityResultContract<Pair<String, String>, Uri?>() {

    override fun createIntent(context: Context, input: Pair<String, String>): Intent =
        Intent(Intent.ACTION_CREATE_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType(input.first)
            .putExtra(Intent.EXTRA_TITLE, input.second)

    override fun parseResult(resultCode: Int, intent: Intent?): Uri? =
        if (resultCode == Activity.RESULT_OK) intent?.data else null
}
