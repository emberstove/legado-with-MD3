package io.legado.app.help

import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * 进程内 Intent 附件表：把大对象放在静态表里、Intent 只携带 key，
 * 避免 TransactionTooLargeException。
 *
 * 条目由消费方通过 [get] 取走；但服务可能始终未收到 start（启动失败/被系统拒绝），
 * 条目会永久残留。这里按写入时间做惰性过期：放入时顺手清理超过 [TTL_MILLIS] 的旧条目。
 */
object IntentData {

    private const val TTL_MILLIS = 60_000L
    private const val MAX_ENTRIES = 64

    private class Entry(val data: Any, val createdAt: Long)

    private val lock = ReentrantLock()
    private val bigData = mutableMapOf<String, Entry>()

    @Synchronized
    fun put(key: String, data: Any?): String {
        data?.let {
            bigData[key] = Entry(it, System.currentTimeMillis())
        }
        return key
    }

    fun put(data: Any?): String {
        val key = System.currentTimeMillis().toString()
        lock.withLock {
            evictExpired()
            bigData[key] = Entry(data!!, System.currentTimeMillis())
        }
        return key
    }

    @Suppress("UNCHECKED_CAST")
    @Synchronized
    fun <T> get(key: String?): T? {
        if (key == null) return null
        val entry = bigData.remove(key) ?: return null
        return entry.data as? T
    }

    /** 清理超时未取走的条目；超上限时丢弃最旧的。仅在无参 [put] 路径上惰性执行。 */
    private fun evictExpired() {
        val now = System.currentTimeMillis()
        bigData.entries.removeAll { now - it.value.createdAt > TTL_MILLIS }
        if (bigData.size > MAX_ENTRIES) {
            bigData.entries.sortedBy { it.value.createdAt }
                .take(bigData.size - MAX_ENTRIES)
                .forEach { bigData.remove(it.key) }
        }
    }
}
