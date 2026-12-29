package com.drdisagree.teledrive.presentation

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.drdisagree.teledrive.core.crypto.CredentialCipher
import com.drdisagree.teledrive.core.files.SortMemory
import com.drdisagree.teledrive.data.repository.SettingsRepositoryImpl
import java.io.File
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okio.Path.Companion.toOkioPath
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * vc277 guardian fix (first-paint sort flip): the settings repository
 * keeps the last-read BrowsingState synchronously readable, so sort
 * surfaces seed the remembered sort before first paint. Cold (nothing
 * read yet) is null — that first surface restores async, the named
 * gate limit. Same isolated-dispatcher pattern as
 * TransfersSortMemoryTest.
 */
class Vc277SortSeedCacheTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val scopes = mutableListOf<CoroutineScope>()
    private val storeDispatcher: ExecutorCoroutineDispatcher =
        Executors.newSingleThreadExecutor().asCoroutineDispatcher()

    @After
    fun tearDown() {
        scopes.forEach { it.cancel() }
        storeDispatcher.close()
    }

    @Test
    fun cacheIsColdUntilFirstReadThenSeedsSynchronously() = runBlocking {
        val store = PreferenceDataStoreFactory.createWithPath(
            scope = CoroutineScope(storeDispatcher + SupervisorJob())
                .also { scopes += it }
        ) {
            File(folder.newFolder(), "settings.preferences_pb").toOkioPath()
        }
        val remembered = SortMemory.putSort("", "search.VIDEO", "NAME", "ASCENDING")
        val writer = SettingsRepositoryImpl(store, IdentityCipher)
        writer.update { it.copy(browsingState = remembered) }
        // A write through the instance warms its own cache at once.
        assertEquals(remembered, writer.cachedBrowsingState)

        // A fresh instance (cold process) has no seed until it reads.
        val reader = SettingsRepositoryImpl(store, IdentityCipher)
        assertNull(reader.cachedBrowsingState)
        reader.preferences.first()
        assertEquals(remembered, reader.cachedBrowsingState)
        assertEquals(
            "NAME" to "ASCENDING",
            SortMemory.sort(reader.cachedBrowsingState!!, "search.VIDEO")
        )
    }

    private object IdentityCipher : CredentialCipher {
        override fun encrypt(plaintext: ByteArray): ByteArray = plaintext
        override fun decrypt(ciphertext: ByteArray): ByteArray = ciphertext
    }
}
