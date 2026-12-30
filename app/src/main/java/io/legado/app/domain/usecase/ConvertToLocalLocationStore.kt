package io.legado.app.domain.usecase

import android.content.Context
import android.net.Uri
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import io.legado.app.utils.ACache
import io.legado.app.utils.isContentScheme
import io.legado.app.utils.takePersistablePermissionSafely
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import splitties.init.appCtx

/**
 * 「转为本地书」的保存目录记忆：为空表示使用默认应用内私有目录；
 * 用户在系统目录选择器中选定后，三个转换入口共享同一个位置并持久保存，
 * 同时持久化 SAF 读写授权，避免重启或清除缓存后丢失位置/权限。
 */
object ConvertToLocalLocationStore {
    private const val PREFS_NAME = "ConvertToLocalLocation"
    private const val KEY_DIR_URI = "dirUri"
    private const val LEGACY_CACHE_KEY = "convertToLocalDirUri"

    private val prefs by lazy { appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }

    private val _dirUri = MutableStateFlow(load())
    val dirUri: StateFlow<String?> get() = _dirUri

    private fun isSupportedDir(value: String?): Boolean =
        value != null && (value.startsWith("content://") || value.startsWith("file://"))

    private fun load(): String? {
        val stored = runCatching { prefs.getString(KEY_DIR_URI, null) }.getOrNull()
            ?.takeIf(::isSupportedDir)
        if (stored != null) return stored
        // 从旧版 ACache(cacheDir) 一次性迁移，避免清缓存后丢失已选位置
        val legacy = runCatching {
            ACache.get().getAsString(LEGACY_CACHE_KEY)?.takeIf(::isSupportedDir)
        }.getOrNull()
        return legacy?.also { save(it.toUri()) }
    }

    fun save(uri: Uri) {
        val value = uri.toString()
        if (uri.isContentScheme()) {
            uri.takePersistablePermissionSafely(appCtx)
        }
        prefs.edit().putString(KEY_DIR_URI, value).apply()
        _dirUri.value = value
    }

    fun clear() {
        prefs.edit().remove(KEY_DIR_URI).apply()
        runCatching { ACache.get().remove(LEGACY_CACHE_KEY) }
        _dirUri.value = null
    }

    /** 从备份 config.xml 恢复地址；不尝试取授权（备份不携带 SAF 权限），由界面提示重选。 */
    fun restoreFromBackup(value: String?) {
        val uri = value?.takeIf(::isSupportedDir)
        prefs.edit().apply {
            if (uri == null) remove(KEY_DIR_URI) else putString(KEY_DIR_URI, uri)
        }.apply()
        runCatching { ACache.get().remove(LEGACY_CACHE_KEY) }
        _dirUri.value = uri
    }

    fun displayName(uriString: String?): String? {
        if (uriString.isNullOrBlank()) return null
        val uri = uriString.toUri()
        if (!uri.isContentScheme()) {
            return uri.path?.let { File(it).name }?.takeIf { it.isNotBlank() }
                ?: uriString
        }
        return runCatching {
            DocumentFile.fromTreeUri(appCtx, uri)?.name
        }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.takeIf { it.isNotBlank() }
    }

    /** 已保存的目录是否仍可写；content 目录还要有持久授权，失效时提示用户重新选择。 */
    fun isUsable(uriString: String?): Boolean {
        if (uriString.isNullOrBlank()) return false
        val uri = runCatching { uriString.toUri() }.getOrNull() ?: return false
        if (!uri.isContentScheme()) {
            return runCatching {
                val dir = File(uri.path ?: return false)
                dir.isDirectory && dir.canWrite()
            }.getOrDefault(false)
        }
        val hasGrant = runCatching {
            appCtx.contentResolver.persistedUriPermissions.any { it.uri == uri }
        }.getOrDefault(false)
        if (!hasGrant) return false
        return runCatching {
            DocumentFile.fromTreeUri(appCtx, uri)?.canWrite() == true
        }.getOrDefault(false)
    }
}
