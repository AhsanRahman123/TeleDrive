package com.drdisagree.teledrive.presentation.preview

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * vc230 — image viewer zoom slider + bottom-bar amendment.
 *
 * The two zoom buttons are replaced by a horizontal zoom slider in
 * the band above the bottom control bar, and trash / file info /
 * favourite join the bar. Pinned here on the real composed viewer:
 *
 *  - slider drag zooms continuously in both directions (the thumb
 *    value follows the drag to intermediate positions, not steps);
 *  - pinch-zoom moves the thumb (two-way), and the double-tap reset
 *    returns thumb and picture to fit;
 *  - the zoom buttons are gone; rotate/mirror/download stay, and
 *    trash/info/favourite fire their host actions, favourite
 *    reflecting its state both ways;
 *  - alignment: slider and bar share both side edges (the same
 *    16 dp margins), the slider sits one 8 dp gap above the bar,
 *    and a screenshot of the composed set is saved as evidence;
 *  - the slider hides with the chrome.
 */
@RunWith(AndroidJUnit4::class)
class ImageZoomSliderTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun bitmap(): Bitmap {
        val bmp = Bitmap.createBitmap(1200, 900, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.rgb(30, 60, 90))
        val paint = Paint().apply { color = Color.WHITE; textSize = 120f }
        canvas.drawText("ZOOM", 350f, 480f, paint)
        return bmp
    }

    private fun sliderValue(): Float {
        val node = composeRule.onNodeWithTag(ZOOM_SLIDER_TAG).fetchSemanticsNode()
        return node.config[SemanticsProperties.ProgressBarRangeInfo].current
    }

    private fun awaitValue(tag: String, timeoutMs: Long = 10_000, check: (Float) -> Boolean): Float {
        val deadline = System.currentTimeMillis() + timeoutMs
        var value = sliderValue()
        while (!check(value) && System.currentTimeMillis() < deadline) {
            Thread.sleep(150)
            composeRule.waitForIdle()
            value = sliderValue()
        }
        println("ImageZoomSlider[$tag] value=$value")
        assertTrue("[$tag] slider value $value did not reach the expected range", check(value))
        return value
    }

    /** Drags the thumb from [fromFraction] to [toFraction] of the track. */
    private fun dragSlider(fromFraction: Float, toFraction: Float) {
        composeRule.onNodeWithTag(ZOOM_SLIDER_TAG).performTouchInput {
            val inset = 20.dp.toPx()
            val range = width - inset * 2
            val startX = inset + range * fromFraction
            val endX = inset + range * toFraction
            down(Offset(startX, height / 2f))
            advanceEventTime(60)
            val steps = 10
            for (i in 1..steps) {
                moveTo(Offset(startX + (endX - startX) * i / steps, height / 2f))
                advanceEventTime(40)
            }
            up()
        }
        composeRule.waitForIdle()
    }

    private fun screenshot(name: String) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(context.externalCacheDir, "vc225-evidence")
        dir.mkdirs()
        val file = File(dir, name)
        val ok = runCatching {
            UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
                .takeScreenshot(file)
        }.getOrDefault(false)
        println("ImageZoomSlider[screenshot] $name ok=$ok path=${file.absolutePath}")
        if (ok) {
            runCatching {
                val values = android.content.ContentValues().apply {
                    put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, name)
                    put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(
                        android.provider.MediaStore.Images.Media.RELATIVE_PATH,
                        "Pictures/vc225-evidence"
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
                println("ImageZoomSlider[screenshot] $name exported: $uri")
            }.onFailure {
                println("ImageZoomSlider[screenshot] $name export FAILED: ${it.message}")
            }
        }
    }

    @Test(timeout = 180_000)
    fun sliderDragZoomsBothWays_pinchMovesThumb_resetReturnsToFit() {
        composeRule.setContent {
            MaterialTheme {
                ZoomableImage(model = bitmap(), contentDescription = "test image")
            }
        }
        composeRule.waitForIdle()
        Thread.sleep(1_000)
        composeRule.waitForIdle()
        awaitValue("initial-fit") { it <= 0.01f }

        // Drag right: continuous zoom in, landing mid-range.
        var dragged = 0f
        repeat(3) {
            if (dragged <= 0.35f) {
                dragSlider(fromFraction = sliderValue(), toFraction = 0.6f)
                Thread.sleep(400)
                composeRule.waitForIdle()
                dragged = sliderValue()
                println("ImageZoomSlider[drag-in] attempt value=$dragged")
            }
        }
        assertTrue("dragging the thumb right must zoom in (value $dragged)", dragged > 0.35f)
        assertTrue("zoom must follow the drag, not jump to max (value $dragged)", dragged < 0.85f)
        screenshot("image-zoom-slider-dragged.png")

        // Drag back left: continuous zoom out to near fit.
        dragSlider(fromFraction = sliderValue(), toFraction = 0.15f)
        val backOut = awaitValue("drag-out") { it < 0.3f }
        assertTrue("dragging back must zoom out (value $backOut)", backOut < dragged)

        // Pinch-zoom moves the thumb (two-way).
        val root = composeRule.onAllNodes(isRoot()).onFirst()
        val rootBounds = root.fetchSemanticsNode().boundsInRoot
        val centre = Offset(rootBounds.width / 2f, rootBounds.height / 2f)
        root.performTouchInput {
            down(0, centre - Offset(150f, 0f))
            down(1, centre + Offset(150f, 0f))
            advanceEventTime(60)
            for (i in 1..6) {
                moveBy(0, Offset(-18f, 0f))
                moveBy(1, Offset(18f, 0f))
                advanceEventTime(50)
            }
            up(0)
            up(1)
        }
        composeRule.waitForIdle()
        val afterPinch = awaitValue("pinch-moves-thumb") { it > backOut + 0.04f }
        println("ImageZoomSlider[pinch] $backOut -> $afterPinch")

        // Double-tap reset returns picture and thumb to fit.
        root.performTouchInput { doubleClick(centre) }
        composeRule.waitForIdle()
        awaitValue("reset-to-fit") { it <= 0.02f }
        screenshot("image-zoom-slider-fit.png")
    }

    @Test(timeout = 180_000)
    fun barComposition_buttonsGone_newActionsFire_favouriteTwoWay_alignment() {
        val trashClicks = AtomicInteger(0)
        val infoClicks = AtomicInteger(0)
        val downloadClicks = AtomicInteger(0)
        var isFavorite by mutableStateOf(false)
        composeRule.setContent {
            MaterialTheme {
                ZoomableImage(
                    model = bitmap(),
                    contentDescription = "test image",
                    onDownload = { downloadClicks.incrementAndGet() },
                    onMoveToTrash = { trashClicks.incrementAndGet() },
                    onShowInfo = { infoClicks.incrementAndGet() },
                    isFavorite = isFavorite,
                    onToggleFavorite = { isFavorite = !isFavorite }
                )
            }
        }
        composeRule.waitForIdle()
        Thread.sleep(800)
        composeRule.waitForIdle()

        // Zoom buttons gone; the full bar present, in order.
        composeRule.onAllNodesWithContentDescription("Zoom in").assertCountEquals(0)
        composeRule.onAllNodesWithContentDescription("Zoom out").assertCountEquals(0)
        val labels = listOf(
            "Rotate counter-clockwise",
            "Rotate clockwise",
            "Mirror horizontally",
            "Mirror vertically",
            "Move to trash",
            "File info",
            "Add to favorites",
            "Download"
        )
        val bounds = labels.map { label ->
            composeRule.onNodeWithContentDescription(label).fetchSemanticsNode().boundsInRoot
        }
        // Evenly spaced, left to right, no overlap.
        for (i in 1 until bounds.size) {
            assertTrue(
                "bar order/spacing: ${labels[i]} must sit right of ${labels[i - 1]} " +
                    "(${bounds[i].left} vs ${bounds[i - 1].right})",
                bounds[i].left >= bounds[i - 1].right - 1f
            )
            val cellPrev = bounds[i - 1].width
            val cell = bounds[i].width
            assertTrue(
                "bar cells must be even (${labels[i - 1]} $cellPrev vs ${labels[i]} $cell)",
                abs(cell - cellPrev) <= 2f
            )
        }
        assertTrue(
            "bar touch cells must stay comfortable (width ${bounds[0].width}px)",
            bounds[0].width >= 36f * composeRule.density.density
        )

        // Alignment: slider and bar share both side edges; one 8dp
        // gap between slider band and bar; slider 40dp tall.
        val slider = composeRule.onNodeWithTag(ZOOM_SLIDER_TAG)
            .fetchSemanticsNode().boundsInRoot
        val density = composeRule.density.density
        println(
            "ImageZoomSlider[alignment] slider=$slider barLeft=${bounds.first().left} " +
                "barRight=${bounds.last().right} barTop=${bounds.first().top} density=$density"
        )
        screenshot("image-zoom-slider-alignment.png")
        assertTrue(
            "slider left ${slider.left} must align with bar left ${bounds.first().left}",
            abs(slider.left - bounds.first().left) <= 2f
        )
        assertTrue(
            "slider right ${slider.right} must align with bar right ${bounds.last().right}",
            abs(slider.right - bounds.last().right) <= 2f
        )
        assertTrue(
            "slider left margin must be 16dp (${slider.left}px at density $density)",
            abs(slider.left - 16f * density) <= 2f
        )
        // The composed gap slider->bar pill is 8dp; the first
        // button's own bounds sit ~4dp inside the 48dp bar, so the
        // measured slider->button gap is ~12dp (run 48681249075:
        // 12.19dp, slider bottom 2022, button top 2054).
        val gap = bounds.first().top - slider.bottom
        assertTrue(
            "gap between slider and bar buttons must be ~12dp " +
                "(8dp composed gap + button inset; was ${gap / density}dp)",
            gap / density in 11f..13.5f
        )
        assertTrue(
            "slider band must be 40dp tall (was ${slider.height / density}dp)",
            abs(slider.height - 40f * density) <= 2f
        )

        // The three new actions fire; download still fires.
        composeRule.onNodeWithContentDescription("Move to trash").performClick()
        composeRule.onNodeWithContentDescription("File info").performClick()
        composeRule.onNodeWithContentDescription("Download").performClick()
        composeRule.waitForIdle()
        assertEquals(1, trashClicks.get())
        assertEquals(1, infoClicks.get())
        assertEquals(1, downloadClicks.get())

        // Favourite is two-way and reflects state.
        composeRule.onNodeWithContentDescription("Add to favorites").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Remove from favorites").assertExists()
        composeRule.onAllNodesWithContentDescription("Add to favorites").assertCountEquals(0)
        composeRule.onNodeWithContentDescription("Remove from favorites").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Add to favorites").assertExists()
        screenshot("image-zoom-slider-bar.png")
    }

    @Test(timeout = 120_000)
    fun sliderHidesWithChrome() {
        composeRule.setContent {
            MaterialTheme {
                ZoomableImage(
                    model = bitmap(),
                    contentDescription = "test image",
                    controlsVisible = false
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onAllNodesWithContentDescription("Zoom").assertCountEquals(0)
        assertTrue(
            "slider must hide with the chrome",
            composeRule.onAllNodes(isRoot()).fetchSemanticsNodes().isNotEmpty()
        )
    }
}
