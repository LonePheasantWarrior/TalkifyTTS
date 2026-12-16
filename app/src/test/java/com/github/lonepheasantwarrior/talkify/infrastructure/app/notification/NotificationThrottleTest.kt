package com.github.lonepheasantwarrior.talkify.infrastructure.app.notification

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationThrottleTest {

    @Test
    fun firstCallAllowedThenSuppressedWithinWindow() {
        var now = 1_000L
        val throttle = NotificationThrottle(windowMs = 60_000L) { now }

        assertTrue(throttle.tryAcquire("synthesis_error"))
        now += 59_999L
        assertFalse(throttle.tryAcquire("synthesis_error"))
    }

    @Test
    fun windowReopensExactlyAtBoundary() {
        var now = 1_000L
        val throttle = NotificationThrottle(windowMs = 60_000L) { now }

        assertTrue(throttle.tryAcquire("synthesis_error"))
        now += 60_000L
        assertTrue(throttle.tryAcquire("synthesis_error"))
    }

    @Test
    fun differentKeysAreIndependent() {
        var now = 1_000L
        val throttle = NotificationThrottle(windowMs = 60_000L) { now }

        assertTrue(throttle.tryAcquire("synthesis_error"))
        assertTrue(throttle.tryAcquire("provider_unavailable"))
        now += 1_000L
        assertFalse(throttle.tryAcquire("synthesis_error"))
        assertFalse(throttle.tryAcquire("provider_unavailable"))
    }
}
