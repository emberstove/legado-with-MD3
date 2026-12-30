package io.legado.app.domain.usecase

import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import io.legado.app.R
import io.legado.app.constant.AppLog
import io.legado.app.data.appDb
import io.legado.app.data.entities.Book
import io.legado.app.data.repository.BookRepository
import io.legado.app.data.repository.BookSourceRepository
import io.legado.app.domain.gateway.BookExportSettingsGateway
import io.legado.app.domain.gateway.OtherSettingsGateway
import io.legado.app.feature.bookexport.BOOK_EXPORT_PATH_KEY
import io.legado.app.feature.bookexport.BookTxtExporter
import io.legado.app.help.book.BookHelp
import io.legado.app.help.book.getExportFileName
import io.legado.app.help.book.isLocal
import io.legado.app.model.localBook.LocalBook
import io.legado.app.model.webBook.WebBook
import io.legado.app.utils.ACache
import io.legado.app.utils.FileDoc
import io.legado.app.utils.checkWrite
import io.legado.app.utils.find
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import splitties.init.appCtx
import java.io.File
import kotlin.coroutines.coroutineContext

/** 与一键缓存的 CacheBookModel.DOWNLOAD_TIMEOUT_MS 对齐，避免单章卡死拖住整本转换。 */
private const val CONVERT_CHAPTER_TIMEOUT_MS = 120_000L

/**
 * 把在线书一键转成书架里的本地 TXT：
 * 复用书架「书籍导出」的设置页与 TXT 写出引擎（编码、替换净化、章节名、文件名模板、导出目录），
 * 仅在缺缓存时联网补齐正文；写出后作为新本地书入库并替换章节，全部成功后删除原在线书。
 *
 * 生成的 TXT 直接作为新本地书的正式文件保留（importNewExport 不复制文件，成功后删除会导致
 * 新书「文件不存在」），仅在失败或取消时清理这份半成品。
 */
class ConvertOnlineBookToLocalUseCase(
    private val bookRepository: BookRepository,
    private val bookSourceRepository: BookSourceRepository,
    private val deleteBooksUseCase: DeleteBooksUseCase,
    private val bookExportSettingsGateway: BookExportSettingsGateway,
    private val otherSettingsGateway: OtherSettingsGateway,
) {
    private val mutex = Mutex()

    suspend fun convert(
        bookUrl: String,
        onProgress: suspend (completed: Int, total: Int) -> Unit = { _, _ -> },
    ): Result<Book> = mutex.withLock {
        withContext(Dispatchers.IO) {
            var generatedUri: Uri? = null
            var committed = false
            try {
                val book = bookRepository.getBook(bookUrl)
                    ?: throw IllegalStateException(appCtx.getString(R.string.convert_to_local_book_missing))
                if (book.isLocal) {
                    throw IllegalStateException(appCtx.getString(R.string.convert_to_local_book_is_local))
                }
                val source = bookSourceRepository.getBookSource(book.origin)
                    ?: throw IllegalStateException(appCtx.getString(R.string.convert_to_local_book_no_source))
                val chapters = bookRepository.getChapters(bookUrl)
                if (chapters.isEmpty()) {
                    throw IllegalStateException(appCtx.getString(R.string.convert_to_local_book_no_chapters))
                }
                val settings = bookExportSettingsGateway.currentSettings
                val exportDir = ACache.get().getAsString(BOOK_EXPORT_PATH_KEY)
                    ?.takeIf { it.isNotBlank() && runCatching { FileDoc.fromDir(it).checkWrite() }.getOrDefault(false) }
                    ?: File(appCtx.filesDir, "online_to_local").apply { mkdirs() }.absolutePath

                // 必须在写出前查重：共享导出引擎会删除同名文件再重建，若等到入库阶段才查重，
                // 会先把书架里已有本地书的文件覆盖成半成品，再报冲突且原文件无法恢复。
                val fileName = book.getExportFileName("txt", settings.bookExportFileName)
                if (appDb.bookDao.hasFile(fileName) || FileDoc.fromDir(exportDir).find(fileName) != null) {
                    throw IllegalStateException(
                        appCtx.getString(R.string.convert_to_local_book_file_conflict, fileName),
                    )
                }

                val targetUri = BookTxtExporter.export(
                    book = book,
                    dirPath = exportDir,
                    settings = settings,
                    defaultReplaceEnabled = otherSettingsGateway.currentSettings.replaceEnableDefault,
                    contentProvider = { chapter ->
                        val cached = BookHelp.getContent(book, chapter)
                        if (!cached.isNullOrEmpty()) {
                            cached
                        } else {
                            try {
                                val fetched = withTimeout(CONVERT_CHAPTER_TIMEOUT_MS) {
                                    WebBook.getChapterContentResult(
                                        bookSource = source,
                                        book = book,
                                        bookChapter = chapter,
                                        maxAttempts = 1,
                                    ).content
                                }
                                // 共享导出引擎在正文为 null 时会写出字面量 "null"，
                                // 转化必须中止，避免把缺正文的残次文件入库或覆盖已有文件。
                                if (fetched.isNullOrBlank() && !chapter.isVolume) {
                                    throw IllegalStateException(
                                        appCtx.getString(
                                            R.string.convert_to_local_book_chapter_empty,
                                            chapter.title,
                                        ),
                                    )
                                }
                                fetched
                            } catch (e: TimeoutCancellationException) {
                                throw IllegalStateException(
                                    appCtx.getString(
                                        R.string.convert_to_local_book_chapter_timeout,
                                        chapter.title,
                                    ),
                                    e,
                                )
                            }
                        }
                    },
                    onProgress = onProgress,
                    uploadWebDav = false,
                ).also { generatedUri = it }

                val writtenLength = runCatching {
                    if (targetUri.scheme == "file") {
                        File(targetUri.path.orEmpty()).length()
                    } else {
                        appCtx.contentResolver.openFileDescriptor(targetUri, "r")?.use { it.statSize } ?: 0L
                    }
                }.getOrDefault(0L)
                if (writtenLength == 0L) {
                    throw IllegalStateException(appCtx.getString(R.string.convert_to_local_book_no_content))
                }

                val imported = appDb.runInTransaction(java.util.concurrent.Callable {
                    coroutineContext.ensureActive()
                    LocalBook.importNewExport(
                        targetUri,
                        privateBook = book.isPrivate,
                        groupMask = book.group,
                        knownNameAuthor = book.name to book.author,
                    )
                })
                coroutineContext.ensureActive()
                // 立即用「已启用的 TXT 目录规则」自动识别并落库，确认目录非空后再删原书。
                val localChapters = LocalBook.getChapterList(imported)
                if (localChapters.isEmpty()) {
                    throw IllegalStateException(appCtx.getString(R.string.convert_to_local_book_no_chapters))
                }
                bookRepository.replaceChaptersAndUpdateBook(imported, localChapters)

                // 与原书在书架里手动删除走同一条链路，避免遗漏书源回调与关联章节。
                BookHelp.clearCache(book)
                deleteBooksUseCase.execute(setOf(bookUrl), deleteOriginal = false)
                committed = true
                Result.success(imported)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                AppLog.put("在线书转为本地书失败:$bookUrl", e)
                Result.failure(e)
            } finally {
                if (!committed) {
                    generatedUri?.let { uri ->
                        runCatching {
                            if (uri.scheme == "file") {
                                File(uri.path.orEmpty()).delete()
                            } else {
                                DocumentFile.fromSingleUri(appCtx, uri)?.delete()
                            }
                        }
                    }
                }
            }
        }
    }
}
