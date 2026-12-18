package com.github.lonepheasantwarrior.talkify.service.provider.impl

import com.github.lonepheasantwarrior.talkify.R
import com.github.lonepheasantwarrior.talkify.domain.model.AliyunBailianConfig
import com.github.lonepheasantwarrior.talkify.domain.model.RetiredVoiceIds
import com.github.lonepheasantwarrior.talkify.domain.model.TencentCloudConfig
import com.github.lonepheasantwarrior.talkify.domain.model.VolcengineConfig
import com.github.lonepheasantwarrior.talkify.infrastructure.xml.VoiceSampleRateParser
import com.github.lonepheasantwarrior.talkify.infrastructure.xml.VoiceXmlEntry
import com.github.lonepheasantwarrior.talkify.infrastructure.xml.XmlVoiceCatalog
import com.github.lonepheasantwarrior.talkify.infrastructure.xml.languageTagsFor
import com.github.lonepheasantwarrior.talkify.infrastructure.xml.tencentVoiceLanguages
import com.github.lonepheasantwarrior.talkify.service.provider.IndexedVoiceDiscovery
import com.github.lonepheasantwarrior.talkify.service.provider.VoiceOutputCapability
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class ProviderCatalogTest {
    private fun catalog(name: String): List<VoiceXmlEntry> {
        val xml = File("src/main/res/xml/$name.xml")
        val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(xml).getElementsByTagName("voice")
        val entries = List(nodes.length) { index ->
            val node = nodes.item(index) as Element
            VoiceXmlEntry(
                id = node.getAttribute("id"),
                displayName = node.getAttribute("displayName"),
                language = node.getAttribute("language"),
                description = node.getAttribute("description"),
                group = node.getAttribute("group"),
                model = node.getAttribute("model"),
                sampleRate = node.getAttribute("sampleRate"),
            )
        }
        assertTrue(entries.all { it.id.isNotBlank() && it.displayName.isNotBlank() })
        assertEquals(entries.size, entries.distinctBy { it.id }.size)
        return entries
    }

    @Test
    fun `bailian model filtering follows actual catalog and preserves custom endpoints`() {
        val catalog = XmlVoiceCatalog.build(R.xml.bailian_qwen_audio_tts_voices, catalog("bailian_qwen_audio_tts_voices"))
        val voices = catalog.voices
        assertEquals(AliyunBailianProvider.DEFAULT_VOICE_ID, voices.first().voiceId)
        assertFalse(voices.any { RetiredVoiceIds.isRetiredAliyunVoice(it.voiceId) })
        assertEquals(voices, catalog.voicesFor(AliyunBailianProvider.DEFAULT_MODEL_ID))
        assertEquals(voices, catalog.voicesFor("custom-model"))
        val plus = catalog.voicesFor(" qwen-audio-3.1-tts-plus ")
        assertTrue(plus.isNotEmpty() && plus.size < voices.size)
        assertTrue(plus.all { it.languages.label == "多语种与方言" })
        val model = "qwen-audio-3.1-tts-plus"
        val flashOnly = voices.first { it !in plus }.voiceId
        assertTrue(plus === catalog.voicesFor(model))
        assertFalse(catalog.allows(flashOnly, model))
        assertEquals(plus.first().voiceId, catalog.compatibleSelection(flashOnly, model))
        assertEquals("clone", catalog.compatibleSelection("clone", model))
        assertFalse(catalog.allows("Cherry", "custom-model"))
        assertTrue(voices.all { catalog.allows(it.voiceId, model) == (it in plus) })
    }

    @Test
    fun configuredDiscoveryAndCapabilityMatchEditorWithoutMutatingEarlierViews() {
        val catalog = XmlVoiceCatalog.build(R.xml.bailian_qwen_audio_tts_voices, catalog("bailian_qwen_audio_tts_voices"))
        val provider = AliyunBailianProvider(
            engineFactory = AliyunStreamTtsEngineFactory { error("Discovery must not initialize SDK") },
            deviceIdProvider = { error("Discovery must not access device ID") },
            sessionIdleTimeoutMs = 1000,
            catalogSource = { catalog },
        )
        try {
            val config = AliyunBailianConfig(modelId = " qwen-audio-3.1-tts-plus ")
            val plus = provider.discoveryFor(config)
            val flash = provider.discoveryFor(AliyunBailianConfig())
            val ids = catalog.voicesFor(config.modelId).map { it.voiceId }.toSet()
            for (id in catalog.ids) {
                assertTrue(flash.isVoiceIdCorrect(id))
                assertEquals(id in ids, plus.isVoiceIdCorrect(id))
                assertEquals(id in ids, provider.getVoiceOutputCapability(config, id) is VoiceOutputCapability.Known)
            }
            assertTrue(plus === provider.discoveryFor(config))
            assertTrue(flash === provider.discoveryFor(AliyunBailianConfig(modelId = "custom")))
        } finally {
            provider.release()
        }
    }

    @Test
    fun emptyCatalogPreservesSelectionEvenWhenRetired() {
        val empty = XmlVoiceCatalog.build(R.xml.tencent_tts_voices, emptyList())
        assertFalse(empty.allows("603002", ""))
        assertEquals("603002", empty.compatibleSelection("603002", ""))
    }

    @Test
    fun allBundledVoiceListsHaveUniqueIdsAndDisplayNamesArePresent() {
        File("src/main/res/xml").listFiles()!!.filter {
            it.extension == "xml" && "voices" in it.name
        }.forEach { catalog(it.nameWithoutExtension) }
    }

    @Test
    fun sharedCatalogMapsSampleRatesLocalesAndRetirementBeforeIndexing() {
        val entries = catalog("tencent_tts_voices")
        val tx = XmlVoiceCatalog.build(R.xml.tencent_tts_voices, entries + VoiceXmlEntry("603002", "old"))
        assertTrue(tx.isRetired("603002"))
        assertFalse("603002" in tx.ids)
        for (entry in entries) {
            val info = requireNotNull(tx[entry.id])
            assertEquals(VoiceSampleRateParser.parseMaxHz(entry.sampleRate), info.sampleRate)
            assertEquals(tencentVoiceLanguages(entry.language), info.languages.discoveryCodes)
            assertEquals(languageTagsFor(info.languages.discoveryCodes), info.languages.tags)
        }
        val azure = XmlVoiceCatalog.build(R.xml.microsoft_tts_voices, catalog("microsoft_tts_voices"))
        assertTrue(azure.voices.isNotEmpty())
        assertTrue(azure.voices.all { it.languages.label == it.voiceId.substringBeforeLast('-') })
    }

    @Test
    fun `tencent presets declare usable sample rates and system languages`() {
        val voices = catalog("tencent_tts_voices")
        assertEquals(TencentCloudProvider.DEFAULT_VOICE_ID.toString(), voices.first().id)
        for (voice in voices) {
            assertFalse(RetiredVoiceIds.isRetiredTencentCloudVoice(voice.id))
            assertTrue(voice.id.toInt() > 0)
            assertTrue(VoiceSampleRateParser.parseMaxHz(voice.sampleRate) in listOf(8000, 16000, 24000))
            assertTrue(voice.id, tencentVoiceLanguages(voice.language).isNotEmpty())
        }
        assertEquals(listOf("eng"), tencentVoiceLanguages("英文"))
        assertEquals(listOf("yue", "eng"), tencentVoiceLanguages("港粤/英文"))
    }

    @Test
    fun `discovery validates the pair and falls back within the requested language`() {
        val index = IndexedVoiceDiscovery(
            listOf("cn", "en"), arrayOf("zho", "eng"), "cn",
            { if (it == "cn") listOf("zho") else listOf("eng") },
            { arrayOf("zho", "CHN", "") },
        )
        assertFalse(index.isVoiceIdCorrect("cn::eng"))
        assertTrue(index.isVoiceIdCorrect("en::eng"))
        assertEquals("en::eng", index.getDefaultVoiceId("eng", "", "", "cn"))
        assertEquals("cn::zho", index.getDefaultVoiceId(null, null, null, "custom"))
        // 请求语言存在但该语种下没有任何音色：必须回退到发现列表中真实存在的组合
        val sparse = IndexedVoiceDiscovery(
            listOf("cn"), arrayOf("zho", "eng", "yue"), "cn",
            { if (it == "cn") listOf("zho") else emptyList() },
            { arrayOf("zho", "CHN", "") },
        )
        assertEquals(setOf("zho"), sparse.getSupportedLanguages())
        assertEquals("cn::zho", sparse.getDefaultVoiceId("eng", "", "", null))
        assertEquals("cn::zho", sparse.getDefaultVoiceId("yue", "", "", "cn::yue"))
        // 无任何可发现音色时不伪造 "fallback::lang"
        val empty = IndexedVoiceDiscovery(
            emptyList(), arrayOf("zho"), "fb", { emptyList() }, { arrayOf("zho", "CHN", "") },
        )
        assertEquals("fb", empty.getDefaultVoiceId("zho", null, null, null))
    }

    @Test
    fun `volcengine presets survive migration`() {
        val voices = catalog("volcengine_seed_tts3_voices")
        assertEquals(VolcengineProvider.FALLBACK_VOICE_ID, voices.first().id)
        assertFalse(voices.any { RetiredVoiceIds.isRetiredVolcengineVoice(it.id) })
    }

    @Test
    fun `volcengine discovery maps per voice language and isolates cantonese`() {
        val entries = catalog("volcengine_seed_tts3_voices")
        val catalog = XmlVoiceCatalog.build(R.xml.volcengine_seed_tts3_voices, entries)
        val languages = catalog.voices.associate { it.voiceId to it.languages.discoveryCodes }
        assertTrue(languages.values.all { it.isNotEmpty() })
        assertTrue(languages.values.all { langs -> langs.all { it in setOf("zho", "eng", "yue") } })
        val cantonese = entries.filter { it.id.contains("cantonese", ignoreCase = true) }
        assertEquals(2, cantonese.size)
        assertTrue(cantonese.all { languages[it.id] == listOf("yue") })
        // 非粤语音色不得被暴露给 yue，反之粤语也不冒充中文/英文音色
        val nonCantonese = entries.filterNot { it.id.contains("cantonese", ignoreCase = true) }
        assertTrue(nonCantonese.none { "yue" in languages.getValue(it.id) })
        assertTrue(entries.any { languages.getValue(it.id) == listOf("eng") })
    }

    @Test
    fun `retired profile bindings cannot pass as custom voices`() {
        val providers = listOf(
            Triple(AliyunBailianProvider(), AliyunBailianConfig(), "Cherry::zho"),
            Triple(VolcengineProvider(), VolcengineConfig(), "zh_female_vv_uranus_bigtts::zho"),
            Triple(TencentCloudProvider(), TencentCloudConfig(), "603002::zho"),
        )
        for ((provider, config, id) in providers) {
            try {
                assertTrue(provider.getVoiceOutputCapability(config, id) is VoiceOutputCapability.Unsupported)
            } finally {
                provider.release()
            }
        }
    }
}
