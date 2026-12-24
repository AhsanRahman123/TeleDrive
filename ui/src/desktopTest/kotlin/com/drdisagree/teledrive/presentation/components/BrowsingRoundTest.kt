package com.drdisagree.teledrive.presentation.components

import com.drdisagree.teledrive.core.files.FileKind
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.presentation.common.textLineHeightSp
import com.drdisagree.teledrive.presentation.gallery.GalleryMediaType
import com.drdisagree.teledrive.presentation.gallery.GalleryTab
import com.drdisagree.teledrive.presentation.gallery.galleryQueueCategories
import com.drdisagree.teledrive.presentation.preview.enforceQueueScope
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private fun file(
    id: String,
    name: String = "$id.mp4",
    mime: String = "video/mp4",
    category: FileCategory = FileCategory.VIDEO,
    localPath: String? = null,
    chatId: Long? = -1001234567890,
    messageId: Long? = id.hashCode().toLong().let { if (it == 0L) 1 else it },
    durationMs: Long? = 42_000
) = DriveFile(
    id = id, folderId = null, name = name, sizeBytes = 10, mimeType = mime,
    category = category, localPath = localPath, contentHash = null,
    chatId = chatId, messageId = messageId, remoteFileId = "r",
    remoteUniqueId = "u", backupState = BackupState.BACKED_UP,
    isHidden = false, isArchived = false, isFavorite = false,
    isEncrypted = false, width = null, height = null, durationMs = durationMs,
    trashedAt = null, createdAt = 0, modifiedAt = 0, addedAt = 0
)

class SelectionSharePlanTest {
    @Test fun mixedSelectionNeverRefused() {
        val local = file("a", localPath = "/tmp/a.mp4")
        val remote = file("b")
        val orphan = file("c", chatId = null, messageId = null)
        val plan = planSelectionShare(listOf(local, remote, orphan, remote))
        assertEquals(listOf("/tmp/a.mp4"), plan.localPaths)
        assertEquals(1, plan.links.size)
        assertEquals(listOf("c.mp4"), plan.leftOutNames)
        assertTrue(plan.message()!!.contains("left out"))
    }

    @Test fun copyLinksSingleRegressionAndDedupe() {
        val one = planCopyLinks(listOf(file("a")))
        assertEquals("Link copied", one.message())
        val many = planCopyLinks(listOf(file("a"), file("a"), file("b")))
        assertEquals(2, many.links.size)
        assertEquals("Copied 2 links", many.message())
    }
}

class QueueScopeTest {
    @Test fun kindScopeEnforcedAtSwitch() {
        val video = file("v")
        val photo = file("p", "p.jpg", "image/jpeg", FileCategory.IMAGE)
        val audio = file("a", "a.mp3", "audio/mpeg", FileCategory.AUDIO)
        val scoped = enforceQueueScope(
            listOf(video, photo, audio), targetId = "v",
            kind = FileKind.VIDEO, categories = emptyList()
        )
        assertEquals(listOf("v"), scoped.map { it.id })
    }

    @Test fun categoryScopeKeepsTarget() {
        val video = file("v")
        val photo = file("p", "p.jpg", "image/jpeg", FileCategory.IMAGE)
        val scoped = enforceQueueScope(
            listOf(video, photo), targetId = "p",
            kind = null, categories = listOf(FileCategory.VIDEO)
        )
        assertEquals(setOf("v", "p"), scoped.map { it.id }.toSet())
    }

    @Test fun albumQueueExcludesAudioSectionsStaySingle() {
        // vc263 (Pranto 2026-12-24): Albums is photos/videos viewing only;
        // audio lives in the Audio section, never in an album queue.
        assertTrue(
            !galleryQueueCategories(GalleryTab.ALBUMS, GalleryMediaType.ALL, true)
                .contains(FileCategory.AUDIO)
        )
        assertEquals(
            listOf(FileCategory.IMAGE),
            galleryQueueCategories(GalleryTab.PHOTOS, GalleryMediaType.ALL, false)
        )
    }
}

class ThumbnailPillSpecTest {
    @Test fun realThumbNumberKindDuration() {
        val spec = thumbnailPillSpec(4, file("v"), tileDp = 160f, realThumbnail = true)
        assertEquals("4 Video · 0:42", spec.text)
    }

    @Test fun placeholderNumberOnlyAndDurationDropsSmall() {
        assertEquals(
            "4",
            thumbnailPillSpec(4, file("v"), tileDp = 160f, realThumbnail = false).text
        )
        assertEquals(
            "4 Video",
            thumbnailPillSpec(4, file("v"), tileDp = 56f, realThumbnail = true).text
        )
        assertTrue(
            thumbnailPillSpec(4, file("v"), 56f, true).fontSizeSp <
                thumbnailPillSpec(4, file("v"), 180f, true).fontSizeSp
        )
    }
}

class JumpAndTextTest {
    @Test fun jumpWalksPagesToTrueEnd() = runBlocking {
        var count = 50
        var ended = false
        val landed = mutableListOf<Int>()
        val result = jumpToTrueEnd(
            totalItemCount = { count },
            endOfPaginationReached = { ended },
            scrollToItem = { landed += it },
            waitForPage = {
                if (count < 150) count += 50 else ended = true
            }
        )
        assertEquals(149, result)
        assertEquals(149, landed.last())
    }

    @Test fun jumpEmptyAndStalled() = runBlocking {
        assertEquals(-1, jumpToTrueEnd({ 0 }, { true }, {}, {}))
        var waits = 0
        val result = jumpToTrueEnd(
            totalItemCount = { 10 },
            endOfPaginationReached = { false },
            scrollToItem = {},
            waitForPage = { waits++ }
        )
        assertEquals(9, result)
        assertTrue(waits >= 1)
    }

    @Test fun lineHeightRatioConstantAcrossZoom() {
        for (scale in listOf(0.8f, 1f, 1.32f, 2f)) {
            val line = textLineHeightSp(16f, 24f, scale)
            assertEquals(1.5f, line / (16f * scale), 0.001f)
        }
        assertEquals(24f, textLineHeightSp(16f, null, 1f), 0.001f)
    }

    @Test fun androidEdgeCurveFasterThanDesktop() {
        val android = edgeScrollAmount(
            y = 750f, viewportHeight = 800, maxScrollPx = 54f, exponent = 3.5f
        )
        val desktop = edgeScrollAmount(
            y = 750f, viewportHeight = 800, maxScrollPx = 30f
        )
        assertTrue(android > desktop)
        assertTrue(android > 0f)
    }
}
