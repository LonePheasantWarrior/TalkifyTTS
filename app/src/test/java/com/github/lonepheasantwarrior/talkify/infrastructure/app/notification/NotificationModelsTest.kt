package com.github.lonepheasantwarrior.talkify.infrastructure.app.notification

import android.app.NotificationManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationModelsTest {

    @Test
    fun channelIdsAreUniqueAndDoNotOverlapLegacy() {
        val ids = TalkifyNotificationChannel.entries.map { it.channelId }
        assertEquals(ids.size, ids.toSet().size)
        TalkifyNotificationChannel.LEGACY_CHANNEL_IDS.forEach { legacy ->
            assertFalse("Legacy channel id reused: $legacy", ids.contains(legacy))
        }
    }

    @Test
    fun notificationIdsAreUniqueAndDoNotOverlapLegacy() {
        val ids = listOf(
            NotificationIds.PLAYBACK,
            NotificationIds.DOWNLOAD_PROGRESS,
            NotificationIds.ALERT_RUNTIME,
            NotificationIds.ALERT_CRASH,
            NotificationIds.DOWNLOAD_RESULT,
        )
        assertEquals(ids.size, ids.toSet().size)
        NotificationIds.LEGACY_IDS.forEach { legacy ->
            assertFalse("Legacy notification id reused: $legacy", ids.contains(legacy))
        }
    }

    @Test
    fun playbackChannelIsSilentAndAlertsChannelIsAudible() {
        assertTrue(TalkifyNotificationChannel.PLAYBACK.silent)
        assertTrue(TalkifyNotificationChannel.DOWNLOADS.silent)
        assertFalse(TalkifyNotificationChannel.ALERTS.silent)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, TalkifyNotificationChannel.ALERTS.importance)
    }
}
