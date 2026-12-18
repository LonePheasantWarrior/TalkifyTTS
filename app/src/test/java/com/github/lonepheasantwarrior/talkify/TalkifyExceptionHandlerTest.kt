package com.github.lonepheasantwarrior.talkify

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test

/**
 * [TalkifyExceptionHandler] 全局未捕获异常处理器单测（纯 JVM）
 *
 * 覆盖安装幂等、崩溃处理后向默认处理器交还恰一次、真实未捕获线程链路。
 * 处理器为进程级全局状态，每个用例前后必须复位/恢复，避免用例间污染。
 */
class TalkifyExceptionHandlerTest {

    /** 记录型假处理器：替代系统默认处理器，观察到达的异常与线程 */
    private class RecordingUncaughtHandler : Thread.UncaughtExceptionHandler {
        val errors = mutableListOf<Throwable>()
        val threads = mutableListOf<Thread>()

        override fun uncaughtException(thread: Thread, throwable: Throwable) {
            threads += thread
            errors += throwable
        }
    }

    private lateinit var fakeDefaultHandler: RecordingUncaughtHandler
    private var originalDefaultHandler: Thread.UncaughtExceptionHandler? = null

    @Before
    fun setUp() {
        originalDefaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        fakeDefaultHandler = RecordingUncaughtHandler()
        Thread.setDefaultUncaughtExceptionHandler(fakeDefaultHandler)
        TalkifyExceptionHandler.resetForTest()
    }

    @After
    fun tearDown() {
        TalkifyExceptionHandler.resetForTest()
        Thread.setDefaultUncaughtExceptionHandler(originalDefaultHandler)
    }

    @Test
    fun `initialize is idempotent and does not chain itself`() {
        TalkifyExceptionHandler.initialize()
        TalkifyExceptionHandler.initialize()

        assertEquals(TalkifyExceptionHandler, Thread.getDefaultUncaughtExceptionHandler())

        TalkifyExceptionHandler.uncaughtException(Thread.currentThread(), RuntimeException("boom"))
        assertEquals(1, fakeDefaultHandler.errors.size)
        assertEquals("boom", fakeDefaultHandler.errors[0].message)
    }

    @Test
    fun `uncaughtException delegates to previous handler exactly once`() {
        TalkifyExceptionHandler.initialize()
        val crashThread = Thread.currentThread()
        TalkifyExceptionHandler.uncaughtException(crashThread, IllegalStateException("crash"))

        assertEquals(1, fakeDefaultHandler.errors.size)
        assertSame(crashThread, fakeDefaultHandler.threads.single())
    }

    @Test
    fun `real uncaught thread still reaches previous handler`() {
        TalkifyExceptionHandler.initialize()
        val crashing = Thread({ throw IllegalStateException("real-uncaught") }, "crash-verify")
        crashing.start()
        crashing.join(2_000)

        assertEquals(1, fakeDefaultHandler.errors.size)
        assertEquals("real-uncaught", fakeDefaultHandler.errors.single().message)
    }
}
