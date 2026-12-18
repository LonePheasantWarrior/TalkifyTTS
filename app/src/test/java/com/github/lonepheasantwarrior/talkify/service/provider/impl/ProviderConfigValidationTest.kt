package com.github.lonepheasantwarrior.talkify.service.provider.impl

import com.github.lonepheasantwarrior.talkify.domain.model.AzureConfig
import com.github.lonepheasantwarrior.talkify.domain.model.MiniMaxConfig
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ProviderConfigValidationTest {

    @Test
    fun `minimax validates api key and wss endpoint`() {
        val provider = MiniMaxProvider()
        try {
            assertNotNull(provider.validateConfig(MiniMaxConfig(apiKey = "")))
            assertNotNull(provider.validateConfig(MiniMaxConfig(apiKey = "k", apiUrl = "https://example.com/ws")))
            assertNotNull(provider.validateConfig(MiniMaxConfig(apiKey = "k", apiUrl = "wss://")))
            assertNull(provider.validateConfig(MiniMaxConfig(apiKey = "k")))
            assertNull(
                provider.validateConfig(
                    MiniMaxConfig(apiKey = "k", apiUrl = "wss://api.minimaxi.com/ws/v1/t2a_v2")
                )
            )
        } finally {
            provider.release()
        }
    }

    @Test
    fun `azure validates custom wss endpoint and accepts default`() {
        val provider = AzureProvider()
        try {
            assertNotNull(provider.validateConfig(AzureConfig(apiUrl = "http://example.com")))
            assertNotNull(provider.validateConfig(AzureConfig(apiUrl = "wss://")))
            assertNull(provider.validateConfig(AzureConfig()))
            assertNull(provider.validateConfig(AzureConfig(apiUrl = "wss://example.com/edge/v1?x=1")))
        } finally {
            provider.release()
        }
    }
}
