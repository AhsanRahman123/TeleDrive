package com.drdisagree.teledrive.presentation.preview

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import java.io.File
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * vc260 slice C — INSTRUMENTATION (device/emulator only; CI smoke
 * job): the document scroll chrome in the production host shape —
 * an opaque top bar (status band + 64dp bar) over a full-bleed
 * DocZoomSurface, go-to-top/bottom buttons registered into the
 * bar, the fraction scrollbar in the visible band, and the zoom
 * pill at the bottom. The document opens at the 70% total that
 * slid its top lines under the bar before this slice.
 *
 * Acceptance:
 *  - at open, offset.y == topInset (first line below the bar);
 *  - the scrollbar is composed in the visible band and dragging
 *    it down scrolls the document (offset.y drops), dragging it
 *    back up returns toward the top through the same clamp;
 *  - go-to-bottom lands on the bottom clamp bound and go-to-top
 *    returns exactly to the top inset.
 * Screenshots exported to Pictures/vc260-evidence.
 */
@RunWith(AndroidJUnit4::class)
class DocScrollChromeHostTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Volatile
    private var zoomState: DocZoomState? = null

    @Volatile
    private var topInsetPx: Float = 0f

    @Volatile
    private var bottomInsetPx: Float = 0f

    @Composable
    private fun DocHost() {
        MaterialTheme {
            val density = LocalDensity.current
            // Simulated status band (24dp) + the 64dp opaque bar.
            val topInset = with(density) { 88.dp.toPx() }
            val bottomInset = with(density) { 80.dp.toPx() }
            topInsetPx = topInset
            bottomInsetPx = bottomInset
            val state = rememberDocZoomState(key = "slice-c", baseScale = 0.7f)
            zoomState = state
            val scope = rememberCoroutineScope()
            var goToActions by remember { mutableStateOf<DocGoToActions?>(null) }
            val registrar = remember {
                docGoToRegistrar({ goToActions }, { goToActions = it })
            }
            val actions = remember(state, scope) {
                DocGoToActions(
                    goToTop = { state.goToTop(scope) },
                    goToBottom = { state.goToBottom(scope) }
                )
            }
            DisposableEffect(registrar, actions) {
                registrar.register(actions)
                onDispose { registrar.unregister(actions) }
            }
            Box(modifier = Modifier.fillMaxSize()) {
                DocZoomSurface(
                    state = state,
                    contentPadding = PaddingValues(
                        start = 52.dp, end = 52.dp, top = 8.dp, bottom = 16.dp
                    ),
                    topInsetPx = topInset,
                    bottomInsetPx = bottomInset
                ) {
                    Column {
                        Text(
                            text = (1..400).joinToString("\n") { "line $it of the document" },
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
                DocZoomButtons(
                    state = state,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(16.dp)
                )
                // The opaque host bar over the document.
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(88.dp)
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(top = 24.dp)
                        .testTag("doc-host-bar"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "document.txt",
                        modifier = Modifier.weight(1f).padding(start = 16.dp),
                        style = MaterialTheme.typography.titleMedium
                    )
                    goToActions?.let { DocGoToButtons(it) }
                }
            }
        }
    }

    private fun screenshot(name: String) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(context.externalCacheDir, "vc260-evidence")
        dir.mkdirs()
        val file = File(dir, name)
        val ok = runCatching {
            UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
                .takeScreenshot(file)
        }.getOrDefault(false)
        println("DocScrollChrome[screenshot] $name ok=$ok path=${file.absolutePath}")
        if (ok) {
            runCatching {
                val values = android.content.ContentValues().apply {
                    put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, name)
                    put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(
                        android.provider.MediaStore.Images.Media.RELATIVE_PATH,
                        "Pictures/vc260-evidence"
                    )
                    put(android.provider.MediaStore.Images.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(
                    android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    values
                )!!
                resolver.openOutputStream(uri)!!.use { out ->
                    file.inputStream().use { it.copyTo(out) }
                }
                values.clear()
                values.put(android.provider.MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                println("DocScrollChrome[screenshot] $name exported: $uri")
            }.onFailure {
                println("DocScrollChrome[screenshot] $name export FAILED: ${it.message}")
            }
        }
    }

    /**
     * Poll until the go-to animation lands on [expectedY]. The
     * animation is 13 delay(16ms) frames; on a loaded emulator
     * each delay overshoots far past 16ms (run 51490875565: still
     * mid-flight after a fixed 600ms sleep), so a fixed sleep
     * asserts the emulator's speed, not the landing. The exact
     * bound is still asserted, within a generous deadline.
     */
    private fun awaitOffsetY(state: DocZoomState, expectedY: Float) {
        val deadline = System.currentTimeMillis() + 15_000
        while (System.currentTimeMillis() < deadline) {
            // Drive the frame clock the go-to animation runs on;
            // waitForIdle alone can leave it parked mid-flight.
            composeRule.mainClock.advanceTimeBy(50)
            composeRule.waitForIdle()
            if (abs(state.offset.y - expectedY) < 2f) return
            Thread.sleep(50)
        }
        println(
            "DocScrollChrome[await] offset.y=${state.offset.y} " +
                "expected=$expectedY after deadline"
        )
    }

    @Test
    fun topLineBelowBar_scrollbarDrag_goToBottomAndTop() {
        composeRule.setContent { DocHost() }
        composeRule.waitForIdle()
        val state = zoomState!!
        // Open at 70% total: first line below the opaque bar.
        assertEquals(0.7f, state.totalScale, 0.001f)
        assertEquals(
            "offset.y at open must be the top inset",
            topInsetPx, state.offset.y, 1f
        )
        composeRule.onNodeWithTag("doc-scrollbar").assertIsDisplayed()
        screenshot("vc260-doc-top-70.png")

        // Drag the scrollbar thumb down: the document scrolls.
        val topOffsetY = state.offset.y
        composeRule.onNodeWithTag("doc-scrollbar").performTouchInput {
            swipeDown(startY = height * 0.1f, endY = height * 0.6f, durationMillis = 400)
        }
        composeRule.waitForIdle()
        assertTrue(
            "scrollbar drag must scroll (offset.y ${state.offset.y} < $topOffsetY)",
            state.offset.y < topOffsetY - 100f
        )
        screenshot("vc260-doc-scrollbar-drag.png")

        // Go to bottom: the bottom clamp bound exactly.
        val range = state.verticalOffsetRange()
        val preClickOffsetY = state.offset.y
        composeRule.onNodeWithContentDescription("Go to bottom")
            .assertIsDisplayed()
            .performClick()
        awaitOffsetY(state, range.start)
        assertTrue(
            "go-to-bottom offset.y ${state.offset.y} vs bound " +
                "${range.start} (pre-click $preClickOffsetY)",
            abs(state.offset.y - range.start) < 2f
        )
        screenshot("vc260-doc-bottom.png")

        // Go to top: back below the bar exactly.
        composeRule.onNodeWithContentDescription("Go to top").performClick()
        awaitOffsetY(state, topInsetPx)
        assertEquals(topInsetPx, state.offset.y, 2f)

        // Scrollbar drag back up from mid-document also clamps at
        // the top inset, never above it.
        composeRule.onNodeWithTag("doc-scrollbar").performTouchInput {
            swipeUp(startY = height * 0.5f, endY = height * 0.05f, durationMillis = 400)
        }
        composeRule.waitForIdle()
        assertTrue(
            "offset.y ${state.offset.y} must not pass top inset $topInsetPx",
            state.offset.y <= topInsetPx + 1f
        )
    }
}
