package com.github.lonepheasantwarrior.talkify.service.provider

/**
 * PCM 字节流帧对齐器
 *
 * 网络/HTTP 分块边界可能落在采样帧中间（16bit 单声道时一帧仅 2 字节），
 * 而 AudioTrack / SynthesisCallback 以帧为单位消费，写入尾部不足一帧的
 * 字节会被丢弃——其后所有样本随之错位，听感为持续的刺耳噪声。
 * 本类跨分块缓存不足一帧的尾字节，只向下游输出完整帧。
 *
 * 非线程安全：每个流式会话（每条 HTTP 响应）创建独立实例。
 */
internal class PcmFrameAssembler(private val frameSizeBytes: Int) {

    init {
        require(frameSizeBytes > 0) { "frameSizeBytes must be > 0" }
    }

    private val tail = ByteArray(frameSizeBytes - 1)
    private var pending = 0
    val hasPendingBytes: Boolean get() = pending != 0

    /**
     * 输入一段任意长度的 PCM 字节，返回其中可安全按帧消费的完整前缀。
     * 返回空数组表示本次输入尚不足以构成一帧，全部字节留待下次拼接。
     */
    fun feed(data: ByteArray): ByteArray {
        if (data.isEmpty()) return data
        val total = pending + data.size
        val remainder = total % frameSizeBytes
        if (pending == 0 && remainder == 0) return data
        if (total < frameSizeBytes) {
            data.copyInto(tail, destinationOffset = pending)
            pending = total
            return EMPTY
        }

        // 先拼入上次的尾字节，再直接复制有效前缀；避免先拼接整包再裁掉帧尾。
        val output = ByteArray(total - remainder)
        tail.copyInto(output, endIndex = pending)
        data.copyInto(output, destinationOffset = pending, endIndex = data.size - remainder)
        if (remainder != 0) data.copyInto(tail, startIndex = data.size - remainder)
        pending = remainder
        return output
    }

    private companion object {
        val EMPTY = ByteArray(0)
    }
}
