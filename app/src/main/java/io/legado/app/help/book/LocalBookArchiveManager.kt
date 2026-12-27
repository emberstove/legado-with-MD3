package io.legado.app.help.book

import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import io.legado.app.constant.AppLog
import io.legado.app.data.appDb
import io.legado.app.data.entities.Book
import io.legado.app.domain.gateway.ImportBookSettingsGateway
import io.legado.app.domain.model.LocalBookMetricInvalidation
import io.legado.app.utils.DocumentUtils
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
    fun archiveImportedTxt(source: Uri, fileName: String): Uri? {
        if (!isEnabled() || !isTxt(fileName) || isUnderArchive(source)) return null
        val root = rootDocument() ?: return null
        val copied = copyToDirectory(source, root, fileName) ?: return null
        deleteSource(source)
        return copied.uri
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
        val sourceName = book.originName?.takeIf { it.isNotBlank() }
            ?: DocumentFile.fromSingleUri(appCtx, source)?.name
            ?: source.lastPathSegment.orEmpty()
        if (sourceName.isBlank()) return null
        if (isUnderArchive(source) && isSameDirectory(source, targetDir)) return null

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
        return sourceDocId.substringBeforeLast('/', "") == targetDocId.substringBeforeLast('/', "")
    }

    private fun isTxt(fileName: String?): Boolean = fileName?.endsWith(".txt", ignoreCase = true) == true

    private fun sanitizeDirName(name: String): String =
        name.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().take(60)

    private fun copyToDirectory(source: Uri, targetDir: DocumentFile, desiredName: String): DocumentFile? {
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
            if (copied <= 0L) {
                dest.delete()
                error("Archived file is empty: $name")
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

    private fun deleteSource(source: Uri) {
        runCatching {
            val deleted = if (source.scheme == "content") {
                DocumentFile.fromSingleUri(appCtx, source)?.delete() == true
            } else {
                File(source.path.orEmpty()).delete()
            }
            if (!deleted) {
                AppLog.put("LocalBookArchive source delete failed: $source")
            }
        }.onFailure {
            AppLog.put("LocalBookArchive source delete failed: $source\n${it.localizedMessage}", it)
        }
    }
}
