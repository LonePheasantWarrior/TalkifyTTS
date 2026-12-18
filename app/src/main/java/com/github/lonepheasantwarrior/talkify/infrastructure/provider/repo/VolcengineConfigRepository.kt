package com.github.lonepheasantwarrior.talkify.infrastructure.provider.repo

import android.content.Context
import com.github.lonepheasantwarrior.talkify.domain.model.VolcengineConfig
import com.github.lonepheasantwarrior.talkify.infrastructure.app.repo.SharedPreferencesAppConfigRepository

/**
 * 火山引擎（豆包 Seed TTS 3.0）供应商 - 配置仓储实现
 *
 * 字段读写由 [BasePrefsConfigRepository] 统一提供，此处仅声明字段映射。
 * 读取时按 [VolcengineConfigMigration] 清理旧版遗留配置，避免升级后请求必然失败。
 *
 * 注意：全局配置（如"选择的供应商"）由 [SharedPreferencesAppConfigRepository] 管理
 */
class VolcengineConfigRepository private constructor(
    context: Context?,
    store: KeyValueStore?
) : BasePrefsConfigRepository<VolcengineConfig>(context, VolcengineConfig::class.java, store) {

    constructor(context: Context) : this(context, null)

    /** 存储后端注入入口（单测以内存实现覆盖字段读写与旧配置迁移） */
    internal constructor(store: KeyValueStore) : this(null, store)

    override fun serialize(config: VolcengineConfig): Map<String, String> = mapOf(
        KEY_API_KEY to config.apiKey,
        KEY_VOICE_ID to config.voiceId,
        KEY_API_URL to config.apiUrl,
        KEY_MODEL_ID to config.modelId,
        KEY_STYLE_INSTRUCTION to config.styleInstruction
    )

    override fun deserialize(values: Map<String, String>): VolcengineConfig = VolcengineConfig(
        apiKey = values[KEY_API_KEY] ?: "",
        voiceId = VolcengineConfigMigration.voiceId(values[KEY_VOICE_ID] ?: ""),
        apiUrl = VolcengineConfigMigration.apiUrl(values[KEY_API_URL] ?: ""),
        modelId = VolcengineConfigMigration.modelId(values[KEY_MODEL_ID] ?: ""),
        styleInstruction = values[KEY_STYLE_INSTRUCTION] ?: ""
    )

    private companion object {
        const val KEY_API_KEY = "api_key"
        const val KEY_VOICE_ID = "voice_id"
        const val KEY_API_URL = "api_url"
        const val KEY_MODEL_ID = "model_id"
        const val KEY_STYLE_INSTRUCTION = "style_instruction"
    }
}

/**
 * 豆包 Seed TTS 旧版（2.0）持久配置 → 3.0 兼容清理（纯函数，便于单测）。
 *
 * 仅处理旧版本默认值与 2.0 预置音色规则，不拦截 3.0 自定义/复刻音色；
 * 无效值清空后由 3.0 默认值兜底。
 */
internal object VolcengineConfigMigration {

    private const val LEGACY_MODEL_ID = "seed-tts-2.0"
    private const val LEGACY_API_URL = "https://openspeech.bytedance.com/api/v3/tts/unidirectional"
    private const val LEGACY_URANUS_VOICE_SUFFIX = "_uranus_bigtts"
    private const val LEGACY_TOB_VOICE_SUFFIX = "_tob"
    private const val SEED_TTS3_VOICE_SUFFIX = "_v3_uranus_bigtts"

    /** 2.0 预置音色 ID 在 3.0 接口不可用：清空后由界面回落 3.0 默认音色 */
    fun voiceId(voiceId: String): String {
        val trimmed = voiceId.trim()
        if (trimmed.isEmpty()) return voiceId
        val isLegacy = trimmed.endsWith(LEGACY_TOB_VOICE_SUFFIX) ||
            (trimmed.endsWith(LEGACY_URANUS_VOICE_SUFFIX) && !trimmed.endsWith(SEED_TTS3_VOICE_SUFFIX))
        return if (isLegacy) "" else voiceId
    }

    /** 2.0 默认模型 ID 在 3.0 接口不可用：清空后回落 3.0 默认模型 */
    fun modelId(modelId: String): String {
        return if (modelId.trim() == LEGACY_MODEL_ID) "" else modelId
    }

    /** 2.0 默认接口地址在 3.0 接口不可用：清空后回落 3.0 默认地址 */
    fun apiUrl(apiUrl: String): String {
        return if (apiUrl.trim().trimEnd('/') == LEGACY_API_URL) "" else apiUrl
    }
}
