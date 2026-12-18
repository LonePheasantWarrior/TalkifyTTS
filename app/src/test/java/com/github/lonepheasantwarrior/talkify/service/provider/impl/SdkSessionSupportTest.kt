package com.github.lonepheasantwarrior.talkify.service.provider.impl

import com.github.lonepheasantwarrior.talkify.service.provider.TtsSynthesisListener
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class SdkSessionSupportTest {
    private class RecordingListener(val afterStart: () -> Unit = {}) : TtsSynthesisListener {
        val events = mutableListOf<String>()
        val threads = mutableSetOf<Thread>()

        private fun record(event: String) {
            threads += Thread.currentThread()
            events += event
        }

        override fun onSynthesisStarted() {
            record("start")
            afterStart()
        }

        override fun onAudioAvailable(audioData: ByteArray, sampleRate: Int, audioFormat: Int, channelCount: Int) =
            record(audioData.first().toString())

        override fun onSynthesisCompleted() = record("done")
        override fun onError(error: String) = record(error)
    }

    @Test(timeout = 5000)
    fun sdkBuffersAreOwnedAndDrainedInOrderBeforeTerminal() = runBlocking {
        val listener = RecordingListener()
        val buffer = ByteArray(2)
        val mutex = Mutex()
        Executors.newSingleThreadExecutor { Thread(it, "pcm-delivery") }.asCoroutineDispatcher().use { dispatcher ->
            runSdkSynthesis(mutex, "ab", 1, listener, { true }, { !mutex.isLocked }, dispatcher) { part, sink ->
                repeat(20) { index ->
                    buffer[0] = (index + if (part == "a") 0 else 20).toByte()
                    sink.audio(buffer, 24000, 2, 1)
                    buffer[0] = -1
                }
                sink.start()
                SdkSessionResult.Completed
            }
        }
        assertEquals(listOf("start") + (0..39).map { it.toString() } + "done", listener.events)
        assertEquals("pcm-delivery", listener.threads.single().name)
    }

    @Test(timeout = 5000)
    fun cancellationWakesFullQueueWhilePlaybackIsStillBlocked() = runBlocking {
        val playing = CountDownLatch(1)
        val releasePlayer = CountDownLatch(1)
        val full = CountDownLatch(1)
        val producerExited = CountDownLatch(1)
        val listener = RecordingListener {
            playing.countDown()
            releasePlayer.await()
        }
        val job = SdkSynthesisJob(CoroutineScope(coroutineContext + Dispatchers.IO)) { queue ->
            runSdkSynthesis(Mutex(), "a", 1, listener, { true }, { true }, sink = queue) { _, sink ->
                sink.start()
                assertTrue(playing.await(1, TimeUnit.SECONDS))
                repeat(8) { sink.audio(byteArrayOf(1, 2), 24000, 2, 1) }
                full.countDown()
                sink.audio(byteArrayOf(3, 4), 24000, 2, 1)
                producerExited.countDown()
                SdkSessionResult.Completed
            }
        }
        try {
            assertTrue(full.await(2, TimeUnit.SECONDS))
            assertEquals(1L, producerExited.count)
            job.cancel()
            assertTrue(producerExited.await(1, TimeUnit.SECONDS))
        } finally {
            releasePlayer.countDown()
            job.cancel()
        }
    }

    @Test(timeout = 5000)
    fun stopFromStartSuppressesQueuedAudioAndTerminal() = runBlocking {
        val active = AtomicBoolean(true)
        val listener = RecordingListener { active.set(false) }
        runSdkSynthesis(Mutex(), "a", 1, listener, active::get, active::get) { _, sink ->
            repeat(32) { sink.audio(byteArrayOf(1, 2), 24000, 2, 1) }
            SdkSessionResult.Completed
        }
        assertEquals(listOf("start"), listener.events)
        assertTrue(!active.get())
    }
}
