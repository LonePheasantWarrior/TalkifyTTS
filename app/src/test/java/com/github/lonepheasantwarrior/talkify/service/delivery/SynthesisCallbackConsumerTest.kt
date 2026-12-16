package com.github.lonepheasantwarrior.talkify.service.delivery

import android.speech.tts.SynthesisCallback
import android.speech.tts.TextToSpeech
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SynthesisCallbackConsumerTest {
    // 模拟 FileSynthesisCallback：error 只记状态，错误路径 done 派发后仍未 finished。
    private open class FileCallback : SynthesisCallback {
        var started = false
        var finished = false
        var stopped = false
        var stopOnError = false
        var writes = 0
        val errors = mutableListOf<Int>()
        val events = mutableListOf<String>()

        override fun hasStarted() = started
        override fun hasFinished() = finished
        override fun getMaxBufferSize() = 4
        override fun start(sampleRateInHz: Int, audioFormat: Int, channelCount: Int): Int {
            started = true
            return TextToSpeech.SUCCESS
        }

        override fun audioAvailable(buffer: ByteArray, offset: Int, length: Int): Int {
            writes++
            stopped = true
            return TextToSpeech.SUCCESS
        }

        override fun error() = error(TextToSpeech.ERROR_SYNTHESIS)

        override fun error(errorCode: Int) {
            errors += errorCode
            if (stopOnError) stopped = true
        }

        override fun done(): Int {
            if (errors.isNotEmpty()) {
                events += "onError"
                return TextToSpeech.ERROR
            }
            finished = true
            events += "onDone"
            return TextToSpeech.SUCCESS
        }

        fun frameworkFallback() {
            if (hasStarted() && !hasFinished()) done()
        }
    }

    private val callback = FileCallback()
    private val consumer = SynthesisCallbackConsumer(callback) { callback.stopped }

    @Test
    fun failureBeforeStartDispatchesOriginalErrorExactlyOnce() {
        consumer.fail(TextToSpeech.ERROR_NETWORK_TIMEOUT)
        consumer.fail(TextToSpeech.ERROR_SYNTHESIS)
        assertNull(consumer.complete())
        callback.frameworkFallback()

        assertEquals(listOf(TextToSpeech.ERROR_NETWORK_TIMEOUT), callback.errors)
        assertEquals(listOf("onError"), callback.events)
    }

    @Test
    fun failureAfterStartLeavesDispatchToFramework() {
        callback.started = true
        consumer.fail(TextToSpeech.ERROR_SYNTHESIS)
        assertEquals(emptyList<String>(), callback.events)
        callback.frameworkFallback()

        assertEquals(listOf(TextToSpeech.ERROR_SYNTHESIS), callback.errors)
        assertEquals(listOf("onError"), callback.events)
    }

    @Test
    fun stopDuringPreparationSuppressesBothTerminalCalls() {
        callback.stopped = true
        consumer.fail(TextToSpeech.ERROR_SERVICE)
        assertNull(consumer.complete())
        assertEquals(emptyList<Int>(), callback.errors)
        assertEquals(emptyList<String>(), callback.events)
    }

    @Test
    fun stopWhoseOnStopCallbackArrivesLateDoesNotGetOverwrittenByError() {
        callback.started = true
        var checks = 0
        val racing = SynthesisCallbackConsumer(
            callback,
            stopSettleMs = 500,
            isStopped = { ++checks >= 3 },
        )
        racing.fail(TextToSpeech.ERROR_SYNTHESIS)

        assertEquals(emptyList<Int>(), callback.errors)
        assertEquals(emptyList<String>(), callback.events)
    }

    @Test
    fun realProviderErrorStillDispatchesAfterSettleWindow() {
        callback.started = true
        val settling = SynthesisCallbackConsumer(callback, stopSettleMs = 20, isStopped = { false })
        settling.fail(TextToSpeech.ERROR_SYNTHESIS)

        assertEquals(listOf(TextToSpeech.ERROR_SYNTHESIS), callback.errors)
        assertEquals(emptyList<String>(), callback.events)
    }

    @Test
    fun frameworkRejectedCallbackOwnsTerminalStatus() {
        val rejecting = object : FileCallback() {
            override fun start(sampleRateInHz: Int, audioFormat: Int, channelCount: Int): Int =
                TextToSpeech.ERROR
        }
        val bridge = SynthesisDeliveryBridge()
        bridge.publishAudio(ByteArray(8), 24000, android.media.AudioFormat.ENCODING_PCM_16BIT, 1)
        val result = SynthesisCallbackConsumer(rejecting).deliver(bridge, 1000)

        assertEquals(SynthesisCallbackConsumer.Status.FRAMEWORK_REJECTED, result.status)
        assertTrue(result.frameworkTerminalHandled)
        assertEquals(false, rejecting.started)
    }

    @Test
    fun rejectedAudioWriteMarksFrameworkTerminalStatusOwned() {
        val rejecting = object : FileCallback() {
            override fun audioAvailable(buffer: ByteArray, offset: Int, length: Int): Int =
                TextToSpeech.ERROR
        }
        rejecting.started = true
        val bridge = SynthesisDeliveryBridge()
        bridge.publishAudio(ByteArray(8), 24000, android.media.AudioFormat.ENCODING_PCM_16BIT, 1)
        val result = SynthesisCallbackConsumer(rejecting).deliver(bridge, 1000)

        assertEquals(SynthesisCallbackConsumer.Status.FRAMEWORK_REJECTED, result.status)
        assertTrue(result.frameworkTerminalHandled)
    }

    @Test
    fun insufficientBufferRejectedByEngineStillNeedsExplicitError() {
        val bridge = SynthesisDeliveryBridge()
        bridge.publishAudio(ByteArray(8), 24000, android.media.AudioFormat.ENCODING_PCM_FLOAT, 2)
        val result = consumer.deliver(bridge, 1000)
        assertEquals(SynthesisCallbackConsumer.Status.FRAMEWORK_REJECTED, result.status)
        assertFalse(result.frameworkTerminalHandled)
    }

    @Test
    fun stopWhileCheckingFrameworkStatePreventsError() {
        val stoppingCallback = object : FileCallback() {
            override fun hasFinished(): Boolean {
                stopped = true
                return false
            }
        }
        SynthesisCallbackConsumer(stoppingCallback) { stoppingCallback.stopped }
            .fail(TextToSpeech.ERROR_SERVICE)
        assertEquals(emptyList<Int>(), stoppingCallback.errors)
        assertEquals(emptyList<String>(), stoppingCallback.events)
    }

    @Test
    fun stopBetweenErrorAndDoneSuppressesDispatch() {
        callback.stopOnError = true
        consumer.fail(TextToSpeech.ERROR_SERVICE)
        assertEquals(listOf(TextToSpeech.ERROR_SERVICE), callback.errors)
        assertEquals(emptyList<String>(), callback.events)
    }

    @Test
    fun stopDuringSplitWritePreventsRemainingWrites() {
        val bridge = SynthesisDeliveryBridge()
        bridge.publishAudio(ByteArray(12), 24000, android.media.AudioFormat.ENCODING_PCM_16BIT, 1)
        bridge.publishCompleted()

        val result = consumer.deliver(bridge, 1000)
        assertEquals(SynthesisCallbackConsumer.Status.CANCELLED, result.status)
        assertEquals(1, callback.writes)
        assertEquals(4L, result.audioBytes)
    }

    @Test
    fun finishedCallbackIsNotReopened() {
        callback.finished = true
        consumer.fail(TextToSpeech.ERROR_SERVICE)
        assertEquals(emptyList<Int>(), callback.errors)
        assertEquals(emptyList<String>(), callback.events)
    }

    @Test
    fun successCannotBeReplacedByLateFailure() {
        callback.started = true
        assertEquals(TextToSpeech.SUCCESS, consumer.complete())
        consumer.fail(TextToSpeech.ERROR_SERVICE)
        callback.frameworkFallback()
        assertEquals(emptyList<Int>(), callback.errors)
        assertEquals(listOf("onDone"), callback.events)
    }

    @Test
    fun insufficientBufferDoesNotStartOrWrite() {
        val bridge = SynthesisDeliveryBridge()
        bridge.publishAudio(ByteArray(8), 24000, android.media.AudioFormat.ENCODING_PCM_FLOAT, 2)
        val result = consumer.deliver(bridge, 1000)
        assertEquals(SynthesisCallbackConsumer.Status.FRAMEWORK_REJECTED, result.status)
        assertEquals(false, callback.started)
        assertEquals(0, callback.writes)
    }

    @Test
    fun invalidFormatIsRejectedBeforeStart() {
        val bridge = SynthesisDeliveryBridge()
        bridge.publishAudio(ByteArray(4), 24000, -1, 1)
        assertEquals(SynthesisCallbackConsumer.Status.FORMAT_MISMATCH, consumer.deliver(bridge, 1000).status)
        assertEquals(false, callback.started)
    }

    @Test
    fun providerMessageCannotImpersonateTimeout() {
        val bridge = SynthesisDeliveryBridge()
        bridge.publishFailed(SynthesisDeliveryBridge.FailureKind.PROVIDER_ERROR, "immersive_timeout")
        assertEquals(SynthesisCallbackConsumer.Status.ERROR, consumer.deliver(bridge, 1000).status)
    }

    @Test
    fun producerTimeoutAndConsumerTimeoutHaveTheSameStatus() {
        val bridge = SynthesisDeliveryBridge()
        bridge.publishFailed(SynthesisDeliveryBridge.FailureKind.TIMEOUT)
        assertEquals(SynthesisCallbackConsumer.Status.TIMEOUT, consumer.deliver(bridge, 1000).status)
        assertEquals(SynthesisCallbackConsumer.Status.TIMEOUT, consumer.deliver(SynthesisDeliveryBridge(), 0).status)
    }
}
