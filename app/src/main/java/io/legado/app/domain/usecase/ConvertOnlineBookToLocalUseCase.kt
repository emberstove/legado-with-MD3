package io.legado.app.domain.usecase

import android.net.Uri
import io.legado.app.R
import io.legado.app.constant.AppLog
import io.legado.app.data.appDb
import io.legado.app.data.entities.Book
import io.legado.app.data.repository.BookRepository
import io.legado.app.data.repository.BookSourceRepository
import io.legado.app.domain.gateway.BookExportSettingsGateway
import io.legado.app.domain.gateway.OtherSettingsGateway
import io.legado.app.help.book.BookHelp
import io.legado.app.help.book.ContentProcessor
import io.legado.app.help.book.MixedContentSegments
import io.legado.app.help.book.isLocal
import io.legado.app.model.localBook.LocalBook
import io.legado.app.model.webBook.WebBook
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import splitties.init.appCtx
import java.io.File
import java.nio.charset.Charset
import kotlin.coroutines.coroutineContext

/**
 * 把在线书一键转成书架里的本地 TXT：
 * 按当前目录顺序抓齐正文（优先读缓存，缺的联网抓并写缓存）→ 写出带章节标题的 TXT →
 * 作为新本地书入库 → 仅在上述全部成功且本地目录非空后，删除原在线书。
 *
 * 导出参数使用 [BookExportSettingsGateway] 的字符集/文件名/替换规则设置，但强制写章节标题、
 * 不上传 WebDAV、不触碰任何用户文件；临时 TXT 位于应用私有目录，入库成功后立即删除。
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
            var tempFile: File? = null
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
                val charset = runCatching { Charset.forName(settings.exportCharset) }
                    .getOrDefault(Charsets.UTF_8)
                val useReplace = settings.exportUseReplace &&
                    book.getUseReplaceRule(otherSettingsGateway.currentSettings.replaceEnableDefault)
                val contentProcessor = ContentProcessor.get(book.name, book.origin)

                val dir = File(appCtx.filesDir, "online_to_local").apply { mkdirs() }
                val safeName = "${book.name}_${book.author}_${System.currentTimeMillis()}"
                    .replace(Regex("[\\\\/:*?\"<>|\\r\\n\\t]"), "_")
                    .take(120)
                tempFile = File(dir, "$safeName.txt")

                tempFile.bufferedWriter(charset).use { bw ->
                    chapters.forEachIndexed { index, chapter ->
                        coroutineContext.ensureActive()
                        val cached = BookHelp.getContent(book, chapter)
                        val raw = if (!cached.isNullOrEmpty()) {
                            cached
                        } else {
                            WebBook.getContentAwait(source, book, chapter)
                        }
                        val plain = MixedContentSegments.toPlainText(
                            contentProcessor.getContent(
                                book = book,
                                chapter = chapter,
                                content = raw,
                                includeTitle = true,
                                useReplace = useReplace,
                                chineseConvert = false,
                                reSegment = false,
                            ).toString(),
                        )
                        bw.write(plain)
                        onProgress(index + 1, chapters.size)
                    }
                }
                val generated = tempFile
                if (generated.length() == 0L) {
                    throw IllegalStateException(appCtx.getString(R.string.convert_to_local_book_no_content))
                }

                val imported = appDb.runInTransaction(java.util.concurrent.Callable {
                    coroutineContext.ensureActive()
                    LocalBook.importNewExport(
                        Uri.fromFile(generated),
                        privateBook = book.isPrivate,
                        groupMask = book.group,
                        knownNameAuthor = book.name to book.author,
                    )
                })
                coroutineContext.ensureActive()
                // 立即用「已启用的 TXT 目录规则」自动识别并落库，确认目录非空后再删原书。
                val localChapters = LocalBook.getChapterList(imported)
                bookRepository.replaceChaptersAndUpdateBook(imported, localChapters)

                // 与原书在书架里手动删除走同一条链路，避免遗漏书源回调与关联章节。
                BookHelp.clearCache(book)
                deleteBooksUseCase.execute(setOf(bookUrl), deleteOriginal = false)
                generated.delete()
                tempFile = null
                Result.success(imported)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                AppLog.put("在线书转为本地书失败:$bookUrl", e)
                Result.failure(e)
            } finally {
                tempFile?.delete()
            }
        }
    }
}
