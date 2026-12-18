package com.github.lonepheasantwarrior.talkify.service.provider

import kotlin.math.ln
import kotlin.math.roundToInt

/**
 * 归一 Android / 供应商语言标签为基础语种子标签（小写）。
 *
 * 系统 TTS 请求带地区后缀（如 `zh-CN`、`en-US`、`zho_CN`），按语言选默认音色
 * 的映射必须只看基础语种，否则 `en-US` 会落空回退中文默认音色。
 */
internal fun baseLanguageTag(language: String?): String? {
    val normalized = language?.trim()?.lowercase(java.util.Locale.ROOT) ?: return null
    return normalized.substringBefore('-').substringBefore('_').ifEmpty { null }
}

/** 同时兼容 Android 三字母地区码和带脚本标签的 BCP-47 请求。 */
internal fun isCantoneseTag(language: String): Boolean {
    val tag = language.trim().lowercase(java.util.Locale.ROOT).replace('_', '-')
    return when (tag.substringBefore('-')) {
        "yue" -> true
        "zh", "zho", "chi", "cmn" -> {
            val region = tag.substringAfter('-', "").removePrefix("hant-").removePrefix("hans-")
                .substringBefore('-')
            region == "hk" || region == "hkg" || region == "mo" || region == "mac" || region == "yue"
        }
        else -> false
    }
}

/**
 * Android TTS 合成参数到各供应商 API 参数的映射。
 *
 * Android 侧参数范围：
 * - pitch / speechRate: [0, 200]，100 为默认值
 * - volume: [0.0, 1.0]，1.0 为默认值
 *
 * 各映射器为纯函数，便于单元测试与跨供应商复用。
 */
internal object AzureParamMapper {

    /** Android 语速 [0,200] → Azure 相对百分比（如 "+50%" / "-20%"） */
    fun convertRate(speechRate: Float): String {
        val ratePercent = ((speechRate - 100) / 100 * 100).toInt()
        return if (ratePercent >= 0) "+${ratePercent}%" else "${ratePercent}%"
    }

    /** Android 音量 [0,1] → Azure 相对百分比（如 "+50%" / "-50%"） */
    fun convertVolume(volume: Float): String {
        val volumePercent = (volume * 100 - 100).toInt()
        return if (volumePercent >= 0) "+${volumePercent}%" else "${volumePercent}%"
    }

    /** Android 音调 [0,200] → Azure 相对Hz偏移（如 "+50Hz" / "-25Hz"） */
    fun convertPitch(pitch: Float): String {
        val pitchHz = ((pitch - 100) / 100 * 50).toInt()
        return if (pitchHz >= 0) "+${pitchHz}Hz" else "${pitchHz}Hz"
    }
}

internal object VolcengineParamMapper {

    private const val MIN_SPEED = 0.5
    private const val MAX_SPEED = 2.0
    private const val MIN_VOLUME = 0.5
    private const val ANDROID_MAX_VOLUME = 1.0
    private const val MIN_PITCH = -12
    private const val MAX_PITCH = 12

    /** Android 语速 [0,200] → 3.0 voice_settings.speed [0.5,2.0]，100 映射为 1.0 */
    fun convertSpeed(androidRate: Float): Double {
        return (androidRate / 100.0).coerceIn(MIN_SPEED, MAX_SPEED)
    }

    /**
     * Android 音量 [0,1] → 3.0 voice_settings.volume [0.5,1.0]，1.0 映射为默认 1.0。
     * API 允许最高 2.0，应用侧保守映射到默认音量，保留衰减能力且不主动放大。
     */
    fun convertVolume(androidVolume: Float): Double {
        val clamped = androidVolume.coerceIn(0f, ANDROID_MAX_VOLUME.toFloat()).toDouble()
        return MIN_VOLUME + clamped * (ANDROID_MAX_VOLUME - MIN_VOLUME)
    }

    /**
     * Android 音调 [0,200]（倍率，100=原调）→ 3.0 voice_settings.pitch 半音 [-12,12]。
     * 采用对数映射：2 倍频（200）对应升八度 +12 半音，0.5 倍频（50）对应降八度 -12 半音。
     */
    fun convertPitch(androidPitch: Float): Int {
        val ratio = (androidPitch / 100f).coerceAtLeast(0.01f).toDouble()
        val semitones = 12.0 * ln(ratio) / ln(2.0)
        return semitones.roundToInt().coerceIn(MIN_PITCH, MAX_PITCH)
    }
}

internal object TencentParamMapper {

    /** 实际语速倍率下界（对应 Speed=-2） */
    private const val MIN_REAL_SPEED = 0.6f

    /** 实际语速倍率上界（Android 200 → 2.0 倍，低于腾讯上限 2.5 倍） */
    private const val MAX_REAL_SPEED = 2.5f

    /**
     * Android 语速 [0,200] → 腾讯 Speed [-2,6]。
     *
     * 腾讯 Speed 与实际语速倍率为分段线性关系（官方「语速转换」示例）：
     * - -2→0.6x、-1→0.8x、0→1.0x（默认）、1→1.2x、2→1.5x、6→2.5x
     * - 支持两位小数插值（如 0.9x→-0.5、1.25x→1.17）
     *
     * 按官方区间线性反算并保留两位小数，保证 Android 语速细调连续生效；
     * 100 映射为 0（1.0 倍默认）。
     */
    fun convertSpeechRate(androidRate: Float): Float {
        val real = (androidRate / 100f).coerceIn(MIN_REAL_SPEED, MAX_REAL_SPEED)
        val speed = when {
            real < 0.8f -> -2f + (real - 0.6f) / 0.2f
            real < 1.0f -> -1f + (real - 0.8f) / 0.2f
            real < 1.2f -> (real - 1.0f) / 0.2f
            real < 1.5f -> 1f + (real - 1.2f) / 0.3f
            else -> 2f + (real - 1.5f) / 1.0f * 4f
        }
        return (speed * 100f).roundToInt() / 100f
    }

    /**
     * Android 音量 [0,1] → 腾讯 Volume [-10,0]。
     *
     * 腾讯音量 0 为正常音量，范围 [-10,10]；Android 音量 1.0 即正常音量，
     * 因此只做衰减映射（1.0→0、0→-10），不主动放大，避免默认朗读音量过冲失真。
     */
    fun convertVolume(androidVolume: Float): Float {
        val raw = (androidVolume.coerceIn(0f, 1f) - 1f) * 10f
        return (raw.coerceIn(-10f, 0f) * 100f).roundToInt() / 100f
    }
}

internal object MiniMaxParamMapper {

    /** Android 语速 [0,200] → MiniMax [0.5, 2.0] */
    fun convertSpeechRate(androidRate: Float): Float {
        return when {
            androidRate <= 50f -> 0.5f
            androidRate >= 200f -> 2.0f
            else -> androidRate / 100f
        }
    }

    /**
     * Android 音量 [0,1] → MiniMax vol (0, 10]，默认 1.0。
     * 采用保守映射，避免极端增益导致输出削波失真。
     */
    fun convertVolume(volume: Float): Float {
        return (1.0f + volume * 1.0f).coerceIn(0.1f, 10f)
    }
}

internal object GoogleParamMapper {

    /**
     * Android 语速 [0,200] → Gemini speech_metadata.style 语气提示。
     *
     * Gemini TTS 没有数值化的语速参数，仅支持通过 style 自然语言控制语速
     * （如 "speaking slowly" / "speaking rapidly"）。为避免轻微偏离默认语速
     * 时产生不必要的风格干预，仅在明显偏离（<0.75x 或 >1.5x）时给出提示。
     *
     * @return 风格提示短语，默认语速区间返回 null（不干预）
     */
    fun speechRateStyleHint(androidRate: Float): String? {
        return when {
            androidRate < 75f -> "speaking slowly"
            androidRate > 150f -> "speaking rapidly"
            else -> null
        }
    }
}

internal object OpenAIParamMapper {

    /**
     * Android 语速 [0,200] → OpenAI instructions 语气提示。
     *
     * gpt-4o-mini-tts 不支持数值化的 speed 参数，语速经 instructions
     * 自然语言控制（如 "speaking slowly" / "speaking rapidly"）。
     * 与 [GoogleParamMapper] 同一策略：仅在明显偏离（<0.75x 或 >1.5x）时提示。
     *
     * @return 风格提示短语，默认语速区间返回 null（不干预）
     */
    fun speechRateStyleHint(androidRate: Float): String? {
        return when {
            androidRate < 75f -> "speaking slowly"
            androidRate > 150f -> "speaking rapidly"
            else -> null
        }
    }
}

internal object AliyunParamMapper {

    private const val MIN_RATE = 0.5f
    private const val MAX_RATE = 2.0f
    private const val MIN_PITCH = 0.5f
    private const val MAX_PITCH = 2.0f
    private const val DEFAULT_VOLUME = 50

    /** Android 语速 [0,200] → 百炼 rate [0.5,2.0]，100 映射为 1.0（两位小数） */
    fun convertRate(androidRate: Float): Float {
        return roundTo2((androidRate / 100f).coerceIn(MIN_RATE, MAX_RATE))
    }

    /** Android 音调 [0,200] → 百炼 pitch [0.5,2.0]，100 映射为 1.0（两位小数） */
    fun convertPitch(androidPitch: Float): Float {
        return roundTo2((androidPitch / 100f).coerceIn(MIN_PITCH, MAX_PITCH))
    }

    /**
     * Android 音量 [0,1] → 百炼 volume [0,50]（服务端默认 50）。
     *
     * 1.0 对应服务端默认音量，只做衰减不主动放大，避免默认朗读增益过冲失真。
     */
    fun convertVolume(androidVolume: Float): Int {
        val clamped = androidVolume.coerceIn(0f, 1f)
        return (clamped * DEFAULT_VOLUME).roundToInt()
    }

    /**
     * Qwen-Audio-TTS 多语种与方言音色支持的方言代号（音色列表页「语言与方言取值范围」）。
     * 仅用于原样透传用户请求语言中的方言标签；普通语种见下方基础映射。
     */
    private val DIALECT_HINTS = setOf(
        "zh-yue", "zh-ne", "zh-gs", "zh-gz", "zh-ha", "zh-he", "zh-hb", "zh-hn",
        "zh-nx", "zh-sx", "zh-shan", "zh-sd", "zh-qd", "zh-sc", "zh-cq", "zh-yn",
        "zh-jx", "zh-zj", "zh-nb", "zh-sh"
    )

    /**
     * Android 请求语言 → 百炼 language_hints 单值（仅第一个元素生效）。
     *
     * 覆盖 16 种基础语种（zh/en/fr/de/ja/ko/ru/pt/th/id/vi/es/it/ms/fil/ar）、
     * 粤语及 20 种中文方言标签；`Auto`/未知语言返回 null，由服务端自动识别。
     */
    fun languageHint(language: String?): String? {
        val tag = language?.trim()?.lowercase(java.util.Locale.ROOT) ?: return null
        if (tag.isEmpty() || tag == "auto") return null
        val normalized = tag.replace('_', '-')
        val rawBase = normalized.substringBefore('-')
        // Android 上游可能传 ISO 639-2 三字母代码（zho/chi/cmn），统一规范为 zh
        val base = when (rawBase) {
            "zho", "chi", "cmn" -> "zh"
            else -> rawBase
        }
        if (isCantoneseTag(normalized)) return "zh-yue"
        if (base == "zh") {
            val dialect = "zh-" + normalized.substringAfter('-', "").substringBefore('-')
            if (dialect in DIALECT_HINTS) return dialect
        }
        return when (base) {
            "zh" -> "zh"
            "en", "eng" -> "en"
            "ja", "jpn" -> "ja"
            "ko", "kor" -> "ko"
            "fr", "fra", "fre" -> "fr"
            "de", "deu", "ger" -> "de"
            "es", "spa" -> "es"
            "it", "ita" -> "it"
            "pt", "por" -> "pt"
            "ru", "rus" -> "ru"
            "th", "tha" -> "th"
            "id", "ind", "in" -> "id"
            "vi", "vie" -> "vi"
            "ms", "msa", "may" -> "ms"
            "fil", "tl", "tgl" -> "fil"
            "ar", "ara" -> "ar"
            else -> null
        }
    }

    private fun roundTo2(value: Float): Float = (value * 100f).roundToInt() / 100f
}
