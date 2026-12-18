package com.github.lonepheasantwarrior.talkify.service.provider.impl

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import okio.ByteString
import java.io.OutputStream
import java.net.SocketTimeoutException
import java.nio.ByteOrder

/**
 * 一次朗读独占请求表与音频管道。消息由同一 WebSocket 的读线程顺序交付；
 * 切换会话只替换绑定，不在连接锁内进行可能阻塞的管道写入。
 */
internal class AzureStreamSession(
    requestIds: List<String>,
    private val output: OutputStream,
    private val isActive: () -> Boolean,
) {
    private class Chunk {
        val completion = CompletableDeferred<Result<Unit>>()
        var ended = false
        var buffered: MutableList<ByteArray>? = null
    }

    private val chunks = List(requestIds.size) { Chunk() }
    private val byId = buildMap {
        requestIds.forEachIndexed { index, id -> put(id, chunks[index]) }
    }
    private var head = 0

    @Volatile
    private var lastProgressNanos = System.nanoTime()

    /** WebSocket 心跳仍可正常而合成已挂起。仅本块有效音频能延长等待，不限制长文本总时长。 */
    suspend fun await(index: Int, idleTimeoutMs: Long = 30_000L) {
        val completion = chunks[index].completion
        val started = System.nanoTime()
        var remaining = idleTimeoutMs
        while (true) {
            val result = withTimeoutOrNull(remaining) { completion.await() }
            if (result != null) return result.getOrThrow()
            val idleMs = (System.nanoTime() - maxOf(started, lastProgressNanos)) / 1_000_000L
            remaining = idleTimeoutMs - idleMs
            if (remaining <= 0L) throw SocketTimeoutException("等待语音分块响应超时")
        }
    }

    private fun write(data: ByteArray) {
        output.write(data)
        lastProgressNanos = System.nanoTime()
    }

    fun fail(cause: Throwable) {
        for (chunk in chunks) chunk.completion.complete(Result.failure(cause))
    }

    // 只接受头部中的精确字段，不把正文、无 ID 帧或其他会话的迟到事件归给队首。
    private fun chunkFor(headers: String, path: String): Chunk? {
        var id: String? = null
        var matches = false
        for (line in headers.lineSequence()) {
            if (line.isEmpty()) break
            when {
                line.startsWith("X-RequestId:", ignoreCase = true) -> {
                    if (id != null) return null
                    id = line.substringAfter(':').trim()
                }
                line.startsWith("Path:", ignoreCase = true) ->
                    matches = line.substringAfter(':').trim() == path
            }
        }
        if (!matches || id == null) return null
        return byId[id]?.takeUnless { it.ended || it.completion.isCompleted }
    }

    fun onAudio(bytes: ByteString) {
        if (!isActive() || bytes.size < 2) return
        // 协议头长度为大端 16 位（显式声明，避免依赖 ByteBuffer 默认字节序）
        val buffer = bytes.asByteBuffer().order(ByteOrder.BIG_ENDIAN)
        val length = buffer.short.toInt() and 0xffff
        if (buffer.remaining() <= length) return
        val header = ByteArray(length)
        buffer.get(header)
        val chunk = chunkFor(String(header, Charsets.UTF_8), "audio") ?: return
        val data = ByteArray(buffer.remaining())
        buffer.get(data)
        if (chunk === chunks[head]) {
            write(data)
        } else {
            val queue = chunk.buffered ?: mutableListOf<ByteArray>().also { chunk.buffered = it }
            queue.add(data)
        }
    }

    fun onText(text: String) {
        if (!isActive()) return
        val chunk = chunkFor(text, "turn.end") ?: return
        chunk.ended = true
        // 预取块可能先结束。只有连续完成的队首可以推进，且必须先排空其音频再通知等待方。
        if (chunk !== chunks[head]) return
        while (head < chunks.size && isActive()) {
            val current = chunks[head]
            current.buffered?.let { queue ->
                for (data in queue) {
                    if (!isActive()) return
                    write(data)
                }
                current.buffered = null
            }
            if (!current.ended) break
            head++
            current.completion.complete(Result.success(Unit))
        }
    }
}

/** 连接仅在上次正常结束、尚未断开时可复用；旧会话的清理不能摘除新绑定。 */
internal class AzureStreamBinding {
    @Volatile
    var current: AzureStreamSession? = null
        private set
    private var closed = false

    @Synchronized
    fun attach(stream: AzureStreamSession): Boolean {
        if (closed || current != null) return false
        current = stream
        return true
    }

    @Synchronized
    fun detach(stream: AzureStreamSession): Boolean {
        if (current !== stream) return false
        current = null
        return true
    }

    fun close(cause: Throwable) {
        val stream = synchronized(this) {
            closed = true
            current.also { current = null }
        }
        stream?.fail(cause)
    }
}
