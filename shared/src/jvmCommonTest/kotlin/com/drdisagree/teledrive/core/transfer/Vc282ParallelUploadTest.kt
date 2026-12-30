package com.drdisagree.teledrive.core.transfer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Vc282ParallelUploadTest {

    @Test
    fun largeFileSplitsIntoParallelParts() {
        val size = 128L * 1024 * 1024
        assertTrue(FileParts.splits(size, 2L * 1024 * 1024 * 1024))
        assertEquals(
            FileParts.PARALLEL_PART_SIZE,
            FileParts.partSizeFor(size)
        )
        assertEquals(
            4,
            FileParts.countFor(size, FileParts.PARALLEL_PART_SIZE)
        )
        assertEquals(
            96L * 1024 * 1024,
            FileParts.offsetOf(3, FileParts.PARALLEL_PART_SIZE)
        )
    }

    @Test
    fun smallFileStaysSingle() {
        val size = 10L * 1024 * 1024
        assertFalse(FileParts.splits(size, 2L * 1024 * 1024 * 1024))
        assertEquals(FileParts.PART_SIZE, FileParts.partSizeFor(size))
    }

    @Test
    fun gateAdmitsSmallsBesideLargeWithinMax() {
        val small = 1024L * 1024
        val large = 128L * 1024 * 1024
        // One large running: small admitted, second large not.
        assertTrue(UploadByteGate.canAdmit(1, 1, small, 4))
        assertFalse(UploadByteGate.canAdmit(1, 1, large, 4))
        // User maximum bounds total outgoing.
        assertFalse(UploadByteGate.canAdmit(4, 1, small, 4))
        assertFalse(UploadByteGate.canAdmit(1, 0, small, 1))
        // Empty lane admits large.
        assertTrue(UploadByteGate.canAdmit(0, 0, large, 2))
    }
}
