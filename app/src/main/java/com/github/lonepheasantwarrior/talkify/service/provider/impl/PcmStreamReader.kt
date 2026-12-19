package com.github.lonepheasantwarrior.talkify.service.provider.impl

import com.github.lonepheasantwarrior.talkify.domain.model.BaseProviderConfig
import com.github.lonepheasantwarrior.talkify.service.provider.HttpStreamingTtsProvider
import com.github.lonepheasantwarrior.talkify.service.provider.SynthesisParams
import com.github.lonepheasantwarrior.talkify.service.provider.TtsSynthesisListener
import okhttp3.Response
import okio.Buffer
import okio.BufferedSource

/** 仅用于响应体为裸 PCM 的接口。不要把成功状态码下的错误页或压缩音频送入扬声器。 */
abstract class RawPcmHttpTtsProvider : HttpStreamingTtsProvider() {
    final override suspend fun processStreamResponse(
        response: Response,
        chunkIndex: Int,
        config: BaseProviderConfig,
        params: SynthesisParams,
        listener: TtsSynthesisListener,
    ): Boolean {
        val body = response.body ?: return false
        // 部分兼容端点不标类型或只标 octet-stream；仅拦截明确不兼容的格式。
        body.contentType()?.let { type ->
            if (type.type == "text" || type.subtype.endsWith("+json") || type.subtype in NON_PCM_TYPES) {
                return false
            }
        }
        return readPcmStream(
            source = body.source(),
            frameSizeBytes = defaultAudioConfig.frameSizeBytes,
            active = { listener.isStreamSessionActive() },
            emit = { emitAudio(it, listener) },
        )
    }

    private companion object {
        val NON_PCM_TYPES = setOf(
            "json", "xml", "mpeg", "mp3", "wav", "wave", "x-wav", "ogg", "opus", "flac", "aac", "mp4", "webm",
        )
    }
}

/**
 * 读取原始 PCM 音频流并逐块回调。
 * 不缓冲整段响应；网络分包边界可能切断采样帧，后续由调用方 [RawPcmHttpTtsProvider.emitAudio] 的帧对齐器处理。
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
