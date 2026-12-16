package com.github.lonepheasantwarrior.talkify.service.immersive

import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ProfileId
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ReadingProfile
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.VoiceRef
import com.github.lonepheasantwarrior.talkify.domain.immersive.ImmersiveReadingParser
import com.github.lonepheasantwarrior.talkify.testutil.FakeTtsProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.concurrent.Executors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ImmersiveReadingPreviewPlayerTest {
    private val profile = ReadingProfile(
        id = ProfileId("p"), name = "方案", providerId = "xiaomi",
        narratorVoice = VoiceRef("narrator"), defaultRoleVoice = VoiceRef("default"),
    )

    @Test
    fun replacementStopsOldProducerAndOnlyNewFailureReachesUi() {
        Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { control ->
            runBlocking(control) {
                val started = CompletableDeferred<Unit>()
                val first = FakeTtsProvider { _, _, _ -> started.complete(Unit) }
                val second = FakeTtsProvider { _, _, listener -> listener.onError("failed") }
                val providers = ArrayDeque(listOf(first, second))
                val player = ImmersiveReadingPreviewPlayer(control) { providers.removeFirst() }
                val states = mutableListOf<Int>()
                player.setStateListener { state, _ -> states.add(state) }
                try {
                    withTimeout(5000) {
                        player.speak(profile, FakeTtsProvider.FakeConfig(), ImmersiveReadingParser.parse("第一段", profile).plan)
                        started.await()
                        player.speak(profile, FakeTtsProvider.FakeConfig(), ImmersiveReadingParser.parse("第二段", profile).plan)
                        while (!first.released || !second.released || player.getState() != ImmersiveReadingPreviewPlayer.STATE_ERROR) {
                            delay(5)
                        }
                    }
                    assertTrue(first.stopped)
                    assertEquals(listOf(
                        ImmersiveReadingPreviewPlayer.STATE_PLAYING, ImmersiveReadingPreviewPlayer.STATE_IDLE,
                        ImmersiveReadingPreviewPlayer.STATE_PLAYING, ImmersiveReadingPreviewPlayer.STATE_ERROR,
                    ), states)
                } finally {
                    player.release()
                }
            }
        }
    }
}
