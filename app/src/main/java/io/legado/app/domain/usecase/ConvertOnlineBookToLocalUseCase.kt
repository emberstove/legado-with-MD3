package io.legado.app.domain.usecase

import android.net.Uri
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import io.legado.app.R
import io.legado.app.constant.AppLog
import io.legado.app.data.appDb
import io.legado.app.data.entities.Book
import io.legado.app.data.repository.BookRepository
import io.legado.app.data.repository.BookSourceRepository
import io.legado.app.domain.gateway.BookExportSettingsGateway
import io.legado.app.domain.gateway.DownloadCacheSettingsGateway
import io.legado.app.domain.gateway.OtherSettingsGateway
import io.legado.app.help.book.BookHelp
import io.legado.app.help.book.ContentProcessor
import io.legado.app.help.book.MixedContentSegments
import io.legado.app.help.book.isLocal
import io.legado.app.model.CacheBook
import io.legado.app.model.localBook.LocalBook
import io.legado.app.model.webBook.WebBook
import io.legado.app.utils.mapAsync
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectIndexed
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import splitties.init.appCtx
import java.io.File
import java.nio.charset.Charset
import kotlin.coroutines.coroutineContext

/** 与一键缓存的 CacheBookModel.DOWNLOAD_TIMEOUT_MS 对齐，避免单章卡死拖住整本转换。 */
private const val CONVERT_CHAPTER_TIMEOUT_MS = 120_000L

/**
 * 把在线书一键转成书架里的本地 TXT：
 * 按当前目录顺序抓齐正文（优先读缓存，缺的联网抓并写缓存）→ 写出带章节标题的 TXT →
 * 作为新本地书入库 → 仅在上述全部成功且本地目录非空后，删除原在线书。
 *
 * 导出参数使用 [BookExportSettingsGateway] 的字符集/替换规则设置，但强制写章节标题、
 * 不上传 WebDAV；保存位置由 [ConvertToLocalLocationStore] 决定：默认写入应用私有持久目录，
 * 用户也可在系统目录选择器中自选文件夹。生成的 TXT 直接作为新本地书的正式文件保留
 * （importNewExport 不复制文件，成功后删除会导致新书「文件不存在」），
 * 仅在失败或取消时清理这份半成品。
 */
class ConvertOnlineBookToLocalUseCase(
    private val bookRepository: BookRepository,
    private val bookSourceRepository: BookSourceRepository,
    private val deleteBooksUseCase: DeleteBooksUseCase,
    private val bookExportSettingsGateway: BookExportSettingsGateway,
    private val otherSettingsGateway: OtherSettingsGateway,
    private val downloadCacheSettingsGateway: DownloadCacheSettingsGateway,
) {
    private val mutex = Mutex()

    suspend fun convert(
        bookUrl: String,
        onProgress: suspend (completed: Int, total: Int) -> Unit = { _, _ -> },
    ): Result<Book> = mutex.withLock {
        withContext(Dispatchers.IO) {
            var generatedFile: File? = null
            var safFile: DocumentFile? = null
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
                val charset = runCatching { Charset.forName(settings.exportCharset) }
                    .getOrDefault(Charsets.UTF_8)
                val useReplace = settings.exportUseReplace &&
                    book.getUseReplaceRule(otherSettingsGateway.currentSettings.replaceEnableDefault)
                val contentProcessor = ContentProcessor.get(book.name, book.origin)

                val safeName = "${book.name}_${book.author}_${System.currentTimeMillis()}"
                    .replace(Regex("[\\\\/:*?\"<>|\\r\\n\\t]"), "_")
                    .take(120)
                val fileName = "$safeName.txt"
                // 用户自选目录时写 SAF 文件；未选或目录不可写时回退应用内私有目录。
                val dirUri = ConvertToLocalLocationStore.dirUri.value
                val safDir = dirUri?.takeIf { it.startsWith("content://") }
                    ?.let { DocumentFile.fromTreeUri(appCtx, it.toUri()) }
                    ?.takeIf { it.isDirectory && it.canWrite() }
                val fileDir = dirUri?.takeIf { it.startsWith("file://") }
                    ?.let { Uri.parse(it).path?.let(::File) }
                    ?.takeIf { it.isDirectory && it.canWrite() }
                safFile = runCatching { safDir?.createFile("text/plain", fileName) }.getOrNull()
                if (safFile == null) {
                    val dir = fileDir ?: File(appCtx.filesDir, "online_to_local").apply { mkdirs() }
                    generatedFile = File(dir, fileName)
                }
                val targetUri = safFile?.uri ?: Uri.fromFile(generatedFile!!)
                val writer = safFile?.let { file ->
                    appCtx.contentResolver.openOutputStream(file.uri)?.bufferedWriter(charset)
                        ?: throw IllegalStateException(
                            appCtx.getString(R.string.convert_to_local_book_location_unwritable)
                        )
                } ?: generatedFile!!.bufferedWriter(charset)

                // 与一键缓存共用并发上限与单章超时策略：并发抓正文、按目录顺序写盘。
                val concurrency = downloadCacheSettingsGateway.currentSettings
                    .cacheBookThreadCount.coerceIn(1, CacheBook.maxDownloadConcurrency)
                writer.use { bw ->
                    flow {
                        chapters.forEach { emit(it) }
                    }.mapAsync(concurrency) { chapter ->
                        val cached = BookHelp.getContent(book, chapter)
                        if (!cached.isNullOrEmpty()) {
                            cached
                        } else {
                            try {
                                withTimeout(CONVERT_CHAPTER_TIMEOUT_MS) {
                                    WebBook.getChapterContentResult(
                                        bookSource = source,
                                        book = book,
                                        bookChapter = chapter,
                                        maxAttempts = 1,
                                    ).content
                                }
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
                    }.collectIndexed { index, raw ->
                        coroutineContext.ensureActive()
                        val plain = MixedContentSegments.toPlainText(
                            contentProcessor.getContent(
                                book = book,
                                chapter = chapters[index],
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
                val writtenLength = safFile?.length() ?: generatedFile!!.length()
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
                    generatedFile?.delete()
                    safFile?.let { runCatching { DocumentFile.fromSingleUri(appCtx, it.uri)?.delete() } }
                }
            }
        }
    }
}
