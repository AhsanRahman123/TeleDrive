package com.drdisagree.teledrive.presentation.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc240 loading-everywhere matrix: the pure rules every surface shares.
 * Each row is one gap from the vc239 audit, pinned so it cannot return:
 * anti-flash timing, switch acknowledgement, true-total percent only,
 * and the show/don't-show predicates for neighbour pager, archive
 * switch, image decode, HTML host, Trash, buffering players,
 * mini/floating, thumbnails, paging append and search debounce.
 */
class FileLoadingTest {

    // ---- anti-flash: 120 ms show delay, 300 ms minimum visible ----

    @Test
    fun `non-switch loading stays hidden inside the show delay`() {
        assertFalse(loadingVisibleAt(startedAtMs = 0, nowMs = 0, doneAtMs = null, immediate = false))
        assertFalse(loadingVisibleAt(startedAtMs = 0, nowMs = 119, doneAtMs = null, immediate = false))
        assertTrue(loadingVisibleAt(startedAtMs = 0, nowMs = 120, doneAtMs = null, immediate = false))
    }

    @Test
    fun `switch acknowledgement is immediate - name and spinner at once`() {
        assertTrue(loadingVisibleAt(startedAtMs = 0, nowMs = 0, doneAtMs = null, immediate = true))
    }

    @Test
    fun `a load that finishes inside the delay never flashes`() {
        // Done at 80 ms, never shown: stays hidden at and after done.
        assertFalse(loadingVisibleAt(startedAtMs = 0, nowMs = 80, doneAtMs = 80, immediate = false))
        assertFalse(loadingVisibleAt(startedAtMs = 0, nowMs = 500, doneAtMs = 80, immediate = false))
    }

    @Test
    fun `once shown, loading stays at least 300 ms`() {
        // Shown from 120, done at 200: visible until 420, then gone.
        assertTrue(loadingVisibleAt(startedAtMs = 0, nowMs = 200, doneAtMs = 200, immediate = false))
        assertTrue(loadingVisibleAt(startedAtMs = 0, nowMs = 419, doneAtMs = 200, immediate = false))
        assertFalse(loadingVisibleAt(startedAtMs = 0, nowMs = 420, doneAtMs = 200, immediate = false))
        // Immediate ack shown from 0, done at 50: visible until 300.
        assertTrue(loadingVisibleAt(startedAtMs = 0, nowMs = 299, doneAtMs = 50, immediate = true))
        assertFalse(loadingVisibleAt(startedAtMs = 0, nowMs = 300, doneAtMs = 50, immediate = true))
        // Long load: hides as soon as it is done, no extra wait.
        assertFalse(loadingVisibleAt(startedAtMs = 0, nowMs = 5_000, doneAtMs = 5_000, immediate = false))
    }

    // ---- honest percent: true total only, never pinned ----

    @Test
    fun `percent exists only with a true total in a byte-moving stage`() {
        assertEquals(50, FileLoadingState(LoadingStage.FETCHING, transferredBytes = 50, totalBytes = 100).percentOrNull())
        assertEquals(50, FileLoadingState(LoadingStage.RETRYING, transferredBytes = 50, totalBytes = 100).percentOrNull())
        // No total / unknown total: no percent, no invented denominator.
        assertNull(FileLoadingState(LoadingStage.FETCHING, transferredBytes = 50, totalBytes = 0).percentOrNull())
        assertNull(FileLoadingState(LoadingStage.FETCHING, transferredBytes = 50, totalBytes = null).percentOrNull())
        // Non-byte stages never show a percent even with numbers present.
        for (stage in LoadingStage.entries - LoadingStage.FETCHING - LoadingStage.RETRYING) {
            assertNull(
                "stage $stage must not show percent",
                FileLoadingState(stage, transferredBytes = 50, totalBytes = 100).percentOrNull()
            )
        }
    }

    @Test
    fun `percent never pins at 100 while bytes remain and never exceeds it`() {
        assertEquals(99, FileLoadingState(LoadingStage.FETCHING, transferredBytes = 999, totalBytes = 1000).percentOrNull())
        assertEquals(100, FileLoadingState(LoadingStage.FETCHING, transferredBytes = 1000, totalBytes = 1000).percentOrNull())
        assertEquals(100, FileLoadingState(LoadingStage.FETCHING, transferredBytes = 1200, totalBytes = 1000).percentOrNull())
        assertEquals(0, FileLoadingState(LoadingStage.FETCHING, transferredBytes = 0, totalBytes = 1000).percentOrNull())
    }

    @Test
    fun `every stage has plain words`() {
        // Exhaustive label mapping: a new stage without words fails compile;
        // here every stage must map to a distinct label resource.
        val labels = LoadingStage.entries.map { loadingStageLabelRes(it) }
        assertEquals(labels.size, labels.toSet().size)
    }

    // ---- gap predicates ----

    @Test
    fun `neighbour pager page tells loading instead of blank`() {
        // Any page that is not the settled owner but is being switched to
        // shows its own name + spinner; the settled page shows its content.
        assertTrue(neighbourPageShowsLoading(isSettledPage = false))
        assertFalse(neighbourPageShowsLoading(isSettledPage = true))
    }

    @Test
    fun `archive switch shows the incoming entry over the old one`() {
        assertTrue(archiveSwitchShowsLoading(loading = true, hasCurrentPreview = true))
        assertTrue(archiveSwitchShowsLoading(loading = true, hasCurrentPreview = false))
        assertFalse(archiveSwitchShowsLoading(loading = false, hasCurrentPreview = true))
    }

    @Test
    fun `image decode shows loading until success or failure`() {
        assertTrue(imageDecodeShowsLoading(decoded = false, failed = false))
        assertFalse(imageDecodeShowsLoading(decoded = true, failed = false))
        assertFalse(imageDecodeShowsLoading(decoded = false, failed = true))
    }

    @Test
    fun `html host overlay shows until the page reports finished`() {
        assertTrue(htmlHostShowsLoading(pageFinished = false))
        assertFalse(htmlHostShowsLoading(pageFinished = true))
    }

    @Test
    fun `trash shows loading, not a blank grid, and not empty`() {
        assertTrue(trashShowsLoading(loading = true, itemCount = 0))
        assertFalse(trashShowsLoading(loading = false, itemCount = 0))
        assertFalse(trashShowsLoading(loading = true, itemCount = 3))
    }

    @Test
    fun `buffering shows in every player style including initial`() {
        // Initial buffering (player not ready yet) counts, not only a
        // mid-play STATE_BUFFERING transition.
        assertTrue(playerShowsBuffering(playbackBuffering = true, ready = true, error = null))
        assertTrue(playerShowsBuffering(playbackBuffering = false, ready = false, error = null))
        assertFalse(playerShowsBuffering(playbackBuffering = false, ready = true, error = null))
        // An error replaces buffering: the error surface shows instead.
        assertFalse(playerShowsBuffering(playbackBuffering = true, ready = false, error = "x"))
    }

    @Test
    fun `stock spinner is not gated by chrome visibility`() {
        assertTrue(stockBufferingVisible(buffering = true, chromeVisible = false))
        assertTrue(stockBufferingVisible(buffering = true, chromeVisible = true))
        assertFalse(stockBufferingVisible(buffering = false, chromeVisible = true))
    }

    @Test
    fun `mini and floating show buffering and error state`() {
        assertTrue(miniShowsLoading(buffering = true, error = null))
        assertTrue(miniShowsLoading(buffering = false, error = "failed"))
        assertFalse(miniShowsLoading(buffering = false, error = null))
    }

    @Test
    fun `thumbnail placeholder shows until the real thumbnail lands`() {
        assertTrue(thumbnailShowsPlaceholder(loaded = false, failed = false))
        assertFalse(thumbnailShowsPlaceholder(loaded = true, failed = false))
        // Failure keeps the type placeholder (it IS the placeholder).
        assertTrue(thumbnailShowsPlaceholder(loaded = false, failed = true))
    }

    @Test
    fun `thumbnail loading indicator is honest loading versus failed`() {
        // Loading: a copy exists, nothing landed yet, not failed.
        assertTrue(
            thumbnailShowsLoadingIndicator(loaded = false, failed = false, hasCopy = true)
        )
        // Failed keeps the placeholder with NO spinner: it is done
        // trying, not still loading (vc244 slice B).
        assertFalse(
            thumbnailShowsLoadingIndicator(loaded = false, failed = true, hasCopy = true)
        )
        assertFalse(
            thumbnailShowsLoadingIndicator(loaded = true, failed = false, hasCopy = true)
        )
        // No copy at all: no fetch is running, so no spinner.
        assertFalse(
            thumbnailShowsLoadingIndicator(loaded = false, failed = false, hasCopy = false)
        )
    }

    @Test
    fun `paging append and search debounce tell loading`() {
        assertTrue(pagingAppendShowsLoading(appendLoading = true, itemCount = 50))
        assertFalse(pagingAppendShowsLoading(appendLoading = false, itemCount = 50))
        // Search: typing (debounce pending) already tells loading; a blank
        // query with no filters does not.
        assertTrue(searchShowsLoading(query = "abc", filtersActive = false, searching = false, debouncePending = true))
        assertTrue(searchShowsLoading(query = "abc", filtersActive = false, searching = true, debouncePending = false))
        assertFalse(searchShowsLoading(query = "", filtersActive = false, searching = false, debouncePending = true))
        assertTrue(searchShowsLoading(query = "", filtersActive = true, searching = false, debouncePending = true))
        assertFalse(searchShowsLoading(query = "abc", filtersActive = false, searching = false, debouncePending = false))
    }
}
