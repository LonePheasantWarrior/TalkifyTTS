package com.github.lonepheasantwarrior.talkify.infrastructure.provider.repo

import android.content.Context
import com.github.lonepheasantwarrior.talkify.domain.model.AliyunBailianConfig
import com.github.lonepheasantwarrior.talkify.infrastructure.app.repo.SharedPreferencesAppConfigRepository

/**
 * 阿里云百炼语音合成供应商 - 配置仓储实现
 *
 * 字段读写由 [BasePrefsConfigRepository] 统一提供，此处仅声明字段映射。
 * 读取时按 [AliyunBailianConfigMigration] 清理旧版 DashScope 引擎遗留配置，
 * 避免升级后仍向新引擎发送旧模型、旧音色或旧 HTTP 端点。
 *
 * 注意：全局配置（如"选择的供应商"）由 [SharedPreferencesAppConfigRepository] 管理
 */
class AliyunBailianConfigRepository private constructor(
    context: Context?,
    store: KeyValueStore?
) : BasePrefsConfigRepository<AliyunBailianConfig>(context, AliyunBailianConfig::class.java, store) {

    constructor(context: Context) : this(context, null)

    /** 存储后端注入入口（单测以内存实现覆盖字段读写与旧配置迁移） */
    internal constructor(store: KeyValueStore) : this(null, store)

    override fun serialize(config: AliyunBailianConfig): Map<String, String> = mapOf(
        KEY_API_KEY to config.apiKey,
        KEY_VOICE_ID to config.voiceId,
        KEY_API_URL to config.apiUrl,
        KEY_MODEL_ID to config.modelId
    )

    override fun deserialize(values: Map<String, String>): AliyunBailianConfig = AliyunBailianConfig(
        apiKey = values[KEY_API_KEY] ?: "",
        voiceId = AliyunBailianConfigMigration.voiceId(values[KEY_VOICE_ID] ?: ""),
        apiUrl = AliyunBailianConfigMigration.apiUrl(values[KEY_API_URL] ?: ""),
        modelId = AliyunBailianConfigMigration.modelId(values[KEY_MODEL_ID] ?: "")
    )

    private companion object {
        const val KEY_API_KEY = "api_key"
        const val KEY_VOICE_ID = "voice_id"
        const val KEY_API_URL = "api_url"
        const val KEY_MODEL_ID = "model_id"
    }
}

/**
 * 旧版 DashScope（Qwen3-TTS）持久配置 → Qwen-Audio-TTS 流式引擎兼容清理（纯函数，便于单测）。
 *
 * 只清理旧引擎的默认值/预置音色，不拦截新引擎自定义、复刻与声音设计音色；
 * 清理为空后由新引擎默认值兜底。
 */
internal object AliyunBailianConfigMigration {

    private const val LEGACY_API_URL = "https://dashscope.aliyuncs.com/api/v1"

    /** 旧版 bailian_qwen3_tts_voices.xml 的 48 个预置音色（旧接口不支持，新接口 ID 也不同） */
    private val LEGACY_PRESET_VOICE_IDS = setOf(
        "cherry", "serena", "ethan", "chelsie", "momo", "vivian", "moon", "maia", "kai",
        "nofish", "bella", "jennifer", "ryan", "katerina", "aiden", "eldric sage", "mia",
        "mochi", "bellona", "vincent", "bunny", "neil", "elias", "arthur", "nini", "seren",
        "pip", "stella", "bodega", "sonrisa", "alek", "dolce", "sohee", "ono anna", "lenn",
        "emilien", "andre", "radio gol", "jada", "dylan", "li", "marcus", "roy", "peter",
        "sunny", "eric", "rocky", "kiki"
    )

    /** 旧预置音色清空为默认；新音色/复刻音色保留，并归一去掉 Android 展示后缀 "::语言" */
    fun voiceId(voiceId: String): String {
        val trimmed = voiceId.trim()
        if (trimmed.isEmpty()) return ""
        val realId = trimmed.substringBefore("::").trim()
        if (realId.lowercase() in LEGACY_PRESET_VOICE_IDS) return ""
        return realId
    }

    /** 旧 Qwen3-TTS / qwen-tts 模型在新流式引擎不可用：清空后回落默认模型 */
    fun modelId(modelId: String): String {
        val trimmed = modelId.trim()
        if (trimmed.isEmpty()) return ""
        val lower = trimmed.lowercase()
        val isLegacy = lower == "qwen-tts" || lower.startsWith("qwen-tts-") ||
            lower == "qwen3-tts" || lower.startsWith("qwen3-tts-")
        return if (isLegacy) "" else modelId
    }

    /** 旧版 HTTP 端点在新 WebSocket 引擎不可用：清空后回落默认 WSS 地址 */
    fun apiUrl(apiUrl: String): String {
        val trimmed = apiUrl.trim()
        if (trimmed.isEmpty()) return ""
        return if (trimmed.trimEnd('/').equals(LEGACY_API_URL, ignoreCase = true)) "" else apiUrl
    }
}
