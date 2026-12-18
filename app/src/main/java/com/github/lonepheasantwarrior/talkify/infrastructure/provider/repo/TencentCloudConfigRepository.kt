package com.github.lonepheasantwarrior.talkify.infrastructure.provider.repo

import android.content.Context
import com.github.lonepheasantwarrior.talkify.domain.model.TencentCloudConfig
import com.github.lonepheasantwarrior.talkify.infrastructure.app.repo.SharedPreferencesAppConfigRepository

/**
 * 腾讯云语音合成供应商 - 配置仓储实现
 *
 * 字段读写由 [BasePrefsConfigRepository] 统一提供，此处仅声明字段映射。
 * 读取时按 [TencentCloudConfigMigration] 清理已下架的旧版预置音色，避免升级后
 * 界面选中音色与实际请求音色不一致或请求必然失败。
 *
 * 注意：全局配置（如"选择的供应商"）由 [SharedPreferencesAppConfigRepository] 管理
 */
class TencentCloudConfigRepository private constructor(
    context: Context?,
    store: KeyValueStore?
) : BasePrefsConfigRepository<TencentCloudConfig>(context, TencentCloudConfig::class.java, store) {

    constructor(context: Context) : this(context, null)

    /** 存储后端注入入口（单测以内存实现覆盖字段读写与旧配置迁移） */
    internal constructor(store: KeyValueStore) : this(null, store)

    /** 腾讯云流式文本合成不支持自定义 API 地址/模型 ID：不写入存储，保存时顺带清除历史残留键 */
    override fun serialize(config: TencentCloudConfig): Map<String, String> = mapOf(
        KEY_APP_ID to config.appId,
        KEY_SECRET_ID to config.secretId,
        KEY_SECRET_KEY to config.secretKey,
        KEY_VOICE_ID to config.voiceId
    )

    override fun deserialize(values: Map<String, String>): TencentCloudConfig = TencentCloudConfig(
        appId = values[KEY_APP_ID] ?: "",
        secretId = values[KEY_SECRET_ID] ?: "",
        secretKey = values[KEY_SECRET_KEY] ?: "",
        voiceId = TencentCloudConfigMigration.voiceId(values[KEY_VOICE_ID] ?: "")
    )

    private companion object {
        const val KEY_APP_ID = "app_id"
        const val KEY_SECRET_ID = "secret_id"
        const val KEY_SECRET_KEY = "secret_key"
        const val KEY_VOICE_ID = "voice_id"
    }
}

/**
 * 腾讯云旧版预置音色 → 最新音色列表兼容清理（纯函数，便于单测）。
 *
 * 旧版「超自然大模型音色」与部分「大模型音色」已从最新官方音色列表中下架；
 * 仅清理这些旧预置 ID，自定义/复刻音色（如 200000400）原样保留。
 * 兼容旧配置里携带的 Android 音色展示后缀（"音色ID::语言"），统一归一为纯音色 ID。
 */
internal object TencentCloudConfigMigration {

    private val REMOVED_PRESET_VOICE_IDS = setOf(
        // 旧版超自然大模型音色（已被超自然大模型 2.0 音色 402000~ 取代）
        "602003", "602004", "602005",
        "603000", "603001", "603002", "603003", "603004", "603005", "603006", "603007",
        // 旧版大模型音色（爱小豪 ~ 爱小简）
        "601008", "601009", "601010", "601011", "601012", "601013", "601014",
    )

    /** 已下架预置音色清空为默认（空串）；其余音色归一为纯音色 ID（去掉 "::语言" 后缀） */
    fun voiceId(voiceId: String): String {
        val trimmed = voiceId.trim()
        if (trimmed.isEmpty()) return ""
        val realId = trimmed.substringBefore("::").trim()
        return if (realId in REMOVED_PRESET_VOICE_IDS) "" else realId
    }
}
