package com.github.lonepheasantwarrior.talkify.domain.model

/** 已确认下架的原始音色 ID。持久配置可回退默认值；角色绑定必须显式报错，不能悄悄换人。 */
internal object RetiredVoiceIds {
    /** 旧版 bailian_qwen3_tts_voices.xml 的 48 个预置音色（旧接口不支持，新接口 ID 也不同） */
    private val LEGACY_PRESET_VOICE_IDS = setOf(
        "cherry", "serena", "ethan", "chelsie", "momo", "vivian", "moon", "maia", "kai",
        "nofish", "bella", "jennifer", "ryan", "katerina", "aiden", "eldric sage", "mia",
        "mochi", "bellona", "vincent", "bunny", "neil", "elias", "arthur", "nini", "seren",
        "pip", "stella", "bodega", "sonrisa", "alek", "dolce", "sohee", "ono anna", "lenn",
        "emilien", "andre", "radio gol", "jada", "dylan", "li", "marcus", "roy", "peter",
        "sunny", "eric", "rocky", "kiki"
    )

    fun isRetiredAliyunVoice(id: String) = id.lowercase() in LEGACY_PRESET_VOICE_IDS

    private val REMOVED_PRESET_VOICE_IDS = setOf(
        // 旧版超自然大模型音色（已被超自然大模型 2.0 音色 402000~ 取代）
        "602003", "602004", "602005",
        "603000", "603001", "603002", "603003", "603004", "603005", "603006", "603007",
        // 旧版大模型音色（爱小豪 ~ 爱小简）
        "601008", "601009", "601010", "601011", "601012", "601013", "601014",
    )

    fun isRetiredTencentCloudVoice(id: String) = id in REMOVED_PRESET_VOICE_IDS

    private const val LEGACY_URANUS_VOICE_SUFFIX = "_uranus_bigtts"
    private const val LEGACY_TOB_VOICE_SUFFIX = "_tob"
    private const val SEED_TTS3_VOICE_SUFFIX = "_v3_uranus_bigtts"

    fun isRetiredVolcengineVoice(id: String) = id.endsWith(LEGACY_TOB_VOICE_SUFFIX) ||
        (id.endsWith(LEGACY_URANUS_VOICE_SUFFIX) && !id.endsWith(SEED_TTS3_VOICE_SUFFIX))
}
