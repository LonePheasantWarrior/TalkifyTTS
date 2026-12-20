package com.github.lonepheasantwarrior.talkify

import androidx.compose.foundation.layout.height
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.github.lonepheasantwarrior.talkify.domain.model.ConfigItem
import com.github.lonepheasantwarrior.talkify.ui.components.ConfigEditor
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.github.lonepheasantwarrior.talkify.domain.model.VoiceLanguages
import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceInfo
import com.github.lonepheasantwarrior.talkify.ui.components.CatalogVoicePicker
import com.github.lonepheasantwarrior.talkify.ui.theme.TalkifyTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class VoicePickerInteractionTest {
    @get:Rule val compose = createComposeRule()

    @Test fun saveStaysReachableOnShortScreensAndRespectsValidation() {
        val error = mutableStateOf<String?>("地址无效")
        var saves = 0
        compose.setContent {
            TalkifyTheme(darkTheme = false, dynamicColor = false) {
                ConfigEditor(
                    providerName = "示例",
                    isModified = true,
                    configItems = List(8) { ConfigItem("field$it", "字段$it", "") },
                    availableVoices = emptyList(),
                    onItemValueChange = { _, _ -> },
                    onSaveClick = { saves++ },
                    onVoiceSelected = {},
                    modifier = Modifier.height(280.dp),
                    validationError = error.value,
                )
            }
        }
        compose.onNodeWithText("地址无效").assertIsDisplayed()
        compose.onNodeWithText("保存配置").assertIsDisplayed().assertIsNotEnabled()
        compose.runOnIdle { error.value = null }
        compose.onNodeWithText("保存配置").assertIsDisplayed().assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(1, saves) }
    }

    @Test fun previewAndFilteringNeverSelectAVoice() {
        val voices = listOf(
            VoiceInfo("first", "晓晓", languages = VoiceLanguages.fromTags(listOf("zh-CN"))),
            VoiceInfo("second", "Aria", languages = VoiceLanguages.fromTags(listOf("en-US"))),
        )
        var selected: String? = null
        val playing = mutableStateOf<String?>(null)
        compose.setContent {
            TalkifyTheme(darkTheme = true, dynamicColor = false) {
                CatalogVoicePicker(
                    title = "旁白音色", voices = voices, selectedId = "first",
                    playingId = playing.value,
                    onPreview = { playing.value = if (playing.value == it.voiceId) null else it.voiceId },
                    onSelect = { selected = it.voiceId }, onDismiss = {},
                )
            }
        }
        compose.onNodeWithContentDescription("试听 · Aria").performClick()
        compose.runOnIdle { assertNull(selected); assertEquals("second", playing.value) }
        compose.onNodeWithText("中文").performClick()
        compose.onNodeWithText("Aria").assertDoesNotExist()
        compose.onNodeWithText("停止试听 · Aria").performClick()
        compose.runOnIdle { assertNull(playing.value); assertNull(selected) }
        compose.onNodeWithText("全部语言").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("missing")
        compose.onNodeWithText("没有匹配的音色").assertIsDisplayed()
        compose.onNodeWithText("清除筛选").performClick()
        compose.onNodeWithText("晓晓").assertIsSelected()
        compose.onNode(hasSetTextAction()).performTextInput("Aria")
        compose.onNodeWithContentDescription("清空搜索").performClick()
        compose.onNodeWithText("晓晓").assertIsSelected()
        compose.onNodeWithText("Aria").performClick()
        compose.runOnIdle { assertEquals("second", selected) }
    }
}
