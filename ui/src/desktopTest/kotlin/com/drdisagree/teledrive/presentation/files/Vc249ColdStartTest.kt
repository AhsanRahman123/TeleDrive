package com.drdisagree.teledrive.presentation.files

import com.drdisagree.teledrive.domain.model.ViewMode
import java.io.File
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

/** vc249 cold-start matrix guards: resume, layout seed, aggregates. */
class Vc249ColdStartTest {
    private fun source(path: String): String =
        listOf(File(path), File("../$path"), File("../../$path"))
            .firstOrNull { it.exists() }?.readText() ?: error("missing $path")

    @Test fun restoredSectionNeverSoleStartEntry() {
        val app = source("ui/src/jvmCommonMain/kotlin/com/drdisagree/teledrive/presentation/TeleDriveApp.kt")
        assertTrue(app.contains("if (!onboardingComplete) Route.Onboarding else Route.Home"))
        assertTrue(app.contains("currentBackStack.value.size == 1"))
    }

    @Test fun firstPaintSeededWithChosenLayout() {
        FilesViewModel.lastViewMode = ViewMode.DETAILS
        val seed = FilesUiState(folderId = "f1", viewMode = FilesViewModel.lastViewMode)
        assertEquals(ViewMode.DETAILS, seed.viewMode)
        val vm = source("ui/src/jvmCommonMain/kotlin/com/drdisagree/teledrive/presentation/files/FilesViewModel.kt")
        assertTrue(vm.contains("viewMode = lastViewMode"))
    }

    @Test fun aggregatesDoNotGateFolderChildren() {
        // vc262: recursive totals are one shared debounced decoration
        // flow merged into direct rows; the per-screen whole-drive
        // CTE combines that gated/starved first paint are gone.
        val repo = source("shared/src/jvmCommonMain/kotlin/com/drdisagree/teledrive/data/repository/FileRepositoryImpl.kt")
        assertTrue(repo.contains("observeChildrenRowsScoped"))
        assertTrue(repo.contains("folderDecoration(chatId)"))
        assertTrue(!repo.contains("observeChildrenWithCountsScoped(parentId"))
        assertTrue(!repo.contains("observeFolderTotalSizes(chatId).onStart"))
        assertTrue(!repo.contains("observeFolderDownloadCounts(chatId).onStart"))
    }

    @Test fun explorerNoCanonicalStorm() {
        val impl = source("shared/src/jvmCommonMain/kotlin/com/drdisagree/teledrive/data/repository/StorageExplorerRepositoryImpl.kt")
        assertTrue(!impl.contains("canonical(path).toPath()"))
        assertTrue(impl.contains("NonCancellable"))
    }
}
