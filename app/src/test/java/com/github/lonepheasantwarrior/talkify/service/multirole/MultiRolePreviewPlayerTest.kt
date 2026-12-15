package com.github.lonepheasantwarrior.talkify.service.multirole

import com.github.lonepheasantwarrior.talkify.domain.model.multirole.ProfileId
import com.github.lonepheasantwarrior.talkify.domain.model.multirole.ReadingProfile
import com.github.lonepheasantwarrior.talkify.domain.model.multirole.VoiceRef
import com.github.lonepheasantwarrior.talkify.domain.multirole.MultiRoleParser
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

class MultiRolePreviewPlayerTest {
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
                val player = MultiRolePreviewPlayer(control) { providers.removeFirst() }
                val states = mutableListOf<Int>()
                player.setStateListener { state, _ -> states.add(state) }
                try {
                    withTimeout(5000) {
                        player.speak(profile, FakeTtsProvider.FakeConfig(), MultiRoleParser.parse("第一段", profile).plan)
                        started.await()
                        player.speak(profile, FakeTtsProvider.FakeConfig(), MultiRoleParser.parse("第二段", profile).plan)
                        while (!first.released || !second.released || player.getState() != MultiRolePreviewPlayer.STATE_ERROR) {
                            delay(5)
                        }
                    }
                    assertTrue(first.stopped)
                    assertEquals(listOf(
                        MultiRolePreviewPlayer.STATE_PLAYING, MultiRolePreviewPlayer.STATE_IDLE,
                        MultiRolePreviewPlayer.STATE_PLAYING, MultiRolePreviewPlayer.STATE_ERROR,
                    ), states)
                } finally {
                    player.release()
                }
            }
        }
    }
}
