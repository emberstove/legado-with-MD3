package io.legado.app.help.book

import android.content.ContentUris
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import io.legado.app.constant.AppLog
import io.legado.app.data.appDb
import io.legado.app.data.entities.Book
import io.legado.app.domain.gateway.ImportBookSettingsGateway
import io.legado.app.domain.model.LocalBookMetricInvalidation
import io.legado.app.utils.DocumentUtils
import io.legado.app.utils.FileDoc
import org.koin.core.context.GlobalContext
import splitties.init.appCtx
import java.io.File

/**
 * 本地 TXT 归档：导入时移入用户指定的 SAF 目录，改分组时移入与分类同名的子目录。
 *
 * 移动语义为「先复制到目标、再删除源文件」：复制成功即把书籍主键重绑定到新 URI，
 * 删除源失败只记日志，不影响阅读；复制失败则源文件和已有书籍记录均保持不变。
 */
object LocalBookArchiveManager {

    private const val TAG = "LocalBookArchive"
    private const val AUTHORITY_EXTERNAL_STORAGE = "com.android.externalstorage.documents"
    private const val AUTHORITY_DOWNLOADS = "com.android.providers.downloads.documents"
    private const val AUTHORITY_MEDIA = "com.android.providers.media.documents"
    private const val FOLDER_UNCATEGORIZED = "未分类"
    private const val FOLDER_MULTI_GROUP = "多分类"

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
            DocumentFile.fromTreeUri(appCtx, uri)?.takeIf { it.exists() && it.canRead() && it.canWrite() }
        }.getOrNull()
    }

    /** 判断某个 URI 是否已位于归档空间内（含根目录本身及其子目录）。 */
    private fun isUnderArchive(uri: Uri): Boolean {
        val root = rootUri() ?: return false
        if (root.authority != uri.authority) return false
        val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(root) }.getOrNull() ?: return false
        val docId = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull() ?: return false
        return docId == rootDocId || docId.startsWith("$rootDocId/")
    }

    /** 导入新 TXT 时先放入「未分类」文件夹；创建失败则退回归档根目录。 */
    private fun uncategorizedDir(): DocumentFile? {
        val root = rootDocument() ?: return null
        return DocumentUtils.createFolderIfNotExist(root, FOLDER_UNCATEGORIZED) ?: root
    }

    /** 导入新的本地 TXT 时调用，返回归档后的 URI；未启用、非 TXT 或失败时返回 null。 */
    fun archiveImportedTxt(source: Uri, fileName: String, expectedSize: Long? = null): Uri? {
        if (!isEnabled() || !isTxt(fileName) || isUnderArchive(source)) return null
        val dir = uncategorizedDir() ?: return null
        val copied = copyToDirectory(source, dir, fileName, expectedSize) ?: return null
        deleteSource(source, expectedSize)
        return copied.uri
    }

    /**
     * 外部打开/分享的 TXT：直接复制到归档根目录并返回新 URI，由调用方在入库成功后删除最原始来源。
     * 已在归档目录内的文件不重复搬运；未启用、非 TXT 或失败时返回 null 让调用方回落原流程。
     */
    fun archiveExternalTxt(source: Uri): Uri? {
        if (!isEnabled() || isUnderArchive(source)) return null
        val doc = runCatching { FileDoc.fromUri(source, false) }.getOrNull() ?: return null
        if (!isTxt(doc.name) || doc.size <= 0L) return null
        val dir = uncategorizedDir() ?: return null
        return copyToDirectory(source, dir, doc.name, doc.size)?.uri
    }

    /**
     * 改分组时把本地 TXT 移入与分类同名的子目录，并完成 bookUrl 重绑定。
     * 目标分组为 0（未分组）或分类名为空时移回归档根目录。
     */
    fun relocateBookToGroup(book: Book, targetGroupId: Long): Book? {
        if (!isEnabled() || !book.isLocal || !isTxt(book.originName)) return null
        val root = rootDocument() ?: return null
        val folderName = categoryFolderName(targetGroupId)
        val targetDir = DocumentUtils.createFolderIfNotExist(root, sanitizeDirName(folderName)) ?: return null
        val source = parseBookUri(book.bookUrl) ?: return null
        // 只整理已在归档空间内的文件；归档外的 TXT（如「小说」目录）改分类时不搬动、不删源
        if (!isUnderArchive(source)) return null
        val sourceName = book.originName.takeIf { it.isNotBlank() }
            ?: DocumentFile.fromSingleUri(appCtx, source)?.name
            ?: source.lastPathSegment.orEmpty()
        if (sourceName.isBlank()) return null
        if (isSameDirectory(source, targetDir)) return null

        val copied = copyToDirectory(source, targetDir, sourceName) ?: return null
        val oldBook = book.copy()
        val newBook = oldBook.copy(
            bookUrl = copied.uri.toString(),
            originName = copied.name ?: sourceName,
            group = targetGroupId,
            latestChapterTime = 0L,
        )
        appDb.runInTransaction {
            // 主键迁移后旧目录的正文偏移对新文件没有意义，必须重新解析目录
            appDb.bookChapterDao.delByBook(oldBook.bookUrl)
            appDb.bookDao.replace(oldBook, newBook)
            BookHelp.updateCacheFolder(oldBook, newBook)
        }
        oldBook.removeLocalUriCache()
        newBook.removeLocalUriCache()
        LocalBookMetricInvalidation.notifyChanged(newBook.bookUrl)
        // 旧文件仍在归档树内，删除走 SAF；删除失败只留日志，书籍已指向新副本，不影响阅读
        deleteSource(source)
        return newBook
    }

    /** 按 bookUrl 查找书籍并重绑定；返回 true 表示已完成移动和归档目录写入。 */
    fun relocateByBookUrl(bookUrl: String, targetGroupId: Long): Boolean {
        if (!isEnabled()) return false
        val book = appDb.bookDao.getBook(bookUrl) ?: return false
        return relocateBookToGroup(book, targetGroupId) != null
    }

    private fun parseBookUri(bookUrl: String): Uri? = runCatching {
        if (bookUrl.startsWith("content://") || bookUrl.startsWith("file://")) Uri.parse(bookUrl)
        else Uri.fromFile(File(bookUrl))
    }.getOrNull()

    private fun isSameDirectory(source: Uri, targetDir: DocumentFile): Boolean {
        val sourceDocId = runCatching { DocumentsContract.getDocumentId(source) }.getOrNull() ?: return false
        val targetDocId = runCatching { DocumentsContract.getDocumentId(targetDir.uri) }.getOrNull() ?: return false
        // sourceDocId 是「目录/文件名」，targetDocId 是目标目录本身；必须比较同一层级
        return sourceDocId.substringBeforeLast('/', "") == targetDocId
    }

    /**
     * 根据分组位掩码解析归档子目录名：
     * 未加入任何分类 -> 未分类；仍有效的分类恰好一个 -> 该分类名；两个及以上 -> 多分类。
     * 已删除分类残留的无效位会被忽略。
     */
    private fun categoryFolderName(groupMask: Long): String {
        if (groupMask == 0L) return FOLDER_UNCATEGORIZED
        val groups = runCatching { appDb.bookGroupDao.all }.getOrNull().orEmpty()
        val matched = groups.filter { it.groupId > 0 && (groupMask and it.groupId) != 0L }
        return when {
            matched.isEmpty() -> FOLDER_UNCATEGORIZED
            matched.size == 1 -> matched.first().groupName.trim().ifEmpty { FOLDER_UNCATEGORIZED }
            else -> FOLDER_MULTI_GROUP
        }
    }

    private fun isTxt(fileName: String?): Boolean = fileName?.endsWith(".txt", ignoreCase = true) == true

    private fun sanitizeDirName(name: String): String =
        name.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().take(60)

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
                    appCtx.contentResolver.openOutputStream(dest.uri)?.use { output ->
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
     * 其他应用 FileProvider 共享出来的副本即使拿到全文件权限也无法按路径删除，不弹该引导。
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
        // 2. 解析真实路径后按本地文件删除（需要“所有文件访问权限”）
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
        // 只在解析出的文件存在、位于共享存储且文件名与字节数都与来源一致时才采用，避免误删。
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
        if (!file.exists()) return DeleteOutcome.FAILED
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
