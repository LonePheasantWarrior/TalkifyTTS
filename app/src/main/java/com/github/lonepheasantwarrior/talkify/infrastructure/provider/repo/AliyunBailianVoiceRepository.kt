package com.github.lonepheasantwarrior.talkify.infrastructure.provider.repo

import android.content.Context
import com.github.lonepheasantwarrior.talkify.R
import com.github.lonepheasantwarrior.talkify.domain.model.ProviderIds
import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceInfo
import com.github.lonepheasantwarrior.talkify.infrastructure.xml.VoiceXmlEntry

class AliyunBailianVoiceRepository(
    context: Context
) : BaseXmlVoiceRepository(
    context = context,
    xmlResId = R.xml.bailian_qwen_audio_tts_voices,
    expectedProviderId = ProviderIds.AliyunBailian.providerId
) {

    override fun VoiceXmlEntry.toVoiceInfo(): VoiceInfo =
        VoiceInfo(
            voiceId = id,
            displayName = displayName,
            group = group.ifBlank { null },
            language = language
        )
}
