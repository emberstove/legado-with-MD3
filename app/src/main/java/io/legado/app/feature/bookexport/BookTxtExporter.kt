package io.legado.app.feature.bookexport

import android.net.Uri
import io.legado.app.R
import io.legado.app.constant.AppConst
import io.legado.app.constant.AppPattern
import io.legado.app.data.appDb
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookChapter
import io.legado.app.domain.model.settings.BookExportSettings
import io.legado.app.help.AppWebDav
import io.legado.app.help.book.BookHelp
import io.legado.app.help.book.ContentProcessor
import io.legado.app.help.book.MixedContentSegments
import io.legado.app.help.book.getExportFileName
import io.legado.app.help.book.isParagraphBubbleImageSrc
import io.legado.app.utils.FileDoc
import io.legado.app.utils.HtmlFormatter
import io.legado.app.utils.MD5Utils
import io.legado.app.utils.NetworkUtils
import io.legado.app.utils.createFileIfNotExist
import io.legado.app.utils.delete
import io.legado.app.utils.find
import io.legado.app.utils.mapAsync
import io.legado.app.utils.openOutputStream
import io.legado.app.utils.renameTo
import io.legado.app.utils.writeFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectIndexed
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import splitties.init.appCtx
import java.nio.charset.Charset

/**
 * 书架「书籍导出」与「在线书转为本地书」共用的 TXT 写出引擎。
 * 只负责按导出设置把章节正文顺序写成 TXT，返回生成文件的 URI；
 * 正文来源由 [contentProvider] 决定（书架导出只读缓存，转化可在缺缓存时联网补齐），
 * 入库、替换章节、删除原在线书等流程仍由各自调用方处理。
 */
object BookTxtExporter {

    private data class SrcData(
        val chapter: BookChapter,
        val index: Int,
        val src: String,
    )

    suspend fun export(
        book: Book,
        dirPath: String,
        settings: BookExportSettings,
        defaultReplaceEnabled: Boolean,
        contentProvider: suspend (BookChapter) -> String?,
        onProgress: suspend (completed: Int, total: Int) -> Unit = { _, _ -> },
        fileNameOverride: String? = null,
        exportPictures: Boolean = settings.exportPictureFile,
        uploadWebDav: Boolean = settings.exportToWebDav,
        /** 书架导出只读缓存，缺缓存章节跳过而不写出字面量 "null"；转化流程保持 false，缺正文即中止。 */
        skipMissingContent: Boolean = false,
        onSkip: suspend (chapter: BookChapter) -> Unit = {},
    ): Uri = withContext(Dispatchers.IO) {
        val fileDoc = FileDoc.fromDir(dirPath)
        val filename = fileNameOverride ?: book.getExportFileName("txt", settings.bookExportFileName)
        // 先写同目录临时文件，全部章节写出成功后再替换目标文件；
        // 避免中途异常把已有同名文件删掉且新文件未成，造成不可恢复的数据丢失。
        val existing = fileDoc.find(filename)
        val tmpName = "$filename.tmp.${System.currentTimeMillis()}.${(1000..9999).random()}"
        var bookDoc = fileDoc.createFileIfNotExist(tmpName)
        val charset = runCatching { Charset.forName(settings.exportCharset) }
            .getOrDefault(Charsets.UTF_8)
        val useReplace = settings.exportUseReplace &&
                book.getUseReplaceRule(defaultReplaceEnabled)
        val contentProcessor = ContentProcessor.get(book.name, book.origin)
        val chapters = appDb.bookChapterDao.getChapterList(book.bookUrl)
        val threads = if (settings.parallelExportBook) AppConst.MAX_THREAD else 1

        try {
            bookDoc.openOutputStream().getOrThrow().bufferedWriter(charset).use { bw ->
                val intro = appCtx.getString(
                    R.string.intro_show,
                    "\n" + HtmlFormatter.format(book.getDisplayIntro()),
                )
                bw.write(
                    "${book.name}\n" +
                            "${appCtx.getString(R.string.author_show, book.getRealAuthor())}\n" +
                            "$intro",
                )
                flow { chapters.forEach { emit(it) } }
                    .mapAsync(threads) { chapter ->
                        val content = contentProvider(chapter)
                        if (content == null && skipMissingContent && !chapter.isVolume) {
                            onSkip(chapter)
                            return@mapAsync null
                        }
                        val processed = MixedContentSegments.toPlainText(
                            contentProcessor.getContent(
                                book,
                                // 不导出 vip 标识
                                chapter.apply { isVip = false },
                                content ?: if (chapter.isVolume) "" else "null",
                                includeTitle = !settings.exportNoChapterName,
                                useReplace = useReplace,
                                chineseConvert = false,
                                reSegment = false,
                            ).toString(),
                        )
                        val srcList = if (exportPictures && !content.isNullOrEmpty()) {
                            val list = arrayListOf<SrcData>()
                            MixedContentSegments.toPlainText(content).split("\n")
                                .forEachIndexed { index, text ->
                                    for (m in AppPattern.imgPattern.findAll(text)) {
                                        m.groupValues[1].takeIf { it.isNotEmpty() }?.let {
                                            // 段评气泡是排版时现算的，没有可导出的图片文件（#2593）
                                            if (!isParagraphBubbleImageSrc(it)) {
                                                list.add(
                                                    SrcData(
                                                        chapter,
                                                        index,
                                                        NetworkUtils.getAbsoluteURL(chapter.url, it),
                                                    ),
                                                )
                                            }
                                        }
                                    }
                                }
                            list
                        } else null
                        Pair("\n\n$processed", srcList)
                    }.collectIndexed { index, result ->
                        if (result != null) {
                            bw.write(result.first)
                            result.second?.forEach { src ->
                                val vFile = BookHelp.getImage(book, src.chapter, src.src)
                                if (vFile.exists()) {
                                    fileDoc.createFileIfNotExist(
                                        "${src.index}-${MD5Utils.md5Encode16(src.src)}.jpg",
                                        subDirs = arrayOf(
                                            "${book.name}_${book.author}",
                                            "images",
                                            src.chapter.title,
                                        ),
                                    ).writeFile(vFile)
                                }
                            }
                        }
                        onProgress(index + 1, chapters.size)
                    }
            }
            // 先尝试改名；仅当目标已存在导致改名失败时才删旧目标重试，
            // 避免先删旧文件后改名失败造成旧文件丢失。
            runCatching { bookDoc.renameTo(filename) }
                .onSuccess { bookDoc = it }
                .onFailure {
                    existing?.delete()
                    bookDoc = bookDoc.renameTo(filename)
                }
        } catch (e: Throwable) {
            runCatching { bookDoc.delete() }
            throw e
        }
        // WebDav 上传失败不应删除已成功写出的本地文件
        if (uploadWebDav) {
            AppWebDav.exportWebDav(bookDoc.uri, filename)
        }
        bookDoc.uri
    }
}
