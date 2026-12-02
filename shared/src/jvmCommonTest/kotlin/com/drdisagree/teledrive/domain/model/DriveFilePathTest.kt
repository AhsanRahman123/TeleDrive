package com.drdisagree.teledrive.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** vc191 S2 (Note 1): the folder-path derivation behind the file info sheet. */
class DriveFilePathTest {

    private fun folder(id: String, parentId: String?, name: String) = DriveFolder(
        id = id,
        parentId = parentId,
        name = name,
        isHidden = false,
        isArchived = false,
        isFavorite = false,
        trashedAt = null,
        createdAt = 0,
        modifiedAt = 0
    )

    private val folders = listOf(
        folder("photos", null, "Photos"),
        folder("trips", "photos", "Trips"),
        folder("kyoto", "trips", "Kyoto 2024")
    ).associateBy { it.id }

    @Test
    fun `nested folders give the full root-to-leaf chain`() {
        assertEquals(
            "Photos / Trips / Kyoto 2024",
            DriveFilePath.folderPath("kyoto", folders)
        )
        assertEquals(
            "Photos / Trips / Kyoto 2024 / IMG_0001.jpg",
            DriveFilePath.fullPath("kyoto", "IMG_0001.jpg", folders)
        )
    }

    @Test
    fun `a file at the root says so plainly`() {
        assertEquals("Drive root", DriveFilePath.folderPath(null, folders))
        assertEquals(
            "Drive root / notes.txt",
            DriveFilePath.fullPath(null, "notes.txt", folders)
        )
    }

    @Test
    fun `a missing parent ends the walk at the highest known folder`() {
        // "trips" has no row: the known ancestry of "kyoto" is itself only —
        // no name is invented for the missing link.
        val broken = mapOf("kyoto" to folder("kyoto", "trips", "Kyoto 2024"))
        assertEquals("Kyoto 2024", DriveFilePath.folderPath("kyoto", broken))
    }

    @Test
    fun `a file whose own folder is missing has an unknown path`() {
        assertNull(DriveFilePath.folderPath("gone", folders))
        assertNull(DriveFilePath.fullPath("gone", "x.bin", folders))
    }

    @Test
    fun `a parent cycle cannot loop forever`() {
        val cyclic = listOf(
            folder("a", "b", "A"),
            folder("b", "a", "B")
        ).associateBy { it.id }
        assertEquals("B / A", DriveFilePath.folderPath("a", cyclic))
    }

    @Test
    fun `a top-level folder is its own path`() {
        assertEquals("Photos", DriveFilePath.folderPath("photos", folders))
        assertEquals(
            "Photos / cover.png",
            DriveFilePath.fullPath("Photos", "cover.png")
        )
    }
}
