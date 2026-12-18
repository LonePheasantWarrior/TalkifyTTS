package com.github.lonepheasantwarrior.talkify.service.provider.impl

import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import okio.ByteString.Companion.decodeBase64
import java.io.StringReader

/** 只解码增量音频，跳过原文、规范化文本和对齐数组，不构造时间轴对象树。 */
internal fun readAudioPayload(data: String): ByteArray? = JsonReader(StringReader(data)).use { reader ->
    var audio: String? = null
    reader.beginObject()
    while (reader.hasNext()) {
        when (reader.nextName()) {
            "audio_base64" -> audio = if (reader.peek() == JsonToken.STRING) reader.nextString() else return null
            "error" -> return null
            else -> reader.skipValue()
        }
    }
    reader.endObject()
    if (reader.peek() != JsonToken.END_DOCUMENT) return null
    audio?.decodeBase64()?.toByteArray()
}
