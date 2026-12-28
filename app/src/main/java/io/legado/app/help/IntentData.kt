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

    /** 所有访问路径共用同一把锁，避免 @Synchronized 与 ReentrantLock 分别保护同一 map。 */
    private val lock = ReentrantLock()
    private val bigData = mutableMapOf<String, Entry>()
    private var sequence = 0L

    @Suppress("UNCHECKED_CAST")
    fun <T> get(key: String?): T? {
        if (key == null) return null
        return lock.withLock {
            val entry = bigData.remove(key) ?: return@withLock null
            entry.data as? T
        }
    }

    fun put(key: String, data: Any?): String {
        lock.withLock {
            evictExpired()
            if (data != null) {
                bigData[key] = Entry(data, System.currentTimeMillis())
            }
        }
        return key
    }

    /** 生成进程内唯一 key；同毫秒多次写入不会互相覆盖。data 为 null 时不入表，避免 NPE。 */
    fun put(data: Any?): String {
        return lock.withLock {
            evictExpired()
            val key = "${System.currentTimeMillis()}-${sequence++}"
            if (data != null) {
                bigData[key] = Entry(data, System.currentTimeMillis())
            }
            key
        }
    }

    /** 清理超时未取走的条目；超上限时丢弃最旧的。调用方必须持有 [lock]。 */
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
