package com.drdisagree.teledrive.presentation.preview

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/**
 * vc228 — the PDF swipe lock, proven on a real pager.
 *
 * Pranto's vc227 phone recording: the new selection worked, but a
 * sideways handle drag's horizontal drift leaked to the Files pager
 * and slid the view toward the neighbouring file mid-selection. His
 * order: PDF gets the HTML treatment — no swipe-switching while a PDF
 * is showing; files change only via the ‹ › side arrows.
 *
 * The production chain is three links, each pinned where it lives:
 *  1. [pagerUserScrollEnabled] returns false for a settled
 *     [PreviewContent.Pdf] — pinned by the PagerUserScrollEnabledTest
 *     unit tests (both the Files and the in-zip predicates).
 *  2. PreviewScreen passes that value straight into its
 *     HorizontalPager's `userScrollEnabled` (code-read; the screen
 *     itself needs the full app graph and is not composed here, the
 *     same reason PagerHeaderLayoutTest composes the extracted bar).
 *  3. THIS test: a real HorizontalPager fed the production predicate's
 *     value for a settled PDF page does not advance under a full
 *     horizontal swipe, while the side arrows — wired through the
 *     exact [viewerStepTarget] + `animateScrollToPage` step
 *     PreviewScreen's own step handler uses — still switch files in
 *     both directions (programmatic scroll is not gated by
 *     `userScrollEnabled`; that is the vc188 HTML design premise).
 *
 * The control test at the bottom runs the identical harness with a
 * settled image page: the same swipe DOES advance, proving the
 * swipe in the locked test is a genuine pager swipe and the lock —
 * not a dead harness — is what held the PDF page in place.
 */
class PdfPagerSwipeLockTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private companion object {
        const val PAGER_TAG = "vc228-pager"
        const val PAGE_COUNT = 3
    }

    /**
     * A [PAGE_COUNT]-page pager whose scroll flag is the production
     * [pagerUserScrollEnabled] of [settledContent], with the side
     * arrows stepping it exactly as PreviewScreen's stepViewerPage
     * does. Page bodies are inert boxes: with no nested scrollable
     * child, a swipe on the pager can only be answered by the pager
     * itself, so the flag's effect is isolated.
     */
    @Composable
    private fun PagerHost(settledContent: PreviewContent, pagerState: PagerState) {
        val scope = rememberCoroutineScope()
        MaterialTheme {
            Box(modifier = Modifier.fillMaxSize()) {
                HorizontalPager(
                    state = pagerState,
                    beyondViewportPageCount = 0,
                    userScrollEnabled = pagerUserScrollEnabled(settledContent),
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag(PAGER_TAG)
                ) { page ->
                    Box(modifier = Modifier.fillMaxSize()) {
                        Text("page-$page")
                    }
                }
                ViewerSideArrows(
                    visible = true,
                    hasPrevious = viewerHasPreviousFile(pagerState.currentPage),
                    hasNext = viewerHasNextFile(pagerState.currentPage, PAGE_COUNT),
                    onPrevious = {
                        viewerStepTarget(pagerState.currentPage, PAGE_COUNT, -1)
                            ?.let { target ->
                                scope.launch { pagerState.animateScrollToPage(target) }
                            }
                    },
                    onNext = {
                        viewerStepTarget(pagerState.currentPage, PAGE_COUNT, +1)
                            ?.let { target ->
                                scope.launch { pagerState.animateScrollToPage(target) }
                            }
                    }
                )
            }
        }
    }

    private fun setUpPager(settledContent: PreviewContent): () -> Int {
        var state: PagerState? = null
        composeRule.setContent {
            val pagerState = rememberPagerState(pageCount = { PAGE_COUNT })
            state = pagerState
            PagerHost(settledContent = settledContent, pagerState = pagerState)
        }
        composeRule.waitForIdle()
        return { state!!.currentPage }
    }

    @Test(timeout = 120_000)
    fun pdfPage_swipeDoesNotAdvance_andSideArrowsStillSwitch() {
        val currentPage = setUpPager(PreviewContent.Pdf(path = "/tmp/a.pdf"))
        assertEquals(0, currentPage())

        // A full horizontal swipe — the gesture that stole Pranto's
        // selection drags — must not move the pager off the PDF.
        composeRule.onNodeWithTag(PAGER_TAG).performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        assertEquals(
            "a swipe must not advance the pager while a PDF is settled",
            0,
            currentPage()
        )
        // Twice, so a single swallowed gesture cannot fake the result.
        composeRule.onNodeWithTag(PAGER_TAG).performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        assertEquals(0, currentPage())

        // The › side arrow still switches files (programmatic step,
        // not gated by the scroll flag).
        composeRule.onNodeWithContentDescription("Next file").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) { currentPage() == 1 }
        assertEquals(1, currentPage())

        // And ‹ steps back.
        composeRule.onNodeWithContentDescription("Previous file").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) { currentPage() == 0 }
        assertEquals(0, currentPage())
    }

    @Test(timeout = 120_000)
    fun nonPdfPage_swipeStillAdvances_control() {
        // Control: identical harness, settled image page (swipe stays
        // enabled for images; plain text locked too in vc237 for doc
        // zoom pan/selection, so it can no longer be the control).
        // The same swipe must advance, proving the locked test's
        // swipe was real.
        val currentPage = setUpPager(
            PreviewContent.Image(model = "cover.jpg")
        )
        assertEquals(0, currentPage())
        composeRule.onNodeWithTag(PAGER_TAG).performTouchInput { swipeLeft() }
        composeRule.waitUntil(timeoutMillis = 5_000) { currentPage() == 1 }
        assertEquals(1, currentPage())
    }
}
