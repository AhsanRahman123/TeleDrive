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

        // Guardian fix: publish banner posts on a live
        // channel (it used the deleted legacy channel).
        val publish = notifications.publishNotification(
            title = "Publishing",
            text = "1 of 2",
            subText = null,
            progressMax = 2,
            progress = 1,
            indeterminate = false
        )
        manager.notify(
            AppNotifications.NOTIFICATION_ID_PUBLISH, publish
        )
        Thread.sleep(500)
        val activePublish = manager.activeNotifications.first {
            it.id == AppNotifications.NOTIFICATION_ID_PUBLISH
        }
        assertEquals(
            AppNotifications.CHANNEL_TRANSFERS_LIVE,
            activePublish.notification.channelId
        )
        assertTrue(
            manager.getNotificationChannel(
                activePublish.notification.channelId
            ) != null
        )
        manager.cancel(AppNotifications.NOTIFICATION_ID_PUBLISH)

        // Shade screenshots: collapsed first (one status-bar
        // swipe = notifications, not quick settings), then
        // expanded by swiping the notification itself down.
        // Guardian: 10/11 were byte-identical expanded shots.
        val device = UiDevice.getInstance(instrumentation)
        val dir = File("/sdcard/Pictures/vc275-evidence")
        dir.mkdirs()
        val width = device.displayWidth
        // Notifications panel (collapsed form), not QS settings.
        instrumentation.uiAutomation.executeShellCommand(
            "cmd statusbar expand-notifications"
        ).close()
        Thread.sleep(1_200)
        // Shade opens with the notification expanded; tap its
        // chevron to collapse it for the collapsed proof, then
        // expand again. Guardian: 10/11 were identical.
        val expanded = File(dir, "11-notification-expanded.png")
        device.takeScreenshot(expanded)
        val titleObject = device.findObject(
            androidx.test.uiautomator.By.textContains("Uploading 41%")
        )
        assertTrue(
            "shade shows the transfer title",
            titleObject != null
        )
        val bounds = titleObject!!.visibleBounds
        device.click(width - 110, bounds.top - 90)
        Thread.sleep(800)
        val collapsed = File(dir, "10-notification-collapsed.png")
        device.takeScreenshot(collapsed)
        assertTrue(
            "collapsed form hides the actions",
            device.findObject(
                androidx.test.uiautomator.By.textContains("PAUSE ALL")
            ) == null
        )
        assertTrue(
            "collapsed and expanded shade shots must differ",
            !collapsed.readBytes().contentEquals(expanded.readBytes())
        )
        device.pressBack()
        manager.cancel(
            AppNotifications.NOTIFICATION_ID_TRANSFER_QUEUE
        )
    }
}
