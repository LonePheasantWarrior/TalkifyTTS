package com.github.lonepheasantwarrior.talkify.infrastructure.provider.repo

import com.github.lonepheasantwarrior.talkify.domain.model.TtsProvider
import com.github.lonepheasantwarrior.talkify.domain.repository.RecentVoiceCatalog
import com.github.lonepheasantwarrior.talkify.domain.repository.RecentVoiceRepository
import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 近期在线音色目录的本地缓存实现。
 *
 * 使用独立于供应商配置键（`engine_{providerId}_*`）的 `voice_recent_{providerId}` 键，
 * 配置仓储的保存与清理不会触碰缓存；旧版存放在配置中的 `voice_snapshot` 在首次读取时
 * 自动迁移并移除，升级用户无需重新浏览目录。
 */
internal class SharedPrefsRecentVoiceRepository(
    private val store: KeyValueStore,
) : RecentVoiceRepository {

    override suspend fun recent(provider: TtsProvider): List<VoiceInfo> = withContext(Dispatchers.IO) {
        val key = key(provider.id)
        store.getString(key)?.let { return@withContext RecentVoiceCatalogCodec.decode(it) }
        val legacyKey = legacyKey(provider.id)
        val legacy = store.getString(legacyKey) ?: return@withContext emptyList()
        val migrated = RecentVoiceCatalogCodec.decode(legacy)
        store.edit { editor ->
            editor.putString(key, RecentVoiceCatalogCodec.encode(migrated))
            editor.remove(legacyKey)
        }
        migrated
    }

    override fun replace(provider: TtsProvider, voices: List<VoiceInfo>) {
        store.edit {
            it.putString(key(provider.id), RecentVoiceCatalogCodec.encode(voices.take(RecentVoiceCatalog.LIMIT)))
        }
    }

    private fun key(providerId: String) = "voice_recent_$providerId"

    private fun legacyKey(providerId: String) = "engine_${providerId}_voice_snapshot"
}

internal fun recentVoiceRepository(context: android.content.Context): RecentVoiceRepository =
    SharedPrefsRecentVoiceRepository(
        SharedPreferencesKeyValueStore(context, BasePrefsConfigRepository.PREFS_NAME)
    )
