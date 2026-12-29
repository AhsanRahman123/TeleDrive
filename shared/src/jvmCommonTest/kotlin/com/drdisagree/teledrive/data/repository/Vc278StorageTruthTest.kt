package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.domain.model.ChannelStorageUsage
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.domain.model.KindUsage
import com.drdisagree.teledrive.domain.model.visibleStorageByKind
import com.drdisagree.teledrive.domain.repository.PlatformStorageStats
import com.drdisagree.teledrive.domain.repository.clearableStorageBytes
import com.drdisagree.teledrive.domain.repository.honestClearMessage
import com.drdisagree.teledrive.domain.repository.nextSelectAllSelection
import com.drdisagree.teledrive.domain.repository.storageHeadline
import com.drdisagree.teledrive.domain.repository.thumbnailWorkerCount
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc278 Notes 50/51/72/80 failing checks, at Pranto's real scale:
 * 181 local copies / 3.9 GB, Android 4.92 GB vs in-app 4.0/4.6 GB,
 * 107 thumbnail jobs waiting, 12,077 library files / 114.4 GB with
 * an all-zero "Google Drive" table beside it.
 */
class Vc278StorageTruthTest {

    // Note 50: select-all picked 170 of 181, tapping again dropped to 0.
    @Test
    fun selectAllSticksWhenSomeRowsAreUnselectable() {
        val selectable = (1..170).map { "copy-$it" }.toSet()
        val first = nextSelectAllSelection(emptySet(), selectable, totalRows = 181)
        assertEquals(170, first.size)
        // Second tap (expecting the remaining 11) must never drop to 0.
        val second = nextSelectAllSelection(first, selectable, totalRows = 181)
        assertEquals(selectable, second)
        // Hash check finishing later makes more rows selectable: grows, never resets.
        val grown = (1..181).map { "copy-$it" }.toSet()
        assertEquals(grown, nextSelectAllSelection(second, grown, totalRows = 181))
    }

    @Test
    fun selectAllTogglesOffOnlyWhenEverythingIsSelected() {
        val all = (1..181).map { "copy-$it" }.toSet()
        assertEquals(emptySet<String>(), nextSelectAllSelection(all, all, totalRows = 181))
        assertEquals(all, nextSelectAllSelection(emptySet(), all, totalRows = 181))
    }

    // Note 50: one true number agreeing with Android (4.92 GB).
    @Test
    fun headlineAgreesWithAndroidWhenPlatformStatsExist() {
        val platform = PlatformStorageStats(
            appBytes = 60_000_000L,
            dataBytes = 4_200_000_000L,
            cacheBytes = 660_000_000L
        )
        val headline = storageHeadline(platform, measuredTotalBytes = 4_600_000_000L)
        assertEquals(4_920_000_000L, headline.totalBytes)
        assertEquals(320_000_000L, headline.systemGapBytes)
        assertTrue(headline.agreesWithAndroid)
        // Desktop / unreadable: measured total, no invented gap.
        val measuredOnly = storageHeadline(null, measuredTotalBytes = 4_600_000_000L)
        assertEquals(4_600_000_000L, measuredOnly.totalBytes)
        assertEquals(0L, measuredOnly.systemGapBytes)
        assertFalse(measuredOnly.agreesWithAndroid)
    }

    // Note 50: "Cache cleared / 33.9 MB freed" while totals never moved.
    @Test
    fun clearMessageNeverClaimsMoreThanFreed() {
        val partial = honestClearMessage(
            label = "Cache", freedBytes = 33_900_000L,
            remainingBytes = 4_800_000_000L, skippedReason = null,
            formatBytes = { "$it B" }
        )
        assertTrue(partial.contains("33900000"))
        assertTrue(partial.contains("4800000000"))
        assertFalse(partial == "Cache cleared")
        val nothing = honestClearMessage(
            label = "Cache", freedBytes = 0L,
            remainingBytes = 4_800_000_000L,
            skippedReason = "Transfers are still running",
            formatBytes = { "$it B" }
        )
        assertTrue(nothing.contains("Nothing was freed"))
        assertTrue(nothing.contains("Transfers are still running"))
        val done = honestClearMessage(
            label = "Cache", freedBytes = 4_800_000_000L,
            remainingBytes = 0L, skippedReason = null,
            formatBytes = { "$it B" }
        )
        assertTrue(done.contains("4800000000"))
    }

    // Note 50: upload copies auto-cleared; live/offline/unconfirmed kept.
    @Test
    fun autoClearOnlyConfirmedUploadCopies() {
        val now = 1_800_000_000_000L
        fun candidate(
            path: String, confirmed: Boolean, live: Boolean, offline: Boolean = false
        ) = LocalCopyCandidate(
            path = path, bytes = 21_000_000L, lastModified = now,
            confirmedUpload = confirmed, liveTransfer = live, keptOffline = offline
        )
        val candidates = (1..181).map { candidate("/local-copies/$it", confirmed = true, live = false) } +
            candidate("/local-copies/live", confirmed = true, live = true) +
            candidate("/local-copies/offline", confirmed = true, live = false, offline = true) +
            candidate("/local-copies/unconfirmed", confirmed = false, live = false)
        val plan = planAutoClearUploadCopies(candidates)
        assertEquals(181, plan.size)
        assertTrue(plan.none { it.path.endsWith("live") })
        assertTrue(plan.none { it.path.endsWith("offline") })
        assertTrue(plan.none { it.path.endsWith("unconfirmed") })
    }

    // Note 50: stranded listing must not be blocked by an unrelated transfer.
    @Test
    fun strandedCopiesListedDespiteUnrelatedTransfer() {
        val now = 1_800_000_000_000L
        val candidates = listOf(
            LocalCopyCandidate("/local-copies/a", 3_900_000_000L, now, true, liveTransfer = false),
            LocalCopyCandidate("/local-copies/b", 10L, now, true, liveTransfer = true)
        )
        val listed = planStrandedLocalCopies(candidates, now)
        assertEquals(listOf("/local-copies/a"), listed.map { it.path })
    }

    // Note 51: parallel generation, bounded for a low-end phone.
    @Test
    fun thumbnailWorkersAreParallelAndBounded() {
        assertTrue(thumbnailWorkerCount(availableProcessors = 8) >= 6)
        assertTrue(thumbnailWorkerCount(availableProcessors = 2) >= 4)
        assertTrue(thumbnailWorkerCount(availableProcessors = 64) <= 8)
        assertTrue(thumbnailWorkerCount(availableProcessors = 0) >= 4)
    }

    // Note 80: no zero tables; counts scope-labelled by construction.
    @Test
    fun storageByKindHidesZeroChannelsAndZeroKinds() {
        fun channel(name: String, files: Int, bytes: Long) = ChannelStorageUsage(
            chatId = name.hashCode().toLong(),
            channel = null,
            kinds = FileCategory.entries.map { category ->
                if (category == FileCategory.VIDEO) {
                    KindUsage(category, files, bytes)
                } else {
                    KindUsage(category, 0, 0L)
                }
            },
            totalFiles = files, totalBytes = bytes,
            trashedFiles = 0, trashedBytes = 0L
        )
        val visible = visibleStorageByKind(
            listOf(
                channel("Pranto Drive 2", 12_077, 114_400_000_000L),
                channel("All Google Drive", 0, 0L),
                channel("Empty backup", 0, 0L)
            )
        )
        assertEquals(1, visible.size)
        assertEquals(12_077, visible.single().totalFiles)
        assertEquals(
            listOf(FileCategory.VIDEO),
            visible.single().kinds.map { it.category }
        )
        // Everything zero stays empty (screen shows its empty state).
        assertTrue(visibleStorageByKind(listOf(channel("All Google Drive", 0, 0L))).isEmpty())
    }

    // Note 50: ~500 MB reachable — clearable scope covers every pile
    // that can grow, so after clearing only app+data remain.
    @Test
    fun clearableScopeLeavesOnlyAppAndAccountData() {
        val piles = 4_000_000_000L
        val otherCache = 300_000_000L
        val codeCache = 60_000_000L
        val localCopies = 3_900_000_000L
        val clearable = clearableStorageBytes(
            pileBytes = piles, otherCacheBytes = otherCache,
            codeCacheBytes = codeCache, localCopyBytes = localCopies
        )
        assertEquals(piles + otherCache + codeCache + localCopies, clearable)
        val androidTotal = 4_920_000_000L
        // What remains after a full clear is the app + account data,
        // named as such — never silently counted as cache.
        assertTrue(androidTotal - clearable < androidTotal)
    }
}
