package com.github.lonepheasantwarrior.talkify.service.delivery

import com.github.lonepheasantwarrior.talkify.service.delivery.SynthesisDeliveryBridge.Event
import com.github.lonepheasantwarrior.talkify.service.delivery.SynthesisDeliveryBridge.FailureKind
import java.util.concurrent.FutureTask
import kotlin.concurrent.thread
import org.junit.Assert.*
import org.junit.Test

class SynthesisDeliveryBridgeTest {
    @Test(timeout = 3000)
    fun smallBudgetSplitsWithoutLosingBytes() {
        val bridge = SynthesisDeliveryBridge(maxQueuedBytes = 2, maxQueuedEvents = 1)
        val bytes = byteArrayOf(1, 2, 3, 4, 5)
        val writer = FutureTask { bridge.publishAudio(bytes, 24000, 2, 1) }
        thread(isDaemon = true) { writer.run() }
        try {
            val received = List(3) { (bridge.take(500) as Event.Audio).data.toList() }.flatten()
            assertEquals(bytes.toList(), received)
            assertTrue(writer.get())
        } finally {
            bridge.cancel()
        }
    }

    @Test(timeout = 3000)
    fun terminalClosesAdmissionEvenWhenAudioQueueIsFull() {
        val bridge = SynthesisDeliveryBridge(maxQueuedEvents = 1)
        bridge.publishAudio(ByteArray(2), 24000, 2, 1)
        val writer = FutureTask { bridge.publishAudio(ByteArray(2), 24000, 2, 1) }
        thread(isDaemon = true) { writer.run() }
        try {
            bridge.publishFailed(FailureKind.TIMEOUT)
            bridge.publishCompleted()
            assertFalse(writer.get())
            assertTrue(bridge.take(0) is Event.Audio)
            assertEquals(Event.Failed(FailureKind.TIMEOUT, null), bridge.take(0))
            assertFalse(bridge.publishAudio(ByteArray(2), 24000, 2, 1))
            assertNull(bridge.take(0))
        } finally {
            bridge.cancel()
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun impossibleBudgetFailsImmediately() {
        SynthesisDeliveryBridge(maxQueuedBytes = 0)
    }
}
