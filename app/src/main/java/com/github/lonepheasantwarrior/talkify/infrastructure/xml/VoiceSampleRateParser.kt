package com.github.lonepheasantwarrior.talkify.infrastructure.xml

/**
 * 音色 XML `sampleRate` 属性解析（如 `8k/16k/24k`）。
 *
 * 取全部档位中的最高采样率；无法解析或为空时返回 null，由调用方决定兜底值。
 */
object VoiceSampleRateParser {

    private val ratePattern = Regex("(\\d+)k", RegexOption.IGNORE_CASE)

    fun parseMaxHz(sampleRateRange: String): Int? {
        if (sampleRateRange.isBlank()) return null
        val rates = sampleRateRange.split("/")
            .mapNotNull { part ->
                ratePattern.find(part)
                    ?.groupValues?.get(1)?.toIntOrNull()?.times(1000)
            }
        return rates.maxOrNull()
    }
}
