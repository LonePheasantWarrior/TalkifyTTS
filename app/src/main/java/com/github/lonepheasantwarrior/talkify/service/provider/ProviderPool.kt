package com.github.lonepheasantwarrior.talkify.service.provider

import com.github.lonepheasantwarrior.talkify.service.TtsLogger
import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 按供应商共享运行实例。只保留一个空闲实例；切换或关闭不打断在用的租约。
 * 锁只保护引用计数和缓存身份，停止与释放在锁外执行。
 */
internal class ProviderPool(
    private val create: (String) -> TtsProviderApi? = TtsProviderFactory::createProvider,
) : Closeable {
    class Lease internal constructor(
        val provider: TtsProviderApi,
        private val returnLease: () -> Unit,
    ) : Closeable {
        private val returned = AtomicBoolean()
        override fun close() {
            if (returned.compareAndSet(false, true)) returnLease()
        }
    }

    private class Entry(val provider: TtsProviderApi, var users: Int = 0)

    private val entries = mutableMapOf<String, Entry>()
    private var retainedId: String? = null
    private var closed = false

    fun acquire(id: String): Lease? = synchronized(entries) {
        if (closed) return null
        val entry = entries.getOrPut(id) { Entry(create(id) ?: return null) }
        entry.users++
        Lease(entry.provider) {
            val retired = synchronized(entries) {
                entry.users--
                if (entry.users == 0 && retainedId != id) entries.remove(id) else null
            }
            retired?.dispose()
        }
    }

    fun retain(id: String) {
        val retired = synchronized(entries) {
            if (closed || retainedId == id) return
            val previous = retainedId
            retainedId = id
            if (previous != null && entries[previous]?.users == 0) entries.remove(previous) else null
        }
        retired?.dispose()
    }

    override fun close() {
        val retired = synchronized(entries) {
            closed = true
            val previous = retainedId
            retainedId = null
            if (previous != null && entries[previous]?.users == 0) entries.remove(previous) else null
        }
        retired?.dispose()
    }

    private fun Entry.dispose() {
        try {
            provider.stop()
        } catch (e: Exception) {
            TtsLogger.w("Provider stop failed: ${e.javaClass.simpleName}")
        }
        try {
            provider.release()
        } catch (e: Exception) {
            TtsLogger.w("Provider release failed: ${e.javaClass.simpleName}")
        }
    }
}
