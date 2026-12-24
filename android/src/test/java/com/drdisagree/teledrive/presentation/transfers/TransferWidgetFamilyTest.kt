package com.drdisagree.teledrive.presentation.transfers

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.drdisagree.teledrive.domain.model.TransferState
import com.drdisagree.teledrive.domain.model.TransferTask
import com.drdisagree.teledrive.domain.model.TransferTotals
import com.drdisagree.teledrive.domain.model.TransferType
import com.drdisagree.teledrive.domain.model.TransferWidgetKind
import com.drdisagree.teledrive.domain.model.WidgetColourSpec
import com.drdisagree.teledrive.domain.model.WidgetFaceTone
import com.drdisagree.teledrive.domain.model.WidgetPlacement
import com.drdisagree.teledrive.domain.model.decodeEnabledWidgets
import com.drdisagree.teledrive.domain.model.decodeWidgetColours
import com.drdisagree.teledrive.domain.model.decodeWidgetPlacements
import com.drdisagree.teledrive.domain.model.defaultWidgetColour
import com.drdisagree.teledrive.domain.model.encodeEnabledWidgets
import com.drdisagree.teledrive.domain.model.matchAllWidgetColours
import com.drdisagree.teledrive.domain.model.widgetColourFor
import com.drdisagree.teledrive.domain.model.widgetPlacementFor
import com.drdisagree.teledrive.domain.model.withWidgetColour
import com.drdisagree.teledrive.domain.model.withWidgetPlacement
import com.drdisagree.teledrive.presentation.components.folderPickerColumnHeightDp
import com.drdisagree.teledrive.presentation.platform.TransferWidgetColor
import com.drdisagree.teledrive.presentation.platform.TransferWidgetStyle
import java.io.File
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okio.Path.Companion.toOkioPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * vc261 widget family: migration, colours, honest counts,
 * headlines, Island states, drag/snap geometry, store
 * persistence and the picker hug height. Pure logic + the
 * DataStore round trip; faces render from these decisions.
 */
class TransferWidgetFamilyTest {

    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `legacy style migrates and enabled set round-trips`() {
        assertEquals(
            setOf(TransferWidgetKind.CAPSULE),
            decodeEnabledWidgets("", TransferWidgetKind.CAPSULE)
        )
        assertEquals(
            setOf(TransferWidgetKind.CLEAN_CARD),
            decodeEnabledWidgets("", TransferWidgetKind.CLEAN_CARD)
        )
        // Explicit all-off is not the migration state.
        assertEquals(
            emptySet<TransferWidgetKind>(),
            decodeEnabledWidgets("NONE", TransferWidgetKind.CAPSULE)
        )
        val all = TransferWidgetKind.entries.toSet()
        assertEquals(
            all,
            decodeEnabledWidgets(
                encodeEnabledWidgets(all), TransferWidgetKind.CAPSULE
            )
        )
        assertEquals("NONE", encodeEnabledWidgets(emptySet()))
        // Malformed names drop, never crash.
        assertEquals(
            setOf(TransferWidgetKind.ISLAND),
            decodeEnabledWidgets("ISLAND,NOPE,,", TransferWidgetKind.CAPSULE)
        )
        assertEquals(
            TransferWidgetKind.CLEAN_CARD,
            legacyWidgetKind(TransferWidgetStyle.BOTTOM_STRIP)
        )
        assertEquals(
            TransferWidgetKind.CAPSULE,
            legacyWidgetKind(TransferWidgetStyle.BUBBLE)
        )
    }

    @Test
    fun `sixteen presets in approved order with kind defaults`() {
        assertEquals(16, WIDGET_PRESET_COLOURS.size)
        assertEquals(
            listOf(
                "Orange", "Amber", "Yellow", "Lime", "Green", "Teal",
                "Cyan", "Blue", "Indigo", "Purple", "Pink", "Red",
                "Brown", "Slate", "Black", "White"
            ),
            WIDGET_PRESET_COLOURS.map { it.name }
        )
        assertEquals(
            7, defaultWidgetColour(TransferWidgetKind.CLEAN_CARD).preset
        )
        assertEquals(
            4, defaultWidgetColour(TransferWidgetKind.CAPSULE).preset
        )
        assertEquals(
            0, defaultWidgetColour(TransferWidgetKind.ISLAND).preset
        )
    }

    @Test
    fun `per-widget colour own fade tone round-trip and malformed`() {
        var encoded = ""
        encoded = withWidgetColour(
            encoded, TransferWidgetKind.CLEAN_CARD,
            WidgetColourSpec(preset = 7, fadeArgb = 0xFFDB2777.toInt())
        )
        encoded = withWidgetColour(
            encoded, TransferWidgetKind.CAPSULE,
            WidgetColourSpec(
                preset = -1, customArgb = 0xFF123456.toInt(),
                tone = WidgetFaceTone.DARK
            )
        )
        val card = widgetColourFor(encoded, TransferWidgetKind.CLEAN_CARD)
        assertEquals(7, card.preset)
        assertTrue(widgetHasFade(card))
        val capsule = widgetColourFor(encoded, TransferWidgetKind.CAPSULE)
        assertEquals(0xFF123456.toInt(), widgetAccentArgb(capsule))
        assertEquals(WidgetFaceTone.DARK, capsule.tone)
        // Untouched kind keeps its default.
        assertEquals(
            0, widgetColourFor(encoded, TransferWidgetKind.ISLAND).preset
        )
        // Match-all writes every kind.
        val matched = matchAllWidgetColours(WidgetColourSpec(preset = 9))
        assertEquals(3, decodeWidgetColours(matched).size)
        // Malformed entries drop.
        assertTrue(decodeWidgetColours("CAPSULE=x,y;NOPE=1,2,3,AUTO").isEmpty())
        // Legacy colour mapping; app-accent becomes the default.
        assertNull(legacyWidgetColourSpec(TransferWidgetColor.APP_ACCENT))
        assertEquals(
            0, legacyWidgetColourSpec(TransferWidgetColor.ORANGE)!!.preset
        )
        assertEquals(
            13, legacyWidgetColourSpec(TransferWidgetColor.GRAPHITE)!!.preset
        )
        // Migrated legacy colour applies to the legacy kind only.
        val legacy = legacyWidgetColourSpec(TransferWidgetColor.PURPLE)
        assertEquals(
            9,
            widgetColourFor(
                "", TransferWidgetKind.CAPSULE,
                legacy, TransferWidgetKind.CAPSULE
            ).preset
        )
        assertEquals(
            7,
            widgetColourFor(
                "", TransferWidgetKind.CLEAN_CARD,
                legacy, TransferWidgetKind.CAPSULE
            ).preset
        )
    }

    @Test
    fun `face tones and accent clash stay readable`() {
        val white = WidgetColourSpec(preset = 15, tone = WidgetFaceTone.LIGHT)
        val light = widgetFaceColours(white, appDarkTheme = true)
        assertFalse(light.darkFace)
        // White accent on a white face is nudged readable.
        assertTrue(light.accentArgb != 0xFFFFFFFF.toInt())
        val black = WidgetColourSpec(preset = 14, tone = WidgetFaceTone.DARK)
        val dark = widgetFaceColours(black, appDarkTheme = false)
        assertTrue(dark.darkFace)
        assertTrue(dark.accentArgb != 0xFF1C1917.toInt())
        val auto = widgetFaceColours(
            WidgetColourSpec(preset = 7), appDarkTheme = true
        )
        assertTrue(auto.darkFace)
    }

    @Test
    fun `placements round-trip, hidden, legacy anchor, malformed`() {
        var encoded = withWidgetPlacement(
            "", TransferWidgetKind.ISLAND,
            WidgetPlacement(0.5f, 0.05f, hidden = true)
        )
        encoded = withWidgetPlacement(
            encoded, TransferWidgetKind.CAPSULE,
            WidgetPlacement(0.9f, 0.7f)
        )
        val island = widgetPlacementFor(encoded, TransferWidgetKind.ISLAND)
        assertTrue(island.hidden)
        assertEquals(0.5f, island.centreX, 0.001f)
        assertEquals(
            Pair(0f, 0f), tuckedCorner(WidgetPlacement(0.2f, 0.1f))
        )
        assertEquals(
            Pair(1f, 1f), tuckedCorner(WidgetPlacement(0.8f, 0.9f))
        )
        // Legacy anchor applies to the legacy kind only.
        val migrated = widgetPlacementFor(
            "", TransferWidgetKind.CAPSULE,
            legacyAnchor = 0.85f to 0.8f,
            legacyKind = TransferWidgetKind.CAPSULE
        )
        assertEquals(0.85f, migrated.centreX, 0.001f)
        val cardDefault = widgetPlacementFor(
            "", TransferWidgetKind.CLEAN_CARD,
            legacyAnchor = 0.85f to 0.8f,
            legacyKind = TransferWidgetKind.CAPSULE
        )
        assertEquals(0.5f, cardDefault.centreX, 0.001f)
        // Non-finite / malformed drop.
        assertTrue(
            decodeWidgetPlacements("CAPSULE=NaN,0.5,0;ISLAND=a,b,1").isEmpty()
        )
        // Legacy bubble spot -> centre fraction.
        val anchor = legacyWidgetAnchor(
            TransferWidgetStyle.BUBBLE, BubbleOffset(336f, 600f), null,
            contentWidthDp = 400f, contentHeightDp = 700f
        )!!
        assertEquals(0.92f, anchor.first, 0.001f)
        assertNull(
            legacyWidgetAnchor(TransferWidgetStyle.BUBBLE, null, null)
        )
    }

    private fun facts(
        active: Int = 0,
        running: Int = 0,
        queued: Int = 0,
        paused: Int = 0,
        failed: Int = 0,
        done: Int = 0,
        uploadingRunning: Int = 0,
        downloadingRunning: Int = 0
    ) = WidgetSummaryFacts(
        activeCount = active,
        runningCount = running,
        queuedCount = queued,
        pausedCount = paused,
        failedCount = failed,
        doneCount = done,
        uploadingRunning = uploadingRunning,
        downloadingRunning = downloadingRunning,
        progress = 0.68f,
        hasProgress = active > 0 || paused > 0
    )

    @Test
    fun `honest counts and chips at large scale`() {
        val f = facts(
            active = 7016, running = 6, queued = 7010,
            paused = 3, failed = 2, done = 128
        )
        val counts = widgetCounts(f)
        // Active is running only — never the queue dressed up.
        assertEquals(6, counts.active)
        assertEquals(7010, counts.waiting)
        assertEquals(
            listOf(
                "6 active", "7010 waiting", "3 paused",
                "128 done", "2 failed"
            ),
            widgetChips(f)
        )
        assertTrue(widgetChips(facts()).isEmpty())
    }

    @Test
    fun `headlines and moments in plain words`() {
        assertEquals(
            "Uploading",
            widgetHeadline(
                facts(active = 3, running = 3, uploadingRunning = 3),
                "5.2 MB/s", "about 2 min left"
            ).title
        )
        assertEquals(
            "68% · 5.2 MB/s · about 2 min left",
            widgetHeadline(
                facts(active = 3, running = 3, uploadingRunning = 3),
                "5.2 MB/s", "about 2 min left"
            ).subtitle
        )
        assertEquals(
            WidgetMoment.BOTH_WAYS,
            widgetMoment(
                facts(
                    active = 2, running = 2,
                    uploadingRunning = 1, downloadingRunning = 1
                )
            )
        )
        assertEquals(
            "Waiting to start",
            widgetHeadline(facts(active = 5, queued = 5), null, null).title
        )
        assertEquals(
            "Paused",
            widgetHeadline(facts(paused = 2), null, null).title
        )
        assertEquals(
            "All done",
            widgetHeadline(facts(done = 128), null, null).title
        )
        assertEquals(
            "1 file could not finish",
            widgetHeadline(facts(failed = 1), null, null).title
        )
        assertEquals(
            "3 files could not finish",
            widgetHeadline(facts(failed = 3, done = 10), null, null).title
        )
        assertEquals(
            "Transfers",
            widgetHeadline(facts(), null, null).title
        )
        val stage = facts(active = 1, queued = 1)
            .copy(stageLabel = "Preparing…")
        assertEquals(WidgetMoment.WAITING_STAGE, widgetMoment(stage))
    }

    @Test
    fun `plain eta words`() {
        assertNull(etaPlainWords(null))
        assertEquals("almost done", etaPlainWords(3))
        assertEquals("about 40 sec left", etaPlainWords(40))
        assertEquals("about 1 min left", etaPlainWords(70))
        assertEquals("about 2 min left", etaPlainWords(120))
        assertEquals("about 2 h left", etaPlainWords(7200))
        assertEquals("about 1 h 5 min left", etaPlainWords(3900))
    }

    @Test
    fun `island dot announce live done panel transitions`() {
        val live = facts(active = 2, running = 2, uploadingRunning = 2)
        assertEquals(
            IslandFace.ANNOUNCE,
            islandFace(live, false, announceUntilMs = 5000, 0, nowMs = 1000)
        )
        assertEquals(
            IslandFace.LIVE,
            islandFace(live, false, announceUntilMs = 500, 0, nowMs = 1000)
        )
        assertEquals(
            IslandFace.PANEL,
            islandFace(live, true, 5000, 0, nowMs = 1000)
        )
        val done = facts(done = 12)
        assertEquals(
            IslandFace.DONE,
            islandFace(done, false, 0, doneUntilMs = 5000, nowMs = 1000)
        )
        assertEquals(
            IslandFace.DOT,
            islandFace(done, false, 0, doneUntilMs = 500, nowMs = 1000)
        )
        // Paused/failed alone never announce: dot at rest.
        assertEquals(
            IslandFace.DOT,
            islandFace(facts(paused = 2), false, 5000, 5000, nowMs = 1000)
        )
        assertTrue(activityStarted(0, 3))
        assertFalse(activityStarted(3, 5))
        assertTrue(activityFinished(3, 0, doneCount = 3))
        assertFalse(activityFinished(3, 0, doneCount = 0))
    }

    @Test
    fun `gate, widths and settled words`() {
        val all = TransferWidgetKind.entries.toSet()
        assertEquals(all, visibleWidgetKinds(true, all))
        assertTrue(visibleWidgetKinds(false, all).isEmpty())
        // vc263 phone width: per-kind widths, never 336dp bars.
        assertEquals(328f, cleanCardWidthDp(360f), 0.001f)
        assertEquals(328f, widgetPanelWidthDp(360f), 0.001f)
        assertEquals(300f, pillWidthDp(360f), 0.001f)
        assertEquals(340f, cleanCardWidthDp(1200f), 0.001f)
        assertEquals(0f, settledTextAlpha(0.3f), 0.001f)
        assertEquals(1f, settledTextAlpha(1f), 0.001f)
        assertTrue(settledTextAlpha(0.8f) in 0f..1f)
    }

    @Test
    fun `drag tracker snap clamp and echo guard`() {
        val tap = WidgetDragTracker(100f, 100f)
        assertFalse(tap.move(104f, 103f))
        assertEquals(WidgetDragOutcome.TAP, tap.finish(cancelled = false))
        // Second finish does nothing.
        assertEquals(WidgetDragOutcome.NONE, tap.finish(cancelled = false))
        val drag = WidgetDragTracker(100f, 100f)
        assertTrue(drag.move(140f, 100f))
        assertEquals(WidgetDragOutcome.PERSIST, drag.finish(cancelled = false))
        val cancelled = WidgetDragTracker(100f, 100f)
        cancelled.move(140f, 100f)
        assertEquals(
            WidgetDragOutcome.RESTORE, cancelled.finish(cancelled = true)
        )
        // Snap to nearest edge, other axis clamped inside.
        val snapped = snapWidgetOffsetToNearestEdge(
            offsetX = 20f, offsetY = 300f,
            width = 200f, height = 80f,
            containerWidth = 400f, containerHeight = 700f,
            margin = 12f
        )
        assertEquals(12f, snapped.first, 0.001f)
        assertEquals(300f, snapped.second, 0.001f)
        val bottom = snapWidgetOffsetToNearestEdge(
            offsetX = 100f, offsetY = 600f,
            width = 200f, height = 80f,
            containerWidth = 400f, containerHeight = 700f,
            margin = 12f
        )
        assertEquals(700f - 80f - 12f, bottom.second, 0.001f)
        // 1:1 drag from local coordinates.
        assertEquals(
            150f,
            dragOffsetFromLocal(
                start = 100f, grabLocal = 20f, currentLocal = 70f,
                currentTranslation = 100f, min = 12f, max = 300f
            ),
            0.001f
        )
        // Echo guard: own persist echo never moves the widget.
        assertEquals(
            0.8f to 0.7f,
            widgetAnchorOnPersistedEmission(
                current = 0.8f to 0.7f,
                lastPersisted = "0.8,0.7",
                incoming = "0.8,0.7",
                userMoved = true
            )
        )
        assertEquals(
            0.2f to 0.3f,
            widgetAnchorOnPersistedEmission(
                current = 0.5f to 0.5f,
                lastPersisted = null,
                incoming = "0.2,0.3",
                userMoved = false
            )
        )
    }

    @Test
    fun `summary facts use exact totals and batch percent`() {
        fun task(id: String, state: TransferState) = TransferTask(
            id = id, type = TransferType.UPLOAD, fileId = "f-$id",
            displayName = id, sizeBytes = 1000, transferredBytes = 500,
            state = state, priority = 0, errorMessage = null,
            speedBytesPerSecond = 100, createdAt = 0, updatedAt = 1000,
            completedAt = null
        )
        // Visible lists are capped/filtered; the DB aggregate is exact.
        val state = TransfersUiState(
            active = listOf(task("a", TransferState.RUNNING)),
            loading = false,
            unfinishedTotals = TransferTotals(
                uploadingTransferredBytes = 500_000,
                uploadingTotalBytes = 7_016_000,
                downloadingTransferredBytes = 0,
                downloadingTotalBytes = 0,
                uploadingUnfinishedCount = 7016,
                runningUploadingCount = 6,
                queuedCount = 7010,
                pausedCount = 3,
                failedCount = 2,
                completedCount = 900
            )
        )
        val counts = TransferProgressCounts(
            uploading = TransferDirectionCounts(done = 128, left = 7016)
        )
        val summary = summarizeTransfers(state, nowMillis = 1000, counts)
        val f = summary.toWidgetFacts()
        assertEquals(6, f.runningCount)
        assertEquals(7010, f.queuedCount)
        assertEquals(3, f.pausedCount)
        assertEquals(2, f.failedCount)
        assertEquals(128, f.doneCount)
        assertEquals(7016, f.activeCount)
        assertTrue(f.hasProgress)
        assertEquals(
            128f / (128f + 7016f), f.progress, 0.0001f
        )
        assertEquals(900, summary.completedHistoryCount)
    }

    @Test
    fun `picker column hugs and caps`() {
        // One folder: no tall sheet of empty space.
        assertEquals(160f, folderPickerColumnHeightDp(1), 0.001f)
        assertEquals(36f + 5 * 64f, folderPickerColumnHeightDp(5), 0.001f)
        // Many folders: capped, list scrolls and fills.
        assertEquals(560f, folderPickerColumnHeightDp(100), 0.001f)
        assertEquals(160f, folderPickerColumnHeightDp(0), 0.001f)
    }

    @Test
    fun `store family round-trips through datastore`() = runBlocking {
        val storeDispatcher =
            Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        val scope = CoroutineScope(storeDispatcher + SupervisorJob())
        try {
            val dataStore = PreferenceDataStoreFactory.createWithPath(
                scope = scope
            ) {
                File(folder.newFolder(), "settings.preferences_pb")
                    .toOkioPath()
            }
            val store = AndroidTransferBubbleStore(dataStore, scope)
            withTimeout(5_000) { store.loaded.first { it } }
            // Fresh install migrates the legacy bubble to Capsule.
            assertEquals(
                setOf(TransferWidgetKind.CAPSULE), store.enabledKinds()
            )
            store.setWidgetStyle(TransferWidgetStyle.BOTTOM_STRIP)
            withTimeout(5_000) {
                store.style.first { it == TransferWidgetStyle.BOTTOM_STRIP }
            }
            assertEquals(
                setOf(TransferWidgetKind.CLEAN_CARD), store.enabledKinds()
            )
            // Enable all three, colour one, match-all, place one.
            store.setKindEnabled(TransferWidgetKind.CAPSULE, true)
            store.setKindEnabled(TransferWidgetKind.ISLAND, true)
            assertEquals(
                TransferWidgetKind.entries.toSet(), store.enabledKinds()
            )
            store.setColour(
                TransferWidgetKind.ISLAND,
                WidgetColourSpec(preset = 10, fadeArgb = 0xFF9333EA.toInt())
            )
            assertEquals(
                10, store.colourFor(TransferWidgetKind.ISLAND).preset
            )
            store.savePlacement(
                TransferWidgetKind.CAPSULE,
                WidgetPlacement(0.1f, 0.2f, hidden = true)
            )
            assertTrue(
                store.placementFor(TransferWidgetKind.CAPSULE).hidden
            )
            // Placing another widget seeds the migrated card anchor.
            assertTrue(
                store.familyPlacements.value.contains("CLEAN_CARD=")
            )
            // Fresh store over the same DataStore sees it all.
            val fresh = AndroidTransferBubbleStore(dataStore, scope)
            withTimeout(5_000) {
                fresh.loaded.first { it }
                fresh.familyEnabled.first { it.contains("ISLAND") }
                fresh.familyColours.first { it.contains("ISLAND=") }
                fresh.familyPlacements.first { it.contains("CAPSULE=") }
            }
            assertEquals(
                TransferWidgetKind.entries.toSet(), fresh.enabledKinds()
            )
            assertEquals(
                10, fresh.colourFor(TransferWidgetKind.ISLAND).preset
            )
            assertTrue(
                fresh.placementFor(TransferWidgetKind.CAPSULE).hidden
            )
            // Explicit all-off persists as NONE, not migration.
            TransferWidgetKind.entries.forEach {
                fresh.setKindEnabled(it, false)
            }
            assertTrue(fresh.enabledKinds().isEmpty())
            assertEquals("NONE", fresh.familyEnabled.value)
        } finally {
            scope.cancel()
            storeDispatcher.close()
        }
    }
}
