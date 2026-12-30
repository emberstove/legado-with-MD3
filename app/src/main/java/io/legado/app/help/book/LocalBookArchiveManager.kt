package io.legado.app.help.book

import android.content.ContentUris
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.util.Log
import android.widget.Toast
import androidx.documentfile.provider.DocumentFile
import io.legado.app.R
import io.legado.app.constant.AppLog
import io.legado.app.domain.gateway.ImportBookSettingsGateway
import io.legado.app.utils.openOutputStreamCompat
import io.legado.app.utils.openInputStreamCompat
import io.legado.app.utils.FileDoc
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.core.context.GlobalContext
import splitties.init.appCtx
import java.io.File

/**
 * 本地 TXT 归档：导入时移入用户指定的 SAF 归档目录（单层根目录，不再按分类建子文件夹）。
 *
 * 归档后分类只保存在书籍的 group 字段中，改分组不移动文件、不改 bookUrl。
 * 剪切语义为「先复制到归档目录、再删除源文件」：复制并校验成功即把书籍主键重绑定到新 URI，
 * 删除源失败只记日志，不影响阅读；复制失败则源文件和已有书籍记录均保持不变。
 */
object LocalBookArchiveManager {

    private const val TAG = "LocalBookArchive"
    private const val AUTHORITY_EXTERNAL_STORAGE = "com.android.externalstorage.documents"
    private const val AUTHORITY_DOWNLOADS = "com.android.providers.downloads.documents"
    private const val AUTHORITY_MEDIA = "com.android.providers.media.documents"

    /** 删除源文件的结果，便于调用方区分「权限不足」与「来源只是其他应用的只读共享副本」。 */
    enum class DeleteOutcome {
        DELETED,
        ALREADY_GONE,
        PERMISSION_DENIED,
        SHARED_COPY,
        SIZE_MISMATCH,
        FAILED,
    }

    private val settingsGateway: ImportBookSettingsGateway
        get() = GlobalContext.get().get()

    private val settings
        get() = settingsGateway.currentSettings

    private fun rootUri(): Uri? =
        settings.txtArchiveTreeUri?.takeIf { it.isNotBlank() }?.let { runCatching { Uri.parse(it) }.getOrNull() }

    fun isEnabled(): Boolean = settings.txtArchiveEnabled && rootUri() != null

    private fun rootDocument(): DocumentFile? {
        val uri = rootUri() ?: return null
        return runCatching {
            if (uri.scheme == "content") {
                DocumentFile.fromTreeUri(appCtx, uri)?.takeIf { it.exists() && it.canRead() && it.canWrite() }
            } else {
                val dir = File(uri.path ?: return null)
                if (!dir.isDirectory || !dir.canRead() || !dir.canWrite()) return null
                DocumentFile.fromFile(dir)
            }
        }.getOrNull()
    }

    /** 判断某个 URI 是否已位于归档空间内（含归档根目录及其下任何子目录）。 */
    private fun isUnderArchive(uri: Uri): Boolean {
        val root = rootUri() ?: return false
        if (root.scheme != "content" || uri.scheme != "content") {
            return runCatching {
                val rootDir = File(root.path ?: return false).canonicalFile
                val target = File(uri.path ?: return false).canonicalFile
                target == rootDir || target.path.startsWith(rootDir.path + File.separator)
            }.getOrDefault(false)
        }
        if (root.authority != uri.authority) return false
        val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(root) }.getOrNull() ?: return false
        val docId = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull() ?: return false
        return docId == rootDocId || docId.startsWith("$rootDocId/")
    }

    /**
     * 对外判断：该 URI 是否已在归档空间内（归档未启用时恒为 false）。
     * 调用方据此跳过归档复制，直接按原 URI 入库，避免产生 "(1)" 副本重复书。
     */
    fun isArchiveUri(uri: Uri): Boolean = isEnabled() && isUnderArchive(uri)

    /** 导入新的本地 TXT 时调用，返回归档后的 URI；未启用、非 TXT 或失败时返回 null。 */
    fun archiveImportedTxt(source: Uri, fileName: String, expectedSize: Long? = null): Uri? {
        if (!isEnabled() || !isTxt(fileName) || isUnderArchive(source)) return null
        val dir = rootDocument() ?: return null
        // 归档目录里已有同名文件且内容一致：直接复用它，不生成 "(1)" 副本——
        // 书架那条同名书本来就指向这份文件，重新导入应当走「同 bookUrl 更新」路径。
        // 只比字节数会让「同名同大小但不同内容」的 TXT 误复用，因此再做流式内容比对。
        dir.findFile(fileName)?.let { existing ->
            if (isSameSize(expectedSize, existing.length()) &&
                sameContent(source, existing.uri, expectedSize)
            ) {
                return existing.uri
            }
        }
        return copyToDirectory(source, dir, fileName, expectedSize)?.uri
    }

    /**
     * 外部打开/分享的 TXT：直接复制到归档根目录并返回新 URI，由调用方在入库成功后删除最原始来源。
     * 已在归档目录内的文件不重复搬运；归档目录已有同名文件且内容一致时直接复用该文件
     * （书架同名书走「同 bookUrl 更新」路径，不生成 "(1)" 副本）；
     * 未启用、非 TXT 或失败时返回 null 让调用方回落原流程。
     */
    fun archiveExternalTxt(source: Uri): Uri? {
        if (!isEnabled() || isUnderArchive(source)) return null
        val doc = runCatching { FileDoc.fromUri(source, false) }.getOrNull() ?: return null
        if (!isTxt(doc.name) || doc.size <= 0L) return null
        val dir = rootDocument() ?: return null
        dir.findFile(doc.name)?.let { existing ->
            if (existing.length() == doc.size && sameContent(source, existing.uri, doc.size)) {
                return existing.uri
            }
        }
        return copyToDirectory(source, dir, doc.name, doc.size)?.uri
    }

    private fun isSameSize(expected: Long?, actual: Long): Boolean =
        expected == null || expected <= 0L || expected == actual

    /** 流式逐块比对两个 URI 的内容；任一打不开或读取异常时保守返回 false，走复制路径。 */
    private fun sameContent(source: Uri, existing: Uri, expectedSize: Long?): Boolean {
        val left = runCatching { source.openInputStreamCompat(appCtx) }.getOrNull() ?: return false
        val right = runCatching { existing.openInputStreamCompat(appCtx) }.getOrNull()
        if (right == null) {
            runCatching { left.close() }
            return false
        }
        return try {
            val bufA = ByteArray(64 * 1024)
            val bufB = ByteArray(64 * 1024)
            var consumed = 0L
            var readA: Int
            var readB: Int
            do {
                readA = left.read(bufA)
                readB = right.read(bufB)
                if (readA != readB) return false
                if (readA > 0) {
                    for (i in 0 until readA) {
                        if (bufA[i] != bufB[i]) return false
                    }
                    consumed += readA
                }
            } while (readA > 0)
            expectedSize == null || expectedSize <= 0L || consumed == expectedSize
        } catch (e: Exception) {
            Log.w(TAG, "Content compare failed: ${e.javaClass.simpleName}: ${e.localizedMessage}")
            false
        } finally {
            runCatching { left.close() }
            runCatching { right.close() }
        }
    }

    private fun parseBookUri(bookUrl: String): Uri? = runCatching {
        if (bookUrl.startsWith("content://") || bookUrl.startsWith("file://")) Uri.parse(bookUrl)
        else Uri.fromFile(File(bookUrl))
    }.getOrNull()

    private fun isTxt(fileName: String?): Boolean = fileName?.endsWith(".txt", ignoreCase = true) == true

    /**
     * 入库成功后的统一收尾：删除最原始来源并按结果提示。
     * 固定在应用级协程上执行——调用方 Activity 入库成功后会立即 finish() 跳阅读页，
     * 挂在生命周期作用域上会被取消，导致删源丢失或被误报成导入失败。
     */
    fun postImportDeleteSourceAsync(source: Uri, archivedUri: Uri) {
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            val copiedSize = runCatching {
                if (archivedUri.scheme == "file") {
                    File(archivedUri.path.orEmpty()).length()
                } else {
                    DocumentFile.fromSingleUri(appCtx, archivedUri)?.length()
                }
            }.getOrNull()?.takeIf { it > 0L }
            // 用归档副本的实际字节数校验源文件，避免误删同名但内容不同的文件
            val outcome = deleteSourceDetailed(source, copiedSize)
            val messageRes = when (outcome) {
                DeleteOutcome.DELETED, DeleteOutcome.ALREADY_GONE -> null
                DeleteOutcome.SHARED_COPY -> R.string.txt_archive_delete_shared_s
                DeleteOutcome.PERMISSION_DENIED -> R.string.txt_archive_delete_permission_s
                else -> R.string.txt_archive_delete_failed_s
            }
            messageRes?.let {
                // 入库后会自动跳到阅读页，普通 Toast 一闪而过，这里用长时提示说明源文件未删除的原因
                withContext(Dispatchers.Main) {
                    Toast.makeText(appCtx, it, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun copyToDirectory(
        source: Uri,
        targetDir: DocumentFile,
        desiredName: String,
        expectedSize: Long? = null,
    ): DocumentFile? {
        return runCatching {
            val name = uniqueFileName(targetDir, desiredName)
            val mime = if (isTxt(name)) "text/plain" else "application/octet-stream"
            val dest = targetDir.createFile(mime, name) ?: error("Cannot create archive file: $name")
            val copied = try {
                val inputStream = if (source.scheme == "content") {
                    appCtx.contentResolver.openInputStream(source)
                } else {
                    File(source.path.orEmpty()).inputStream()
                }
                inputStream?.use { input ->
                    dest.uri.openOutputStreamCompat(appCtx)?.use { output ->
                        input.copyTo(output)
                    }
                } ?: error("Cannot open archive stream: $name")
            } catch (error: Throwable) {
                dest.delete()
                throw error
            }
            if (copied <= 0L || (expectedSize != null && copied != expectedSize)) {
                dest.delete()
                error("Archived file size mismatch: $name ($copied != $expectedSize)")
            }
            dest
        }.onFailure {
            AppLog.put("LocalBookArchive copy failed: $desiredName\n${it.localizedMessage}", it)
        }.getOrNull()
    }

    /**
     * 归档重名导入（内容不同/记录失效）：若归档目录已存在同名文件，且书架里那条记录已
     * 读不到原文件（失效），就把旧文件删掉腾出原名，让这次导入按原名落位。
     * LocalBook 的查重按 bookUrl（含文件名）与 originName 匹配；一旦 uniqueFileName 改名成
     * "xxx (1).txt"，两条查重路径都会落空，直接裂出一条重复书——这里就是防止那个改名的分支。
     */
    fun clearStaleArchiveDuplicate(fileName: String): Boolean {
        if (!isEnabled() || !isTxt(fileName)) return false
        val dir = rootDocument() ?: return false
        val existing = dir.findFile(fileName) ?: return false
        return runCatching {
            if (!isUnderArchive(existing.uri)) return@runCatching false
            existing.delete()
        }.onFailure {
            AppLog.put("LocalBookArchive clear stale duplicate failed: $fileName\n${it.localizedMessage}", it)
        }.getOrDefault(false)
    }

    private fun uniqueFileName(dir: DocumentFile, desired: String): String {
        if (dir.findFile(desired) == null) return desired
        val dot = desired.lastIndexOf('.')
        val base = if (dot > 0) desired.substring(0, dot) else desired
        val ext = if (dot > 0) desired.substring(dot) else ""
        var index = 1
        while (true) {
            val candidate = "$base ($index)$ext"
            if (dir.findFile(candidate) == null) return candidate
            index++
        }
    }

    private fun isLocalFilesystemProvider(authority: String): Boolean =
        authority == AUTHORITY_EXTERNAL_STORAGE ||
            authority == AUTHORITY_DOWNLOADS ||
            authority == AUTHORITY_MEDIA

    /**
     * 外部打开的 TXT 是否需要“所有文件访问权限”才能删除源文件：
     * 仅当归档已启用、来源是本地存储的只读 content URI 且不在归档空间内时才需要。
     * 其他应用 FileProvider 共享出来的副本需要「所有文件访问权限」才能按路径删除，
     * 这里不额外弹该引导，只按已有权限尝试删除。
     */
    fun needsAllFilesAccessFor(source: Uri): Boolean {
        if (!isEnabled() || source.scheme != "content") return false
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        if (isUnderArchive(source) || Environment.isExternalStorageManager()) return false
        if (!isLocalFilesystemProvider(source.authority.orEmpty())) return false
        if (!isTxt(Uri.decode(source.toString()))) return false
        return runCatching {
            DocumentFile.fromSingleUri(appCtx, source)?.canWrite() != true
        }.getOrDefault(true)
    }

    /**
     * 删除源文件（剪切语义）。
     * 每一步都单独捕获异常：SAF 删除在只读授权下可能直接抛 SecurityException，
     * 不能让异常中断后续的按真实路径删除。
     */
    fun deleteSource(source: Uri, expectedSize: Long? = null): Boolean {
        val outcome = deleteSourceDetailed(source, expectedSize)
        return outcome == DeleteOutcome.DELETED || outcome == DeleteOutcome.ALREADY_GONE
    }

    fun deleteSourceDetailed(source: Uri, expectedSize: Long? = null): DeleteOutcome {
        Log.i(
            TAG,
            "deleteSource scheme=${source.scheme} authority=${source.authority} expectedSize=$expectedSize uri=$source"
        )
        val outcome = runCatching {
            deleteSourceInternal(source, expectedSize)
        }.onFailure {
            Log.e(TAG, "deleteSource threw for $source", it)
        }.getOrElse { DeleteOutcome.FAILED }
        Log.i(TAG, "deleteSource result=$outcome uri=$source")
        if (outcome != DeleteOutcome.DELETED && outcome != DeleteOutcome.ALREADY_GONE) {
            AppLog.put("LocalBookArchive source delete failed ($outcome): $source")
        }
        return outcome
    }

    private fun deleteSourceInternal(source: Uri, expectedSize: Long?): DeleteOutcome {
        if (source.scheme == "file") {
            return deleteLocalPath(source.path.orEmpty(), expectedSize)
        }
        if (source.scheme != "content") return DeleteOutcome.FAILED
        val authority = source.authority.orEmpty()
        val localProvider = isLocalFilesystemProvider(authority)
        // 1. SAF 删除：仅对可信的本地存储文档或归档空间内的文件尝试，
        //    避免对云端/第三方只读提供方发起删除调用
        if (localProvider || isUnderArchive(source)) {
            val safDeleted = runCatching {
                DocumentFile.fromSingleUri(appCtx, source)?.delete() == true
            }.onFailure {
                Log.w(TAG, "SAF delete failed: ${it.javaClass.simpleName}: ${it.localizedMessage}")
            }.getOrDefault(false)
            if (safDeleted) return DeleteOutcome.DELETED
        }
        // 2. 解析真实路径后按本地文件删除（需要“所有文件访问权限”）。
        //    其他应用的 FileProvider 常把真实路径编码在 URI 中，恢复解析以支持导入后删原文件；
        //    候选路径必须位于共享存储、存在且大小一致，最终 deleteLocalPath 还会核对文件名。
        val path = resolveLocalPath(source, expectedSize)
        if (path.isNullOrBlank()) {
            Log.w(TAG, "Cannot resolve local path for $source")
            return if (localProvider) DeleteOutcome.PERMISSION_DENIED else DeleteOutcome.SHARED_COPY
        }
        val expectedName = runCatching { DocumentFile.fromSingleUri(appCtx, source)?.name }.getOrNull()
            ?.takeIf { it.isNotBlank() }
        val outcome = deleteLocalPath(path, expectedSize, expectedName)
        Log.i(TAG, "deleteLocalPath path=$path outcome=$outcome")
        return outcome
    }

    private fun resolveLocalPath(uri: Uri, expectedSize: Long?): String? {
        if (uri.scheme == "file") return uri.path
        if (uri.scheme != "content") return null
        val authority = uri.authority.orEmpty()
        when (authority) {
            AUTHORITY_EXTERNAL_STORAGE -> {
                val docId = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull()
                return docId?.let(::externalStorageDocIdToPath)
            }
            AUTHORITY_DOWNLOADS -> {
                val docId = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull()
                if (docId != null) {
                    if (docId.startsWith("raw:")) return docId.removePrefix("raw:")
                    val id = docId.removePrefix("msf:").toLongOrNull()
                    if (id != null) {
                        val publicUri = ContentUris.withAppendedId(
                            Uri.parse("content://downloads/public_downloads"), id
                        )
                        queryDataColumn(publicUri)?.let { return it }
                    }
                }
            }
        }
        // MediaStore 文档及其他本地 content URI：直接查 _data 列拿真实路径
        queryDataColumn(uri)?.let { return it }
        // 其他应用的 FileProvider（如文件管理器、网盘客户端的“打开方式”）常把真实路径编码在 URI 中，
        // 例如 /external/Download/a.txt、/root/storage/emulated/0/...；
        // 只在解析出的文件存在、位于共享存储且字节数与来源一致时才采用，避免误删。
        return providerPathCandidates(uri).firstOrNull { candidate ->
            val file = File(candidate)
            file.exists() &&
                isSharedStoragePath(runCatching { file.canonicalPath }.getOrDefault(file.absolutePath)) &&
                (expectedSize == null || expectedSize <= 0L || file.length() == expectedSize)
        }
    }

    private fun providerPathCandidates(uri: Uri): List<String> {
        val result = mutableListOf<String>()
        val externalRoot = Environment.getExternalStorageDirectory().absolutePath
        val decoded = runCatching { Uri.decode(uri.toString()) }.getOrDefault(uri.toString())
        listOf("/storage/emulated/0/", "/storage/self/primary/", "/storage/0/").forEach { marker ->
            val index = decoded.indexOf(marker)
            if (index >= 0) {
                val tail = decoded.substring(index).substringBefore('?')
                result += if (marker == "/storage/emulated/0/") tail else externalRoot + "/" + tail.substringAfter(marker)
            }
        }
        val pathOnly = decoded.substringAfter("://").substringAfter('/', "")
        listOf("/sdcard/", "$externalRoot/").forEach { marker ->
            val index = pathOnly.indexOf(marker)
            if (index >= 0) result += pathOnly.substring(index)
        }
        val segments = uri.pathSegments ?: emptyList()
        if (segments.size >= 2) {
            val rest = segments.drop(1).joinToString("/")
            when (segments.first().lowercase()) {
                "external", "external_storage", "primary", "sdcard", "external_files" ->
                    result += "$externalRoot/$rest"
                "root" -> result += "/$rest"
                "storage" -> result += "/storage/$rest"
            }
        }
        return result.filter { it.startsWith("/") }.distinct()
    }

    private fun externalStorageDocIdToPath(docId: String): String? {
        val colon = docId.indexOf(':')
        val volume = if (colon >= 0) docId.substring(0, colon) else ""
        val relative = if (colon >= 0) docId.substring(colon + 1) else docId
        val root = when {
            volume.equals("primary", ignoreCase = true) -> Environment.getExternalStorageDirectory().absolutePath
            volume.equals("home", ignoreCase = true) -> Environment.getExternalStorageDirectory().absolutePath
            volume.isNotEmpty() -> "/storage/$volume"
            else -> return null
        }
        return if (relative.isEmpty()) root else "$root/$relative"
    }

    private fun queryDataColumn(uri: Uri): String? {
        return runCatching {
            appCtx.contentResolver.query(uri, arrayOf("_data"), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val index = cursor.getColumnIndex("_data")
                    if (index >= 0) cursor.getString(index) else null
                } else {
                    null
                }
            }
        }.onFailure {
            Log.w(TAG, "query _data failed for $uri: ${it.javaClass.simpleName}: ${it.localizedMessage}")
        }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    private fun deleteLocalPath(path: String, expectedSize: Long?, expectedName: String? = null): DeleteOutcome {
        if (path.isBlank()) return DeleteOutcome.FAILED
        val file = File(path)
        if (!file.exists()) return DeleteOutcome.ALREADY_GONE
        val canonical = runCatching { file.canonicalPath }.getOrDefault(file.absolutePath)
        if (!isSharedStoragePath(canonical)) return DeleteOutcome.SHARED_COPY
        if (expectedSize != null && expectedSize > 0L && file.length() != expectedSize) {
            return DeleteOutcome.SIZE_MISMATCH
        }
        if (expectedName != null && !file.name.equals(expectedName, ignoreCase = true)) {
            return DeleteOutcome.SIZE_MISMATCH
        }
        if (file.delete() || !file.exists()) return DeleteOutcome.DELETED
        return DeleteOutcome.PERMISSION_DENIED
    }

    /** 仅允许删除共享存储（内部存储模拟卡/存储卡）里的文件，且排除其他应用的私有目录。 */
    private fun isSharedStoragePath(path: String): Boolean {
        val externalRoot = Environment.getExternalStorageDirectory().absolutePath
        val normalized = when {
            path.startsWith("/storage/self/primary/") -> externalRoot + path.removePrefix("/storage/self/primary")
            path.startsWith("/sdcard/") -> externalRoot + path.removePrefix("/sdcard")
            else -> path
        }
        val shared = normalized.startsWith("$externalRoot/") ||
            Regex("^/storage/[0-9A-Fa-f-]{4,}/").containsMatchIn(normalized)
        if (!shared) return false
        if (normalized.contains("/Android/data/") || normalized.contains("/Android/obb/")) return false
        return true
    }
}
