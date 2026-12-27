package io.legado.app.help.book

import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import io.legado.app.constant.AppLog
import io.legado.app.data.appDb
import io.legado.app.data.entities.Book
import io.legado.app.domain.gateway.ImportBookSettingsGateway
import io.legado.app.domain.model.LocalBookMetricInvalidation
import io.legado.app.utils.DocumentUtils
import io.legado.app.utils.FileDoc
import io.legado.app.utils.RealPathUtil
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

    /** 导入新的本地 TXT 时调用，返回归档后的 URI；未启用、非 TXT 或失败时返回 null。 */
    fun archiveImportedTxt(source: Uri, fileName: String, expectedSize: Long? = null): Uri? {
        if (!isEnabled() || !isTxt(fileName) || isUnderArchive(source)) return null
        val root = rootDocument() ?: return null
        val copied = copyToDirectory(source, root, fileName, expectedSize) ?: return null
        deleteSource(source)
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
        val root = rootDocument() ?: return null
        return copyToDirectory(source, root, doc.name, doc.size)?.uri
    }

    /**
     * 改分组时把本地 TXT 移入与分类同名的子目录，并完成 bookUrl 重绑定。
     * 目标分组为 0（未分组）或分类名为空时移回归档根目录。
     */
    fun relocateBookToGroup(book: Book, targetGroupId: Long): Book? {
        if (!isEnabled() || !book.isLocal || !isTxt(book.originName)) return null
        val root = rootDocument() ?: return null
        val groupName = if (targetGroupId > 0) {
            appDb.bookGroupDao.getByID(targetGroupId)?.groupName?.trim()?.takeIf { it.isNotEmpty() }
        } else {
            null
        }
        val safeDirName = groupName?.let { sanitizeDirName(it) }
        val targetDir = if (safeDirName.isNullOrEmpty()) {
            root
        } else {
            DocumentUtils.createFolderIfNotExist(root, safeDirName) ?: return null
        }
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

    /**
     * 外部打开的 TXT 是否需要“所有文件访问权限”才能删除源文件：
     * 仅当归档已启用、来源是只读授权的 content URI 且不在归档空间内时才需要。
     */
    fun needsAllFilesAccessFor(source: Uri): Boolean {
        if (!isEnabled() || source.scheme != "content") return false
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        if (isUnderArchive(source) || Environment.isExternalStorageManager()) return false
        if (!isTxt(Uri.decode(source.toString()))) return false
        return runCatching {
            DocumentFile.fromSingleUri(appCtx, source)?.canWrite() != true
        }.getOrDefault(true)
    }

    /**
     * 删除源文件（剪切语义）。按顺序尝试：
     * 1. SAF 删除（来源授予写权限，或位于已授权归档树内）；
     * 2. 解析真实路径后按文件删除（需要系统“所有文件访问权限”）。
     * 返回是否确认删除成功；只读来源拿不到写权限且无全文件权限时返回 false，由调用方提示用户。
     */
    fun deleteSource(source: Uri): Boolean {
        return runCatching {
            if (source.scheme == "content") {
                if (DocumentFile.fromSingleUri(appCtx, source)?.delete() == true) return true
                val path = RealPathUtil.getPath(appCtx, source)
                if (!path.isNullOrBlank()) {
                    val file = File(path)
                    if (file.exists() && file.delete()) return true
                }
                false
            } else {
                val path = source.path.orEmpty()
                path.isNotEmpty() && File(path).delete()
            }
        }.getOrElse { error ->
            AppLog.put("LocalBookArchive source delete failed: $source\n${error.localizedMessage}", error)
            false
        }.also { deleted ->
            if (!deleted) {
                AppLog.put("LocalBookArchive source delete failed (no permission): $source")
            }
        }
    }
}
