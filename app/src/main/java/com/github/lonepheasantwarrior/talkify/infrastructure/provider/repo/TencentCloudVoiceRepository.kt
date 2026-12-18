package com.github.lonepheasantwarrior.talkify.infrastructure.provider.repo

import android.content.Context
import com.github.lonepheasantwarrior.talkify.R
import com.github.lonepheasantwarrior.talkify.domain.model.ProviderIds
import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceInfo
import com.github.lonepheasantwarrior.talkify.infrastructure.xml.VoiceSampleRateParser
import com.github.lonepheasantwarrior.talkify.infrastructure.xml.VoiceXmlEntry

class TencentCloudVoiceRepository(
    context: Context
) : BaseXmlVoiceRepository(
    context = context,
    xmlResId = R.xml.tencent_tts_voices,
    expectedProviderId = ProviderIds.TencentCloud.providerId
) {

    override fun VoiceXmlEntry.toVoiceInfo(): VoiceInfo =
        VoiceInfo(
            voiceId = id,
            displayName = displayName,
            group = group,
            language = language,
            sampleRate = VoiceSampleRateParser.parseMaxHz(sampleRate)
        )
}
