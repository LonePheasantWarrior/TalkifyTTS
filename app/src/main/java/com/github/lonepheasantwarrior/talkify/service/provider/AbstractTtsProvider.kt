package com.github.lonepheasantwarrior.talkify.service.provider

import android.content.Context
import android.speech.tts.Voice
import androidx.annotation.XmlRes
import com.github.lonepheasantwarrior.talkify.R
import com.github.lonepheasantwarrior.talkify.TalkifyAppHolder
import com.github.lonepheasantwarrior.talkify.domain.model.BaseProviderConfig
import com.github.lonepheasantwarrior.talkify.infrastructure.xml.VoiceXmlParser
import com.github.lonepheasantwarrior.talkify.service.TtsLogger
import java.util.Locale

/** 音色名称分隔符：Android Voice 名称格式为 "<真实音色名>::<显示名/语言标记>" */
internal const val VOICE_NAME_SEPARATOR = "::"

abstract class AbstractTtsProvider : TtsProviderApi {

    @Volatile
    protected var isReleased: Boolean = false
        private set

    // ==================== 会话代际（P1-15/P2-A7） ====================

    /**
     * 会话代际计数器：[synthesize] 每次进入须自增并捕获快照，全部回调出口
     * 校验快照与当前值一致才允许触达监听器——"stop 后立即 synthesize"交错时，
     * 取消是协作式的，旧会话在取消信号生效前产出的残留回调（网络竞态窗口内
     * 到达）被静默丢弃，不会污染新会话。
     */
    private val sessionGeneration = java.util.concurrent.atomic.AtomicLong(0)

    /**
     * 开启新合成会话：自增代际并返回本会话快照。
     * 入口同时应取消上一会话的合成任务（对齐 MiniMax/LocalModelProvider 的入口取消）。
     */
    protected fun beginSynthesisSession(): Long = sessionGeneration.incrementAndGet()

    /**
     * 作废当前会话：stop() 后残留回调（取消信号生效前的竞态窗口内到达）
     * 被出口校验静默丢弃，直到下一次 synthesize 开启新会话
     */
    protected fun invalidateSynthesisSession() {
        sessionGeneration.incrementAndGet()
    }

    /** 本会话是否仍为当前会话；不匹配时回调应静默丢弃并做会话局部清理 */
    protected fun isSynthesisSessionActive(session: Long): Boolean =
        !isReleased && session == sessionGeneration.get()

    protected open val tag: String
        get() = javaClass.simpleName

    // ==================== 元数据钩子 ====================

    /**
     * 供应商支持的音色 ID 列表（通常来自 XML 资源）。
     *
     * 基于该列表提供 [getSupportedVoices] / [getDefaultVoiceId] / [isVoiceIdCorrect]
     * 的通用实现；音色模型特殊的供应商（如阿里云 SDK 枚举、本地模型注册表）直接覆写方法。
     */
    protected open val voiceIds: List<String>
        get() = emptyList()

    /** [voiceIds] 为空时的兜底默认音色 */
    protected open val fallbackVoiceId: String
        get() = ""

    /** 支持的语言代码列表（ISO 639-2 三字母代码） */
    protected open val supportedLanguages: Array<String>
        get() = emptyArray()

    /** [getDefaultLanguage] 的默认返回值 */
    protected open fun createDefaultLanguage(): Array<String> {
        return arrayOf(Locale.SIMPLIFIED_CHINESE.isO3Language, Locale.SIMPLIFIED_CHINESE.isO3Country, "")
    }

    /** 供应商特有配置项的标签映射（键 → 字符串资源 ID），通用标签见 [getConfigLabel] */
    protected open val configLabels: Map<String, Int>
        get() = emptyMap()

    override fun getSupportedLanguages(): Set<String> {
        return supportedLanguages.toSet()
    }

    override fun getDefaultLanguage(): Array<String> {
        return createDefaultLanguage()
    }

    /**
     * 系统发现入口会反复调用 onGetVoices：缓存 音色 × 语言 的 Voice 列表，
     * 避免每次重复构造（阿里云 153 音色 × 17 语言规模下尤其明显）。
     */
    private val supportedVoicesCache: List<Voice> by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        val voices = mutableListOf<Voice>()
        for (langCode in supportedLanguages) {
            for (voiceId in voiceIds) {
                voices.add(
                    Voice(
                        "$voiceId$VOICE_NAME_SEPARATOR$langCode",
                        Locale.forLanguageTag(langCode),
                        Voice.QUALITY_NORMAL,
                        Voice.LATENCY_NORMAL,
                        true,
                        emptySet()
                    )
                )
            }
        }
        voices
    }

    override fun getSupportedVoices(): List<Voice> = supportedVoicesCache

    override fun getDefaultVoiceId(
        lang: String?,
        country: String?,
        variant: String?,
        currentVoiceId: String?
    ): String {
        val defaultVoice = voiceIds.firstOrNull() ?: fallbackVoiceId
        if (!currentVoiceId.isNullOrBlank()) {
            return "$currentVoiceId$VOICE_NAME_SEPARATOR$lang"
        }
        return "$defaultVoice$VOICE_NAME_SEPARATOR$lang"
    }

    override fun isVoiceIdCorrect(voiceId: String?): Boolean {
        if (voiceId == null) return false
        val realVoiceName = extractRealVoiceName(voiceId)
        return realVoiceName != null && voiceIds.contains(realVoiceName)
    }

    /**
     * 类型安全的 isConfigured 实现：
     * 配置为目标类型且满足 [predicate] 时视为已配置
     */
    protected inline fun <reified C : BaseProviderConfig> isConfiguredAs(
        config: BaseProviderConfig?,
        predicate: (C) -> Boolean
    ): Boolean {
        val result = config is C && predicate(config)
        TtsLogger.d("$tag: isConfigured = $result")
        return result
    }

    override fun getConfigLabel(configKey: String, context: Context): String? {
        configLabels[configKey]?.let { return context.getString(it) }
        return when (configKey) {
            "api_url" -> context.getString(R.string.api_url_label)
            "model_id" -> context.getString(R.string.model_id_label)
            "voice_id" -> context.getString(R.string.voice_select_label)
            else -> null
        }
    }

    override fun stop() {
        TtsLogger.d("$tag: stop called")
        // N1：停止即作废当前会话——"stop 后、下次 synthesize 前"的窗口内，
        // 残留回调（取消信号生效前的竞态窗口内到达）不能再通过代际校验。
        // 覆写 stop() 的子类须自行作废会话（调用 super.stop() 或 invalidateSynthesisSession()）
        invalidateSynthesisSession()
    }

    override fun release() {
        TtsLogger.i("$tag: release called")
        isReleased = true
        invalidateSynthesisSession()
    }

    /** 固定输出格式供应商的默认 PCM 配置；按音色/模型变化的供应商覆写 [resolveAudioConfig] */
    protected open val defaultAudioConfig: AudioConfig
        get() = AudioConfig()

    override fun resolveAudioConfig(config: BaseProviderConfig, voiceId: String?): AudioConfig =
        defaultAudioConfig

    /**
     * 为「具体配置 + 音色」构造已知输出格式能力。
     * 子类仅在真实请求路径会尊重 `voiceOverride` 且输出格式可靠时调用。
     */
    protected fun knownPcmCapability(
        config: BaseProviderConfig,
        voiceId: String,
        audioConfig: AudioConfig = resolveAudioConfig(config, voiceId),
    ): VoiceOutputCapability {
        if (voiceId.isBlank() || !isVoiceIdCorrect(voiceId)) {
            return VoiceOutputCapability.Unsupported(VoiceCapabilityReason.VOICE_UNSUPPORTED)
        }
        return VoiceOutputCapability.Known(audioConfig)
    }

    /** 请求级音色覆盖优先；传入的覆盖值先剥离 Android Voice 展示后缀。 */
    protected fun resolveRequestVoiceId(
        configuredVoiceId: String,
        params: SynthesisParams,
    ): String {
        val override = params.voiceOverride
            ?.let { extractRealVoiceName(it) ?: it }
            ?.trim()
            ?.takeIf { it.isNotBlank() }
        return override ?: configuredVoiceId
    }

    /**
     * 默认 API 地址，返回空字符串表示供应商不支持自定义 API 地址。
     * 子类可按需重写。
     */
    override fun getDefaultApiUrl(): String = ""

    /**
     * 默认模型 ID，返回空字符串表示供应商不支持自定义模型 ID。
     * 子类可按需重写。
     */
    override fun getDefaultModelId(): String = ""

    protected fun checkNotReleased() {
        if (isReleased) {
            val message = "Provider has been released"
            TtsLogger.e("$tag: $message")
            throw IllegalStateException(message)
        }
    }

    protected fun logDebug(message: String) {
        TtsLogger.d("$tag: $message")
    }

    protected fun logInfo(message: String) {
        TtsLogger.i("$tag: $message")
    }

    protected fun logWarning(message: String) {
        TtsLogger.w("$tag: $message")
    }

    protected fun logError(message: String, throwable: Throwable? = null) {
        TtsLogger.e("$tag: $message", throwable)
    }

    /**
     * 检查文本是否包含可朗读的文字内容。
     *
     * 按 Unicode 码点识别字母或数字：纯数字台词（如 `“123。”`）和补充平面文字
     * （如 U+20000）都是可朗读内容，不能因 UTF-16 逐字符判定而静默跳过。
     */
    protected fun containsReadableText(text: String): Boolean {
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            if (Character.isLetter(cp) || Character.isDigit(cp)) return true
            i += Character.charCount(cp)
        }
        return false
    }

    /**
     * 从 Android 本地音色名称中提取真实的音色标识符。
     *
     * 格式："<真实音色名>::<显示名称>"，提取 `::` 之前的部分。
     * 若不包含分隔符，则返回原始名称。
     */
    protected fun extractRealVoiceName(androidVoiceName: String?): String? {
        if (androidVoiceName == null) return null
        return if (androidVoiceName.contains(VOICE_NAME_SEPARATOR)) {
            androidVoiceName.substringBefore(VOICE_NAME_SEPARATOR)
        } else {
            androidVoiceName
        }
    }

    /**
     * 从 XML 资源加载音色 ID 列表。
     *
     * 使用 [VoiceXmlParser] 解析语音定义的 XML 资源文件，
     * 提取其中的音色标识符列表。
     *
     * @param xmlResId XML 资源 ID（如 R.xml.minimax_voices）
     * @return 音色 ID 列表，解析失败或 Context 不可用时返回空列表
     */
    protected fun loadVoiceIdsFromXml(@XmlRes xmlResId: Int): List<String> {
        val context = TalkifyAppHolder.getContext()
        return if (context != null) {
            try {
                VoiceXmlParser.parseVoiceIds(context, xmlResId)
            } catch (e: Exception) {
                TtsLogger.e("$tag: Failed to load voice IDs from resource", throwable = e)
                emptyList()
            }
        } else {
            TtsLogger.w("$tag: Context not available, voice IDs will be empty")
            emptyList()
        }
    }
}
