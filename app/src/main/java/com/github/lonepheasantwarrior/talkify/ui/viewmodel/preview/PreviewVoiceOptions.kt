package com.github.lonepheasantwarrior.talkify.ui.viewmodel.preview

import com.github.lonepheasantwarrior.talkify.domain.model.BaseProviderConfig
import com.github.lonepheasantwarrior.talkify.domain.model.SearchableVoiceConfig
import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceInfo

/** 首页试听可临时切换音色，但默认播放应与系统朗读一致。自定义选项不进入遥测白名单。 */
internal class PreviewVoiceOptions(
    private val catalog: List<VoiceInfo> = emptyList(),
    config: BaseProviderConfig? = null,
    private val effectiveId: String = "",
    customLabel: String = "",
) {
    val voices: List<VoiceInfo>
    val initial: VoiceInfo?

    init {
        val visible = (config as? SearchableVoiceConfig)?.previewVoices(catalog) ?: catalog
        val custom = effectiveId.isNotBlank() && effectiveId != config?.voiceId && !isCatalogVoice(effectiveId)
        voices = if (custom) listOf(VoiceInfo(effectiveId, customLabel)) + visible else visible
        initial = voices.find { it.voiceId == effectiveId } ?: voices.firstOrNull()
    }

    fun isCatalogVoice(id: String) = catalog.any { it.voiceId == id }

    fun overrideFor(selected: VoiceInfo?): String? = selected?.voiceId?.takeUnless { it == effectiveId }
}
