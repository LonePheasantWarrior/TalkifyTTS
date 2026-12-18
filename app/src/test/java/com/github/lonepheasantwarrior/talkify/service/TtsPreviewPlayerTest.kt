package com.github.lonepheasantwarrior.talkify.service

import com.github.lonepheasantwarrior.talkify.domain.model.BaseProviderConfig
import com.github.lonepheasantwarrior.talkify.service.provider.SynthesisParams
import com.github.lonepheasantwarrior.talkify.service.provider.TtsSynthesisListener
import com.github.lonepheasantwarrior.talkify.testutil.FakeTtsProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class TtsPreviewPlayerTest {

    private class FakeConfig(override val voiceId: String = "voice") : BaseProviderConfig(voiceId)

    @Test
    fun `synchronous synthesize failure tears down provider and surfaces error state`() {
        val provider = FakeTtsProvider { _, _, _ ->
            throw IllegalStateException("boom")
        }
        val player = TtsPreviewPlayer("fake", providerFactory = { provider })
        val state = AtomicInteger(TtsPreviewPlayer.STATE_IDLE)
        val error = AtomicReference<String?>(null)
        val latch = CountDownLatch(1)
        player.setStateListener { nextState, message ->
            if (nextState == TtsPreviewPlayer.STATE_ERROR) {
                state.set(nextState)
                error.set(message)
                latch.countDown()
            }
        }

        player.speak("你好", FakeConfig(), SynthesisParams())

        assertTrue("preview should reach error state", latch.await(2, TimeUnit.SECONDS))
        assertEquals(TtsPreviewPlayer.STATE_ERROR, state.get())
        assertNotNull(error.get())
        // 同步抛错路径也必须走完整收尾：provider 被停止（而非滞留到下次 speak）
        assertTrue(provider.stopped)
        player.release()
        assertTrue(provider.released)
    }

    @Test
    fun `completion without audio reports error instead of success`() {
        val provider = FakeTtsProvider { _, _, listener ->
            listener.onSynthesisCompleted()
        }
        val player = TtsPreviewPlayer("fake", providerFactory = { provider })
        val latch = CountDownLatch(1)
        val error = AtomicReference<String?>(null)
        player.setStateListener { nextState, message ->
            if (nextState == TtsPreviewPlayer.STATE_ERROR) {
                error.set(message)
                latch.countDown()
            }
        }

        player.speak("你好", FakeConfig(), SynthesisParams())

        assertTrue("empty audio should surface error", latch.await(2, TimeUnit.SECONDS))
        assertTrue(error.get()?.contains("未返回音频数据") == true)
        player.release()
    }

    @Test
    fun `completion without audio for punctuation only text is not an error`() {
        val provider = FakeTtsProvider { _, _, listener ->
            listener.onSynthesisCompleted()
        }
        val player = TtsPreviewPlayer("fake", providerFactory = { provider })
        val states = CopyOnWriteArrayList<Int>()
        val returnedToIdle = CountDownLatch(1)
        val sawPlaying = java.util.concurrent.atomic.AtomicBoolean(false)
        player.setStateListener { nextState, _ ->
            states += nextState
            if (nextState == TtsPreviewPlayer.STATE_PLAYING) sawPlaying.set(true)
            if (sawPlaying.get() && nextState == TtsPreviewPlayer.STATE_IDLE) returnedToIdle.countDown()
        }

        player.speak("...", FakeConfig(), SynthesisParams())

        assertTrue("preview should return to idle", returnedToIdle.await(2, TimeUnit.SECONDS))
        assertFalse("punctuation-only completion must not surface error", states.contains(TtsPreviewPlayer.STATE_ERROR))
        player.release()
    }

    @Test
    fun `preview voice selection is passed as request level override`() {
        val provider = FakeTtsProvider { _, _, listener ->
            listener.onSynthesisCompleted()
        }
        val player = TtsPreviewPlayer("fake", providerFactory = { provider })
        val returnedToIdle = CountDownLatch(1)
        val sawPlaying = java.util.concurrent.atomic.AtomicBoolean(false)
        player.setStateListener { state, _ ->
            if (state == TtsPreviewPlayer.STATE_PLAYING) sawPlaying.set(true)
            if (sawPlaying.get() && state == TtsPreviewPlayer.STATE_IDLE) returnedToIdle.countDown()
        }

        player.speak("...", FakeConfig(), SynthesisParams(voiceOverride = "preview-voice"))

        assertTrue("preview should finish", returnedToIdle.await(2, TimeUnit.SECONDS))
        assertEquals("preview-voice", provider.calls.single().voiceOverride)
        player.release()
    }
}
