package io.legado.app.domain.usecase

import android.net.Uri
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import io.legado.app.utils.ACache
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import splitties.init.appCtx

/**
 * 「转为本地书」的保存目录记忆：为空表示使用默认应用内私有目录；
 * 用户在系统目录选择器中选定后，三个转换入口共享同一个位置并持久化。
 */
object ConvertToLocalLocationStore {
    private const val CACHE_KEY = "convertToLocalDirUri"

    private val _dirUri = MutableStateFlow(load())
    val dirUri: StateFlow<String?> get() = _dirUri

    private fun load(): String? = runCatching {
        ACache.get().getAsString(CACHE_KEY)?.takeIf { it.startsWith("content://") }
    }.getOrNull()

    fun save(uri: Uri) {
        val value = uri.toString()
        ACache.get().put(CACHE_KEY, value)
        _dirUri.value = value
    }

    fun clear() {
        ACache.get().remove(CACHE_KEY)
        _dirUri.value = null
    }

    fun displayName(uriString: String?): String? {
        if (uriString.isNullOrBlank()) return null
        return runCatching {
            DocumentFile.fromTreeUri(appCtx, uriString.toUri())?.name
        }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: uriString.toUri().lastPathSegment?.takeIf { it.isNotBlank() }
    }
}
