package com.github.lonepheasantwarrior.talkify.service.provider.impl

import com.alibaba.idst.nui.INativeStreamInputTtsCallback
import com.alibaba.idst.nui.NativeNui
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class NuiStreamTtsEngineTest {

    private class FakeNativeNui : NativeNui() {
        @Volatile
        var startResult: Int = 0
        @Volatile
        var sendResult: Int = 0
        @Volatile
        var stopResult: Int = 0

        @Volatile
        var startCallback: INativeStreamInputTtsCallback? = null
        val sentTexts = CopyOnWriteArrayList<String>()
        val cancelCount = AtomicInteger()
        val keepConnectionCancelCount = AtomicInteger()
        val releaseCount = AtomicInteger()
        val releaseLatch = CountDownLatch(1)

        override fun startStreamInputTts(
            callback: INativeStreamInputTtsCallback?,
            ticket: String?,
            parameters: String?,
            sessionId: String?,
            logLevel: Int,
            saveLog: Boolean,
        ): Int {
            startCallback = callback
            return startResult
        }

        override fun sendStreamInputTts(text: String?): Int {
            sentTexts += text.orEmpty()
            return sendResult
        }

        override fun asyncStopStreamInputTts(): Int = stopResult

        override fun cancelStreamInputTts(): Int {
            cancelCount.incrementAndGet()
            return 0
        }

        override fun cancelStreamInputTtsKeepConnection(): Int {
            keepConnectionCancelCount.incrementAndGet()
            return 0
        }

        override fun release(): Int {
            releaseCount.incrementAndGet()
            releaseLatch.countDown()
            return 0
        }
    }

    private class RecordingCallbacks : AliyunStreamCallbacks {
        val events = CopyOnWriteArrayList<AliyunStreamEvent>()
        val audio = CopyOnWriteArrayList<ByteArray>()

        override fun onEvent(
            event: AliyunStreamEvent,
            retCode: Int,
            errorMessage: String?,
            timestamp: String?,
            allResponse: String?,
        ) {
            events += event
        }

        override fun onAudio(data: ByteArray) {
            audio += data
        }
    }

    private fun engineFor(fake: FakeNativeNui): NuiStreamTtsEngine =
        NuiStreamTtsEngine(createNative = { fake }, logLevel = 4)

    @Test
    fun `start send stop route to active token and stale token is rejected`() {
        val fake = FakeNativeNui()
        val engine = engineFor(fake)
        val callbacks = RecordingCallbacks()

        assertEquals(0, engine.start(1L, "{}", "{}", "s1", callbacks))
        assertEquals(0, engine.send(1L, "hello"))
        assertEquals(144500, engine.send(2L, "stale"))
        assertEquals(144500, engine.asyncStop(2L))
        assertEquals(0, engine.asyncStop(1L))
        assertEquals(listOf("hello"), fake.sentTexts.toList())

        engine.release()
        assertTrue(fake.releaseLatch.await(2, TimeUnit.SECONDS))
        // 未收到终态事件的活动任务在释放时兜底 cancel 一次
        assertEquals(1, fake.cancelCount.get())
        assertEquals(1, fake.releaseCount.get())
    }

    @Test
    fun `terminal callback marks token so release does not cancel again`() {
        val fake = FakeNativeNui()
        val engine = engineFor(fake)
        val callbacks = RecordingCallbacks()

        assertEquals(0, engine.start(1L, "{}", "{}", "s1", callbacks))
        fake.startCallback!!.onStreamInputTtsEventCallback(
            INativeStreamInputTtsCallback.StreamInputTtsEvent.STREAM_INPUT_TTS_EVENT_SYNTHESIS_COMPLETE,
            "task-1",
            "s1",
            0,
            null,
            null,
            null,
        )
        assertEquals(listOf(AliyunStreamEvent.SYNTHESIS_COMPLETE), callbacks.events.toList())

        engine.release()
        assertTrue(fake.releaseLatch.await(2, TimeUnit.SECONDS))
        // 终态后 SDK 已自行结束连接，不再重复 cancel
        assertEquals(0, fake.cancelCount.get())
        assertEquals(1, fake.releaseCount.get())
    }

    @Test
    fun `start failure cleans up native task and allows next token to start`() {
        val fake = FakeNativeNui()
        val engine = engineFor(fake)
        val callbacks = RecordingCallbacks()

        fake.startResult = 144502
        assertEquals(144502, engine.start(1L, "{}", "{}", "s1", callbacks))
        assertEquals(1, fake.cancelCount.get())

        fake.startResult = 0
        assertEquals(0, engine.start(2L, "{}", "{}", "s2", callbacks))
        assertEquals(0, engine.send(2L, "hello"))
        assertEquals(0, engine.asyncStop(2L))

        // 旧任务 token 不会清掉新任务活动状态
        engine.release()
        assertTrue(fake.releaseLatch.await(2, TimeUnit.SECONDS))
        assertEquals(1, fake.releaseCount.get())
        assertEquals(2, fake.cancelCount.get()) // 首次失败清理 + release 兜底
    }

    @Test
    fun `stale terminal callback from old token does not poison new task`() {
        val fake = FakeNativeNui()
        val engine = engineFor(fake)
        val callbacks = RecordingCallbacks()

        assertEquals(0, engine.start(1L, "{}", "{}", "s1", callbacks))
        val oldCallback = fake.startCallback!!
        assertEquals(0, engine.start(2L, "{}", "{}", "s2", callbacks))

        oldCallback.onStreamInputTtsEventCallback(
            INativeStreamInputTtsCallback.StreamInputTtsEvent.STREAM_INPUT_TTS_EVENT_TASK_FAILED,
            "task-1",
            "s1",
            240080,
            "late failure",
            null,
            null,
        )
        // NativeNui 通过当前回调转交旧 sessionId，不能只依赖回调闭包捕获的 token。
        fake.startCallback!!.onStreamInputTtsEventCallback(
            INativeStreamInputTtsCallback.StreamInputTtsEvent.STREAM_INPUT_TTS_EVENT_TASK_FAILED,
            "task-1", "s1", 240080, "old session", null, null,
        )
        assertTrue(callbacks.events.isEmpty())
        // 新任务仍可继续发送
        assertEquals(0, engine.send(2L, "still alive"))
        assertEquals(listOf("still alive"), fake.sentTexts.toList())

        engine.release()
        assertTrue(fake.releaseLatch.await(2, TimeUnit.SECONDS))
        assertEquals(1, fake.cancelCount.get())
        assertEquals(1, fake.releaseCount.get())
    }

    @Test
    fun `closed engine rejects requests after release`() {
        val fake = FakeNativeNui()
        val engine = engineFor(fake)
        // 先起一个任务让 native 实例被创建
        assertEquals(0, engine.start(1L, "{}", "{}", "s1", RecordingCallbacks()))
        engine.release()
        assertTrue(fake.releaseLatch.await(2, TimeUnit.SECONDS))

        assertEquals(999999, engine.start(2L, "{}", "{}", "s2", RecordingCallbacks()))
        assertEquals(144500, engine.send(2L, "x"))
        // release 二次调用幂等
        engine.release()
        assertEquals(1, fake.releaseCount.get())
        assertEquals(1, fake.cancelCount.get())
    }
}
