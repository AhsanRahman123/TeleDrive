package com.drdisagree.teledrive.data.local

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import com.drdisagree.teledrive.data.local.database.MIGRATION_25_26
import com.drdisagree.teledrive.data.local.database.TeleDriveDatabase
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc262: DB 25 -> 26 adds the chatId composite indexes only. Rows
 * must survive untouched and both indexes must exist afterwards.
 */
class Vc262IndexMigrationTest {

    @Test
    fun `v25 database migrates to v26 with rows intact and indexes added`() {
        runBlocking {
        val file = File.createTempFile("teledrive-v25", ".db")
        file.delete()
        createLegacyDatabase(
            file,
            version = 25,
            """INSERT INTO folders (id, chatId, parentId, name, isHidden, isArchived,
                   isFavorite, isAvailableOffline, trashedAt, preTrashParentId,
                   pendingPublish, createdAt, modifiedAt, changedAt, extra)
               VALUES ('root', 77, NULL, 'Root', 0, 0, 0, 0, NULL, NULL, 0, 1, 1, 1, NULL)""",
            fileRow("a", "root"),
            fileRow("b", null)
        )

        val database = Room.databaseBuilder<TeleDriveDatabase>(name = file.absolutePath)
            .addMigrations(MIGRATION_25_26)
            .setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.IO)
            .build()
        try {
            assertEquals("root", database.fileDao().byId("a")!!.folderId)
            assertEquals(null, database.fileDao().byId("b")!!.folderId)
            assertEquals("Root", database.folderDao().byId("root")!!.name)
            // Rows queryable through the new index shape.
            val children = database.folderDao().childrenOf(null, 77L)
            assertEquals(listOf("root"), children.map { it.id })
        } finally {
            database.close()
        }

        BundledSQLiteDriver().open(file.absolutePath).use { connection ->
            val indexes = mutableSetOf<String>()
            connection.prepare(
                "SELECT name FROM sqlite_master WHERE type = 'index' AND tbl_name = 'files'"
            ).use { statement ->
                while (statement.step()) indexes += statement.getText(0)
            }
            assertTrue("index_files_chatId_folderId" in indexes)
            assertTrue("index_files_chatId_trashedAt" in indexes)
            connection.prepare("PRAGMA user_version").use { statement ->
                assertTrue(statement.step())
                assertEquals(26L, statement.getLong(0))
            }
            connection.execSQL("PRAGMA integrity_check")
        }
        file.delete()
        }
    }

    private fun fileRow(id: String, folderId: String?) =
        """INSERT INTO files (id, folderId, name, sizeBytes, mimeType, category,
               localPath, contentHash, chatId, messageId, remoteFileId,
               remoteUniqueId, backupState, isHidden, isArchived, isFavorite,
               isAvailableOffline, isEncrypted, width, height, durationMs,
               trashedAt, preTrashFolderId, pendingPublish, partCount,
               iconFileId, createdAt, modifiedAt, addedAt, manifestExtra,
               remoteBase, publishAttempts, lastPublishError, publishParked)
           VALUES ('$id', ${folderId?.let { "'$it'" } ?: "NULL"}, '$id.jpg', 10,
               'image/jpeg', 'IMAGE', NULL, NULL, 77, 40, 'remote-$id',
               'unique-$id', 'BACKED_UP', 0, 0, 0, 0, 0, NULL, NULL, NULL,
               NULL, NULL, 0, 0, NULL, 1, 1, 1, NULL, NULL, 0, NULL, 0)"""
}
