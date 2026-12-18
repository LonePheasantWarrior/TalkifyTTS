package com.github.lonepheasantwarrior.talkify.domain.repository

import com.github.lonepheasantwarrior.talkify.domain.model.TtsProvider

/**
 * 在线音色的近期目录窗口。
 *
 * 只保留最近选择、其所在页以及既往近期条目，按 ID 去重并限制上限；
 * 仅用于本地试听和选声，不替代供应商完整目录。
 */
object RecentVoiceCatalog {
    const val LIMIT = 150

    fun merge(selected: VoiceInfo, page: List<VoiceInfo>, previous: List<VoiceInfo>): List<VoiceInfo> =
        (listOf(selected) + page + previous).distinctBy { it.voiceId }.take(LIMIT)

    /** 当前配置音色缺失元数据时补一个占位条目，始终排在最前且不超过窗口上限。 */
    fun withCurrent(voices: List<VoiceInfo>, currentVoiceId: String): List<VoiceInfo> {
        if (currentVoiceId.isBlank() || voices.any { it.voiceId == currentVoiceId }) return voices
        return listOf(VoiceInfo(currentVoiceId, currentVoiceId)) + voices.take(LIMIT - 1)
    }
}

/** 近期在线音色目录的本地存储，按供应商隔离；不保存凭据或供应商配置。 */
interface RecentVoiceRepository {
    suspend fun recent(provider: TtsProvider): List<VoiceInfo>

    fun replace(provider: TtsProvider, voices: List<VoiceInfo>)
}
