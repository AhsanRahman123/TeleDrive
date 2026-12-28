package com.drdisagree.teledrive.core.transfer

import android.app.Notification
import android.app.NotificationManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.drdisagree.teledrive.core.common.AppNotifications
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * vc275 Notes 4+11+12: the live transfer notification posts on
 * the IMPORTANCE_DEFAULT silent channel (not the old LOW one
 * that buried it), title carries percent/speed/ETA once, and
 * Pause all / Cancel all actions exist. Shade screenshots are
 * saved for the gate visual matrix.
 */
@RunWith(AndroidJUnit4::class)
class NotificationVc275UiTest {

    @Test
    fun liveNotificationChannelActionsAndTitle() {
        val instrumentation =
            InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        instrumentation.uiAutomation.executeShellCommand(
            "pm grant ${context.packageName} " +
                "android.permission.POST_NOTIFICATIONS"
        ).close()
        Thread.sleep(300)
        val notifications = AppNotifications(context)
        notifications.createChannels()
        val manager = context.getSystemService(
            NotificationManager::class.java
        )
        val channel = manager.getNotificationChannel(
            AppNotifications.CHANNEL_TRANSFERS_LIVE
        )
        assertEquals(
            NotificationManager.IMPORTANCE_DEFAULT,
            channel.importance
        )
        assertEquals(null, channel.sound)
        val content = transferNotificationContent(
            uploading = true,
            downloading = false,
            currentName =
                "a-very-long-recording-file-name-2026-12-28.mp4",
            doneBytes = 193L * 1024 * 1024,
            totalBytes = 460L * 1024 * 1024,
            speedBytesPerSecond = 8_800_000,
            runningCount = 2,
            queuedCount = 1,
            doneCount = 1,
            totalCount = 4,
            etaSeconds = 32
        )
        val notification = notifications.transferProgressNotification(
            title = content.title,
            text = content.text,
            bigText = content.bigText,
            subText = content.subText,
            percent = content.percent,
            resumeAction = false
        )
        manager.notify(
            AppNotifications.NOTIFICATION_ID_TRANSFER_QUEUE,
            notification
        )
        Thread.sleep(500)
        val active = manager.activeNotifications.first {
            it.id == AppNotifications.NOTIFICATION_ID_TRANSFER_QUEUE
        }
        val extras = active.notification.extras
        assertEquals(
            content.title,
            extras.getString(Notification.EXTRA_TITLE)
        )
        assertTrue(content.title.contains("41%"))
        assertTrue(content.title.contains("/s"))
        assertTrue(content.title.contains("left"))
        val actionTitles = active.notification.actions
            .map { it.title.toString() }
        assertEquals(listOf("Pause all", "Cancel all"), actionTitles)

        // Shade screenshots: collapsed, then expanded.
        val device = UiDevice.getInstance(instrumentation)
        val dir = File("/sdcard/Pictures/vc275-evidence")
        dir.mkdirs()
        device.openNotification()
        Thread.sleep(1_200)
        device.takeScreenshot(File(dir, "10-notification-collapsed.png"))
        val width = device.displayWidth
        device.swipe(width / 2, 300, width / 2, 700, 20)
        Thread.sleep(800)
        device.takeScreenshot(File(dir, "11-notification-expanded.png"))
        device.pressBack()
        manager.cancel(
            AppNotifications.NOTIFICATION_ID_TRANSFER_QUEUE
        )
    }
}
