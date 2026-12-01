package com.drdisagree.teledrive.presentation.preview

import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.presentation.common.UiText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * vc189 Note 21 — the ViewModel seam of the switch-after-interaction crash,
 * in the [InZipRapidSwitchingTest] script style (diagnosis D-note21 (e).2).
 *
 * The crash itself is a WebView teardown property and CANNOT be proven at
 * this layer — D-note21 (a).2 proved the switch machinery interaction-blind
 * and guarded, and the fix (quiesce-then-destroy in `HtmlPreview.onRelease`)
 * deliberately does not touch this layer. This test exists to keep it that
 * way: publish an HTML entry, step to a second HTML entry, step BACK to the
 * first, then out to a plain-text entry, asserting the published preview,
 * position and entry index are exact at every settle and that no
 * step-failure resync fires. If a future "fix" for the crash starts
 * repairing the wrong layer, this script breaks.
 *
 * The WebView-side half (tick a real checkbox, remove the composable, no
 * crash, ticks restored on return) is the instrumentation test
 * `HtmlPreviewTeardownTest` in androidTest — host tests cannot drive a
 * WebView.
 */
class InZipHtmlSwitchingTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val mainDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(mainDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    // A checklist-shaped page: the interaction surface (checkbox + inline
    // script + localStorage) is inert data at this layer, but the document
    // must reach the viewer byte-exact so the WebView gets the real page.
    private fun checklist(marker: String) = """
        <!DOCTYPE html><html><head><meta charset="utf-8"><title>$marker</title></head>
        <body><h1>$marker</h1>
        <label><input type="checkbox" id="item-1" onchange="toggleItem(this)"> Item 1</label>
        <script>
        function toggleItem(box) {
          try {
            var state = JSON.parse(localStorage.getItem('checklist') || '{}');
            state[box.id] = box.checked;
            localStorage.setItem('checklist', JSON.stringify(state));
          } catch (e) {}
        }
        </script></body></html>
    """.trimIndent().toByteArray(Charsets.UTF_8)

    private val notes = "plain zip notes".toByteArray(Charsets.UTF_8)

    private fun PreviewUiState.settledHtml(position: Int, marker: String): Boolean {
        val preview = archivePreview as? ArchiveEntryPreview.Text ?: return false
        return archivePreviewPosition == position &&
            !archivePreviewLoading &&
            preview.entryIndex == position &&
            preview.isHtml &&
            preview.text.contains(marker)
    }

    @Test
    fun `html to html to back and out to text publishes the exact entry at every settle`() =
        runVmTest {
            val zipBytes = buildZipBytes(
                listOf(
                    "a-first.html" to checklist("FIRST-CHECKLIST"),
                    "b-second.html" to checklist("SECOND-CHECKLIST"),
                    "c-notes.txt" to notes
                )
            )
            val zipFile = previewDriveFile(
                id = "zip-html",
                name = "checklists.zip",
                mimeType = "application/zip",
                category = FileCategory.ARCHIVE,
                sizeBytes = zipBytes.size.toLong()
            )
            val viewModel = buildPreviewViewModel(
                file = zipFile,
                rootDir = folder.newFolder(),
                telegramBytes = zipBytes
            )
            val plainMessages = mutableListOf<String>()
            val messageJob: Job = launch {
                viewModel.messages.collect {
                    if (it is UiText.Plain) plainMessages += it.value
                }
            }
            val contentJob: Job = launch { viewModel.contentFor(zipFile).collect {} }
            try {
                awaitPreviewCondition("archive listing is stored") {
                    viewModel.uiState.value.archiveListings["zip-html"]?.size == 3
                }
                val resyncsAtStart = viewModel.uiState.value.archivePreviewResyncCount

                // Open the first checklist (the deliberate tap path).
                viewModel.onArchiveEntryTap(zipFile, 0)
                awaitPreviewCondition("first html entry published") {
                    viewModel.uiState.value.settledHtml(0, "FIRST-CHECKLIST")
                }

                // Switch to the second checklist — the switch the field crash
                // happens on, after the user has ticked boxes in the first.
                viewModel.onArchivePreviewPageSelected(1)
                awaitPreviewCondition("second html entry published") {
                    viewModel.uiState.value.settledHtml(1, "SECOND-CHECKLIST")
                }

                // Back to the first: a FRESH publish of entry 0 (the pager
                // destroys and recreates its WebView; the VM must hand it the
                // first document again, byte-exact, not the second's).
                viewModel.onArchivePreviewPageSelected(0)
                awaitPreviewCondition("first html entry re-published on return") {
                    viewModel.uiState.value.settledHtml(0, "FIRST-CHECKLIST")
                }
                val returned = viewModel.uiState.value.archivePreview as ArchiveEntryPreview.Text
                assertEquals(
                    "returned entry must carry the first document exactly",
                    String(checklist("FIRST-CHECKLIST"), Charsets.UTF_8),
                    returned.text
                )
                assertFalse("html entries never truncate at this size", returned.truncated)

                // Out to a plain-text entry: the HTML branch must hand over
                // cleanly to the text branch at the exact position.
                viewModel.onArchivePreviewPageSelected(2)
                awaitPreviewCondition("text entry published after html") {
                    val state = viewModel.uiState.value
                    val preview = state.archivePreview as? ArchiveEntryPreview.Text
                    state.archivePreviewPosition == 2 &&
                        !state.archivePreviewLoading &&
                        preview?.entryIndex == 2 &&
                        preview?.isHtml == false &&
                        preview?.text?.contains("plain zip notes") == true
                }

                assertEquals(
                    "no step-failure resync may fire on any html switch",
                    resyncsAtStart,
                    viewModel.uiState.value.archivePreviewResyncCount
                )
                assertEquals(
                    "no failure messages at all: $plainMessages",
                    emptyList<String>(),
                    plainMessages
                )
            } finally {
                messageJob.cancel()
                contentJob.cancel()
            }
        }
}
