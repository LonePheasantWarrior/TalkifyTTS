package com.github.lonepheasantwarrior.talkify.service.provider

import android.media.AudioFormat

/**
 * TTS 供应商音频配置
 *
 * 封装供应商特定的音频参数，支持不同供应商使用不同的音频格式
 * 便于多供应商适配和配置管理
 *
 * @param sampleRate 采样率（Hz），默认 24000
 * @param audioFormat 音频格式（AudioFormat.ENCODING_PCM_16BIT 等）
 * @param channelCount 声道数，默认 1（单声道）
 */
data class AudioConfig(
    val sampleRate: Int = DEFAULT_SAMPLE_RATE,
    val audioFormat: Int = DEFAULT_AUDIO_FORMAT,
    val channelCount: Int = DEFAULT_CHANNEL_COUNT
) {
    companion object {
        const val DEFAULT_SAMPLE_RATE = 24000
        const val DEFAULT_AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT
        const val DEFAULT_CHANNEL_COUNT = 1

        /**
         * 通义千问 Qwen-Audio-TTS 默认配置
         * 百炼流式语音合成请求 pcm 格式，输出 PCM 16-bit 24 kHz 单声道
         */
        val QWEN_AUDIO_TTS = AudioConfig(
            sampleRate = 24000,
            audioFormat = AudioFormat.ENCODING_PCM_16BIT,
            channelCount = 1
        )

        /**
         * 豆包语音合成 3.0 默认配置
         * 参考火山引擎文档，输出 PCM 16-bit 24 kHz 单声道
         */
        val SEED_TTS3 = AudioConfig(
            sampleRate = 24000,
            audioFormat = AudioFormat.ENCODING_PCM_16BIT,
            channelCount = 1
        )

        /**
         * 腾讯云流式文本语音合成默认配置
         * 参考腾讯云文档，PCM 16-bit 单声道；实际请求采样率按音色 XML 的最高支持档位
         * （8k/16k/24k）确定，此处 24000Hz 仅作元数据兜底
         */
        val TENCENT_TTS = AudioConfig(
            sampleRate = 24000,
            audioFormat = AudioFormat.ENCODING_PCM_16BIT,
            channelCount = 1
        )

        /**
         * 微软语音合成默认配置
         * 参考 edge-tts 文档，音频输出格式为 24kHz MP3
         */
        val MICROSOFT_TTS = AudioConfig(
            sampleRate = 24000,
            audioFormat = AudioFormat.ENCODING_PCM_16BIT,
            channelCount = 1
        )

        /**
         * 小米 MiMo 语音合成默认配置
         * 参考小米 MiMo API 文档，音频输出格式为 PCM 16bit 24kHz
         */
        val XIAOMI_MIMO_TTS = AudioConfig(
            sampleRate = 24000,
            audioFormat = AudioFormat.ENCODING_PCM_16BIT,
            channelCount = 1
        )

        /**
         * Google Gemini TTS 默认配置
         * 参考 Gemini API 文档，流式合成默认输出 headerless raw PCM 16bit 24kHz
         */
        val GEMINI_TTS = AudioConfig(
            sampleRate = 24000,
            audioFormat = AudioFormat.ENCODING_PCM_16BIT,
            channelCount = 1
        )

        /**
         * OpenAI 语音合成默认配置
         * 参考 OpenAI Audio API 文档，response_format=pcm 输出
         * headerless raw PCM 16bit 24kHz（16-bit signed, low-endian）
         */
        val OPENAI_TTS = AudioConfig(
            sampleRate = 24000,
            audioFormat = AudioFormat.ENCODING_PCM_16BIT,
            channelCount = 1
        )

        /**
         * MiniMax 语音合成默认配置
         * 参考 MiniMax API 文档，音频输出格式为 PCM 16bit 32kHz
         * MiniMax 返回的是 hex 编码的 PCM 数据
         */
        val MINIMAX_TTS = AudioConfig(
            sampleRate = 32000,
            audioFormat = AudioFormat.ENCODING_PCM_16BIT,
            channelCount = 1
        )

        /**
         * 创建标准配置
         *
         * @param sampleRate 采样率
         * @param channelCount 声道数
         * @return 标准音频配置
         */
        fun createStandard(sampleRate: Int = DEFAULT_SAMPLE_RATE, channelCount: Int = 1): AudioConfig {
            return AudioConfig(
                sampleRate = sampleRate,
                audioFormat = AudioFormat.ENCODING_PCM_16BIT,
                channelCount = channelCount
            )
        }
    }

    /**
     * 单帧字节数（每采样字节数 × 声道数）
     *
     * AudioTrack / SynthesisCallback 以帧为单位消费；流式分块必须按此边界对齐，
     * 否则不足一帧的尾字节会被丢弃，后续样本全部错位。
     */
    val frameSizeBytes: Int
        get() = channelCount * bytesPerSample(audioFormat)

    /**
     * 获取音频格式描述
     *
     * @return 格式描述字符串
     */
    fun getFormatDescription(): String {
        val formatName = when (audioFormat) {
            AudioFormat.ENCODING_PCM_16BIT -> "PCM_16BIT"
            AudioFormat.ENCODING_PCM_8BIT -> "PCM_8BIT"
            AudioFormat.ENCODING_PCM_FLOAT -> "PCM_FLOAT"
            AudioFormat.ENCODING_INVALID -> "INVALID"
            else -> "UNKNOWN($audioFormat)"
        }
        return "${sampleRate}Hz, $formatName, ${if (channelCount == 1) "mono" else "stereo"}"
    }

    private fun bytesPerSample(format: Int): Int = when (format) {
        AudioFormat.ENCODING_PCM_8BIT -> 1
        AudioFormat.ENCODING_PCM_FLOAT -> 4
        else -> 2
    }
}
