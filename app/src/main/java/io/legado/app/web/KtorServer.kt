package io.legado.app.web

import android.graphics.Bitmap
import io.ktor.http.*
import io.ktor.http.content.*
import io.ktor.serialization.gson.*
import io.ktor.server.application.*
import io.ktor.server.cio.*
import io.ktor.server.engine.*
import io.ktor.server.plugins.contentnegotiation.*
import io.ktor.server.plugins.cors.routing.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.server.websocket.*
import io.ktor.utils.io.readAvailable
import io.legado.app.api.ReturnData
import io.legado.app.api.controller.BookController
import io.legado.app.api.controller.BookSourceController
import io.legado.app.api.controller.ReplaceRuleController
import io.legado.app.api.controller.RssSourceController
import io.legado.app.model.localBook.LocalBook
import io.legado.app.service.WebService
import io.legado.app.utils.LogUtils
import io.legado.app.utils.stackTraceStr
import io.legado.app.web.socket.BookSearchWebSocket
import io.legado.app.web.socket.BookSourceDebugWebSocket
import io.legado.app.web.socket.RssSourceDebugWebSocket
import io.legado.app.web.utils.AssetsWeb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import splitties.init.appCtx
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

class KtorServer(private val port: Int) {
    private var server: EmbeddedServer<*, *>? = null
    private var wsServer: EmbeddedServer<*, *>? = null
    private val assetsWeb = AssetsWeb("web")

    fun start() {
        server = embeddedServer(CIO, port = port) {
            install(IgnoreTrailingSlash)
            install(ContentNegotiation) {
                gson {
                    setLenient()
                }
            }
            install(CORS) {
                anyHost()
                allowHeader(HttpHeaders.ContentType)
                allowMethod(HttpMethod.Options)
                allowMethod(HttpMethod.Post)
                allowMethod(HttpMethod.Get)
            }

            routing {
                post("/saveBookSource") { handlePost { BookSourceController.saveSource(it) } }
                post("/saveBookSources") { handlePost { BookSourceController.saveSources(it) } }
                post("/deleteBookSources") { handlePost { BookSourceController.deleteSources(it) } }
                post("/saveBook") { handlePost { BookController.saveBook(it) } }
                post("/deleteBook") { handlePost { BookController.deleteBook(it) } }
                post("/saveBookProgress") { handlePost { BookController.saveBookProgress(it) } }
                post("/addLocalBook") {
                    WebService.serve()
                    // 先按 Content-Length 拦截明显超限的上传，避免读完整个请求体才报错。
                    val requestLength = call.request.header(HttpHeaders.ContentLength)?.toLongOrNull()
                    if (requestLength != null &&
                        requestLength > MAX_UPLOAD_BYTES + MULTIPART_OVERHEAD_BYTES
                    ) {
                        call.respond(HttpStatusCode.PayloadTooLarge, "File too large")
                        return@post
                    }
                    // 放宽 Ktor 默认 50MB 的分片上限，由下方流式计数统一按 MAX_UPLOAD_BYTES 判定。
                    val multipart = call.receiveMultipart(
                        formFieldLimit = MAX_UPLOAD_BYTES + MULTIPART_OVERHEAD_BYTES
                    )
                    var fileName: String? = null
                    var fileSize = 0L
                    var tooLarge = false
                    val tempFile = File(appCtx.cacheDir, "upload_${UUID.randomUUID()}")
                    try {
                        multipart.forEachPart { part ->
                            when (part) {
                                is PartData.FormItem -> {
                                    if (part.name == "fileName") fileName = part.value
                                }
                                is PartData.FileItem -> {
                                    val channel = part.provider()
                                    tempFile.outputStream().use { output ->
                                        val buffer = ByteArray(8192)
                                        while (true) {
                                            val bytesRead = channel.readAvailable(buffer)
                                            if (bytesRead == -1) break
                                            fileSize += bytesRead
                                            if (fileSize > MAX_UPLOAD_BYTES) {
                                                tooLarge = true
                                                // 不再落盘，但要读完该分片，保证连接上能正常返回 413。
                                                var drained = 0L
                                                while (drained <= DRAIN_LIMIT_BYTES) {
                                                    val drainedRead = channel.readAvailable(buffer)
                                                    if (drainedRead == -1) break
                                                    drained += drainedRead
                                                }
                                                break
                                            }
                                            output.write(buffer, 0, bytesRead)
                                        }
                                    }
                                    if (fileName == null) {
                                        fileName = part.originalFileName
                                    }
                                }
                                else -> {}
                            }
                            part.dispose()
                        }
                        if (tooLarge) {
                            call.respond(HttpStatusCode.PayloadTooLarge, "File too large")
                        } else if (fileName != null && tempFile.exists()) {
                            val returnData = withContext(Dispatchers.IO) {
                                kotlin.runCatching {
                                    tempFile.inputStream().use {
                                        val uri = LocalBook.saveBookFile(it, fileName!!)
                                        LocalBook.importFile(uri)
                                        ReturnData().setData(true)
                                    }
                                }.getOrElse {
                                    LogUtils.e(TAG, it.stackTraceStr)
                                    ReturnData().setErrorMsg(it.localizedMessage ?: "Save book error")
                                }
                            }
                            respondReturnData(returnData)
                        } else {
                            call.respond(HttpStatusCode.BadRequest, "Missing fileName or fileData")
                        }
                    } catch (e: Throwable) {
                        LogUtils.e(TAG, "addLocalBook error: ${e.stackTraceStr}")
                        runCatching {
                            call.respond(
                                if (tooLarge) HttpStatusCode.PayloadTooLarge
                                else HttpStatusCode.InternalServerError,
                                e.localizedMessage ?: "Upload error"
                            )
                        }
                    } finally {
                        if (tempFile.exists()) tempFile.delete()
                    }
                }
                post("/saveReadConfig") { handlePost { BookController.saveWebReadConfig(it) } }
                post("/saveRssSource") { handlePost { RssSourceController.saveSource(it) } }
                post("/saveRssSources") { handlePost { RssSourceController.saveSources(it) } }
                post("/deleteRssSources") { handlePost { RssSourceController.deleteSources(it) } }
                post("/saveReplaceRule") { handlePost { ReplaceRuleController.saveRule(it) } }
                post("/deleteReplaceRule") { handlePost { ReplaceRuleController.delete(it) } }
                post("/testReplaceRule") { handlePost { ReplaceRuleController.testRule(it) } }

                get("/getBookSource") { handleGet { BookSourceController.getSource(it) } }
                get("/getBookSources") { handleGet { BookSourceController.sources } }
                get("/getBookshelf") { handleGet { BookController.getBookshelf(it) } }
                get("/getChapterList") { handleGet { BookController.getChapterList(it) } }
                get("/refreshToc") { handleGet { BookController.refreshToc(it) } }
                get("/getBookContent") { handleGet { BookController.getBookContent(it) } }
                get("/cover") { handleGet { BookController.getCover(it) } }
                get("/image") { handleGet { BookController.getImg(it) } }
                get("/getReadConfig") { handleGet { BookController.getWebReadConfig() } }
                get("/getRssSource") { handleGet { RssSourceController.getSource(it) } }
                get("/getRssSources") { handleGet { RssSourceController.sources } }
                get("/getReplaceRules") { handleGet { ReplaceRuleController.allRules } }

                get("{...}") {
                    WebService.serve()
                    var uri = call.request.path()
                    if (uri.endsWith("/")) uri += "index.html"
                    val inputStream = assetsWeb.getInputStream(uri)
                    if (inputStream != null) {
                        inputStream.use { stream ->
                            call.respondOutputStream(ContentType.parse(assetsWeb.getMimeType(uri))) {
                                stream.copyTo(this)
                            }
                        }
                    } else {
                        call.respond(HttpStatusCode.NotFound)
                    }
                }
            }
        }.start(wait = false)
    }

    fun startWebSocket(wsPort: Int) {
        wsServer = embeddedServer(CIO, port = wsPort) {
            install(WebSockets)
            routing {
                webSocket("/bookSourceDebug") {
                    BookSourceDebugWebSocket(this).handle()
                }
                webSocket("/rssSourceDebug") {
                    RssSourceDebugWebSocket(this).handle()
                }
                webSocket("/searchBook") {
                    BookSearchWebSocket(this).handle()
                }
            }
        }.start(wait = false)
    }

    fun stop() {
        server?.stop(0, 0)
        wsServer?.stop(0, 0)
    }

    private suspend fun RoutingContext.handlePost(
        block: suspend (String?) -> ReturnData
    ) {
        WebService.serve()
        try {
            val postData = receiveTextWithLimit(MAX_POST_BYTES)
            if (postData == null) {
                call.respond(HttpStatusCode.PayloadTooLarge, "Request body too large")
                return
            }
            val returnData = block(postData)
            respondReturnData(returnData)
        } catch (e: Exception) {
            LogUtils.e(TAG, e.stackTraceStr)
            respondReturnData(ReturnData().setErrorMsg(e.localizedMessage ?: e.message ?: "Unknown error"))
        }
    }

    /**
     * 流式读取请求体并限制上限，防止超大 body 占满内存。
     * 返回 null 表示超过 [limit]。
     */
    private suspend fun RoutingContext.receiveTextWithLimit(limit: Long): String? {
        val contentLength = call.request.header(HttpHeaders.ContentLength)?.toLongOrNull()
        if (contentLength != null && contentLength > limit) return null
        val channel = call.receiveChannel()
        val buffer = ByteArray(8192)
        val output = ByteArrayOutputStream()
        var total = 0L
        while (true) {
            val read = channel.readAvailable(buffer)
            if (read == -1) break
            total += read
            if (total > limit) return null
            output.write(buffer, 0, read)
        }
        return output.toString(Charsets.UTF_8.name())
    }

    private suspend fun RoutingContext.handleGet(
        block: (Map<String, List<String>>) -> ReturnData?
    ) {
        WebService.serve()
        try {
            val parameters = call.queryParameters.entries()
                .associate { it.key to it.value }
            val returnData = block(parameters)
            if (returnData != null) {
                respondReturnData(returnData)
            } else {
                call.respond(HttpStatusCode.NotFound)
            }
        } catch (e: Exception) {
            LogUtils.e(TAG, e.stackTraceStr)
            respondReturnData(ReturnData().setErrorMsg(e.localizedMessage ?: e.message ?: "Unknown error"))
        }
    }

    private suspend fun RoutingContext.respondReturnData(returnData: ReturnData) {
        if (returnData.data is Bitmap) {
            val bitmap = returnData.data as Bitmap
            val outputStream = ByteArrayOutputStream()
            withContext(Dispatchers.IO) {
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, outputStream)
            }
            call.respondBytes(outputStream.toByteArray(), ContentType.Image.PNG)
        } else {
            call.respond(returnData)
        }
    }

    companion object {
        private const val TAG = "KtorServer"
        private const val MAX_UPLOAD_BYTES = 100L * 1024 * 1024
        private const val MAX_POST_BYTES = 10L * 1024 * 1024
        private const val MULTIPART_OVERHEAD_BYTES = 1024L * 1024
        private const val DRAIN_LIMIT_BYTES = 16L * 1024 * 1024
    }
}
