package com.drdisagree.teledrive.presentation

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc275 guardian FIX-THEN-DELIVER guards. These lock the
 * production wiring the pure-logic tests cannot see: publish
 * must not post on the deleted legacy channel, the presence
 * resolver must be fed real state (never hardcoded false),
 * and the auto-pop collapse must live in its own effect so a
 * badge/left change cannot cancel the collapse delay.
 */
class Vc275GuardianSourceTest {

    private fun source(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.isFile) return candidate.readText()
            dir = dir.parentFile
        }
        error("source not found walking up from user.dir: $relative")
    }

    @Test
    fun publishNeverPostsOnDeletedLegacyChannel() {
        val publish = source(
            "android/src/main/java/com/drdisagree/teledrive/" +
                "core/publish/PublishOutboxWorker.kt"
        )
        assertFalse(
            "publish builder references deleted CHANNEL_TRANSFERS",
            Regex("""CHANNEL_TRANSFERS(?![_A-Z])""").containsMatchIn(publish)
        )
        val notifications = source(
            "android/src/main/java/com/drdisagree/teledrive/" +
                "core/common/AppNotifications.kt"
        )
        assertTrue(
            "publish notification built on the live channel",
            notifications.contains("fun publishNotification(")
        )
    }

    @Test
    fun presenceResolverFedRealStateNotHardcodedFalse() {
        val main = source(
            "android/src/main/java/com/drdisagree/teledrive/" +
                "presentation/MainActivity.kt"
        )
        assertFalse(main.contains("transferDoneFlash = false"))
        assertFalse(main.contains("userHidToDot = false"))
    }

    @Test
    fun autoPopCollapseInOwnEffectKeyedByGeneration() {
        val main = source(
            "android/src/main/java/com/drdisagree/teledrive/" +
                "presentation/MainActivity.kt"
        )
        assertTrue(
            "collapse delay lives in LaunchedEffect(popGeneration)",
            main.contains("LaunchedEffect(popGeneration)")
        )
    }

    @Test
    fun islandFileNameNeverLetterWraps() {
        val main = source(
            "android/src/main/java/com/drdisagree/teledrive/" +
                "presentation/MainActivity.kt"
        )
        assertTrue(
            "file name rendered via middle-ellipsis helper",
            main.contains("islandFileDisplayName(name)")
        )
    }
}
