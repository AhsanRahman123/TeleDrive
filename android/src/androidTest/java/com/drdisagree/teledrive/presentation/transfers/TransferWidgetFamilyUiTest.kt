package com.drdisagree.teledrive.presentation.transfers

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.drdisagree.teledrive.domain.model.TransferWidgetKind
import com.drdisagree.teledrive.domain.model.WidgetPlacement
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okio.Path.Companion.toOkioPath
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * vc263 widget UI layer (the layer vc261 shipped untested):
 * idle-minimal faces with status identity, hide to a status tab,
 * unhide by tap, one panel at a time, TalkBack node present.
 * Runs on device/emulator; geometry maths is pinned separately
 * by WidgetCoordinatorLogicTest at 360dp.
 */
class TransferWidgetFamilyUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val folder = TemporaryFolder()

    private fun storeWith(
        placements: Map<TransferWidgetKind, WidgetPlacement>
    ): AndroidTransferBubbleStore {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dataStore = PreferenceDataStoreFactory.createWithPath(
            scope = scope,
            produceFile = {
                File(folder.root, "widgets.preferences_pb").toOkioPath()
            }
        )
        val store = AndroidTransferBubbleStore(dataStore, scope)
        runBlocking {
            withTimeout(5_000) { store.loaded.first { it } }
        }
        // Seed family state through the public API.
        for (kind in TransferWidgetKind.entries) {
            store.setKindEnabled(kind, true)
            store.savePlacement(
                kind,
                placements[kind] ?: WidgetPlacement(0.5f, 0.5f)
            )
        }
        return store
    }

    private fun idleSummary(): TransferBubbleSummary =
        summarizeTransfers(TransfersUiState(), System.currentTimeMillis())

    @Test
    fun idleFacesAreQuietMinimalWithTalkBackNodes() {
        val store = storeWith(emptyMap())
        composeRule.setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxSize()) {
                        Text("Files", Modifier.padding(16.dp))
                        TransferWidgetFamily(
                            store = store,
                            state = TransfersUiState(),
                            summary = idleSummary(),
                            nowMillis = System.currentTimeMillis(),
                            actions = TransferWidgetActions(
                                onPause = {}, onResume = {},
                                onCancel = {}, onPauseAll = {},
                                onResumeAll = {}, onCancelAll = {}
                            ),
                            mediaViewerOpen = false,
                            onOpenTransfers = {}
                        )
                    }
                }
            }
        }
        composeRule.onNodeWithContentDescription(
            "Capsule, nothing moving", substring = true
        ).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(
            "Pranto Island, nothing moving", substring = true
        ).assertIsDisplayed()
        // The big idle card is gone.
        composeRule.onNodeWithText("Nothing moving right now")
            .assertDoesNotExist()
    }

    @Test
    fun hiddenTabCarriesStatusAndTapReturns() {
        val store = storeWith(
            mapOf(
                TransferWidgetKind.CAPSULE to
                    WidgetPlacement(0.95f, 0.55f, hidden = true)
            )
        )
        composeRule.setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) {
                    TransferWidgetFamily(
                        store = store,
                        state = TransfersUiState(),
                        summary = idleSummary(),
                        nowMillis = System.currentTimeMillis(),
                        actions = TransferWidgetActions(
                            onPause = {}, onResume = {},
                            onCancel = {}, onPauseAll = {},
                            onResumeAll = {}, onCancelAll = {}
                        ),
                        mediaViewerOpen = false,
                        onOpenTransfers = {}
                    )
                }
            }
        }
        composeRule.onNodeWithText("Capsule · idle").assertIsDisplayed()
        composeRule.onNodeWithContentDescription(
            "Capsule hidden", substring = true
        ).performClick()
        composeRule.onNodeWithContentDescription(
            "Capsule, nothing moving", substring = true
        ).assertIsDisplayed()
        assertTrue(!store.placementFor(TransferWidgetKind.CAPSULE).hidden)
    }

    @Test
    fun viewerGateHidesEverythingAndReturns() {
        val store = storeWith(emptyMap())
        var viewerOpen = true
        composeRule.setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) {
                    TransferWidgetFamily(
                        store = store,
                        state = TransfersUiState(),
                        summary = idleSummary(),
                        nowMillis = System.currentTimeMillis(),
                        actions = TransferWidgetActions(
                            onPause = {}, onResume = {},
                            onCancel = {}, onPauseAll = {},
                            onResumeAll = {}, onCancelAll = {}
                        ),
                        mediaViewerOpen = viewerOpen,
                        onOpenTransfers = {}
                    )
                }
            }
        }
        composeRule.onNodeWithContentDescription(
            "Capsule", substring = true
        ).assertDoesNotExist()
        viewerOpen = false
        composeRule.setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) {
                    TransferWidgetFamily(
                        store = store,
                        state = TransfersUiState(),
                        summary = idleSummary(),
                        nowMillis = System.currentTimeMillis(),
                        actions = TransferWidgetActions(
                            onPause = {}, onResume = {},
                            onCancel = {}, onPauseAll = {},
                            onResumeAll = {}, onCancelAll = {}
                        ),
                        mediaViewerOpen = false,
                        onOpenTransfers = {}
                    )
                }
            }
        }
        composeRule.onNodeWithContentDescription(
            "Capsule, nothing moving", substring = true
        ).assertIsDisplayed()
    }
}
