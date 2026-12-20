package com.drdisagree.teledrive.presentation.settings

import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.domain.model.FileCategory
import java.io.File
import kotlin.io.path.createTempDirectory
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull

class Vc248CopyMatcherTest {
    private fun drive(name: String, size: Long, hash: String? = null,
                      state: BackupState = BackupState.BACKED_UP) = DriveFile(
        id = name, folderId = null, name = name, sizeBytes = size,
        mimeType = "application/octet-stream", category = FileCategory.OTHER,
        localPath = null, contentHash = hash, chatId = 1, messageId = 2,
        remoteFileId = "r", remoteUniqueId = null, backupState = state,
        isHidden = false, isArchived = false, isFavorite = false,
        isEncrypted = false, width = null, height = null, durationMs = null,
        trashedAt = null, createdAt = 0, modifiedAt = 0, addedAt = 0
    )

    private fun phys(name: String, bytes: ByteArray): File {
        val dir = createTempDirectory().toFile()
        return File(dir, name).apply { writeBytes(bytes) }
    }

    private fun match(p: File, db: List<DriveFile>, hash: String? = null) =
        matchPhysicalCopy(
            p, emptyMap(),
            db.groupBy { it.name.lowercase() to it.sizeBytes },
            db.groupBy { normalizedCopyName(it.name) to it.sizeBytes },
            db.mapNotNull { f -> f.contentHash?.let { it.lowercase() to f } }
                .groupBy({ it.first }, { it.second }),
            hash
        )

    @Test fun normalizedNamesMatch() {
        assertEquals("a.mp4", normalizedCopyName("edited_a.mp4"))
        assertEquals("a.mp4", normalizedCopyName("a (1).mp4"))
        val p = phys("edited_movie (2).mp4", ByteArray(10))
        assertEquals("movie.mp4", match(p, listOf(drive("movie.mp4", 10)))?.name)
    }

    @Test fun hashMatchesRenamedCopy() {
        val bytes = "hello-copy".toByteArray()
        val p = phys("123456789", bytes)
        val hash = sha256Hex(p)
        val db = listOf(drive("real-name.bin", bytes.size.toLong(), hash = hash))
        assertEquals("real-name.bin", match(p, db, hash)?.name)
    }

    @Test fun sizeAloneNeverMatches() {
        val p = phys("unknown.bin", ByteArray(10))
        assertNull(match(p, listOf(drive("other.bin", 10))))
        assertEquals(CopyMatchReason.NO_MATCH, copyMatchReason(null, false))
    }

    @Test fun hashMismatchNameHitIsUnverified() {
        val p = phys("movie.mp4", ByteArray(10) { 1 })
        val db = listOf(drive("movie.mp4", 10, hash = "0".repeat(64)))
        val result = matchPhysicalCopyVerified(
            p, emptyMap(),
            db.groupBy { it.name.lowercase() to it.sizeBytes },
            db.groupBy { normalizedCopyName(it.name) to it.sizeBytes },
            db.mapNotNull { f -> f.contentHash?.let { it to f } }
                .groupBy({ it.first }, { it.second }),
            sha256Hex(p)
        )
        assertEquals(false, result.verified)
    }

    private fun verified(p: File, db: List<DriveFile>, hash: String? = null,
                         pending: Boolean = false) = matchPhysicalCopyVerified(
        p, emptyMap(),
        db.groupBy { it.name.lowercase() to it.sizeBytes },
        db.groupBy { normalizedCopyName(it.name) to it.sizeBytes },
        db.mapNotNull { f -> f.contentHash?.let { it.lowercase() to f } }
            .groupBy({ it.first }, { it.second }),
        hash, pending
    )

    @Test fun ambiguousTwinUnverified() {
        val p = phys("movie.mp4", ByteArray(10))
        val db = listOf(drive("movie.mp4", 10), drive("movie.mp4", 10, hash = "a".repeat(64)))
        assertEquals(false, verified(p, db).verified)
    }

    @Test fun hashPendingUnverified() {
        val p = phys("movie.mp4", ByteArray(10))
        assertEquals(false, verified(p, listOf(drive("movie.mp4", 10)), pending = true).verified)
    }

    @Test fun uniqueNoHashStaysVerifiedAfterHashComputed() {
        val p = phys("movie.mp4", ByteArray(10) { 2 })
        assertEquals(true, verified(p, listOf(drive("movie.mp4", 10)), sha256Hex(p)).verified)
    }

    @Test fun notBackedUpStaysSafeWithReason() {
        val f = drive("a.bin", 5, state = BackupState.NONE)
        assertEquals(CopyMatchReason.NOT_BACKED_UP, copyMatchReason(f, false))
    }
}
