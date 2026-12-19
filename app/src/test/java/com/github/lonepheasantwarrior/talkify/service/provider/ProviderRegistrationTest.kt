package com.github.lonepheasantwarrior.talkify.service.provider

import com.github.lonepheasantwarrior.talkify.domain.model.ProviderIds
import com.github.lonepheasantwarrior.talkify.domain.model.TtsProviderRegistry
import org.junit.Assert.assertEquals
import org.junit.Test

class ProviderRegistrationTest {
    @Test
    fun everyEntryHasAUniqueStableIdAndMatchingRuntimeMetadata() {
        val ids = ProviderIds.entries.map { it.providerId }
        assertEquals(ids.size, ids.toSet().size)
        assertEquals(ids, TtsProviderRegistry.availableProviders.map { it.id })
        for (entry in ProviderIds.entries) {
            val provider = checkNotNull(TtsProviderFactory.createProvider(entry.providerId)) { entry.providerId }
            try {
                assertEquals(entry.providerId, provider.getProviderId())
                assertEquals(entry.displayName, provider.getProviderName())
                assertEquals(entry.defaultModelId, provider.getDefaultModelId())
                assertEquals(entry.subtitle, TtsProviderRegistry.getProvider(entry.providerId)?.subtitle)
            } finally {
                provider.release()
            }
        }
    }
}
