package com.github.lonepheasantwarrior.talkify.service.provider.impl

import okio.Buffer
import okio.BufferedSource

/**
 * 读取原始 PCM 音频流并逐块回调（Fish Audio `/v1/tts` 与 ElevenLabs `/stream` 的响应体）。
 *
 * 不缓冲整段响应；网络分包边界可能切断采样帧，后续由调用方 [emitAudio] 的帧对齐器处理。
 * 返回成功要求会话仍有效、至少收到一个字节且总字节数为完整帧的整数倍。
 */
internal suspend fun readPcmStream(
    source: BufferedSource,
    frameSizeBytes: Int,
    active: () -> Boolean,
    emit: suspend (ByteArray) -> Unit,
): Boolean {
    require(frameSizeBytes > 0) { "frameSizeBytes must be > 0" }
    val buffer = Buffer()
    var bytes = 0L
    while (active()) {
        val read = source.read(buffer, READ_SIZE)
        if (read == -1L) break
        if (read == 0L) continue
        val chunk = buffer.readByteArray()
        bytes += chunk.size
        emit(chunk)
    }
    return active() && bytes > 0 && bytes % frameSizeBytes == 0L
}

private const val READ_SIZE = 8192L
