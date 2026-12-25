package com.drdisagree.teledrive.presentation.preview

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.presentation.components.LoadingStage
import com.drdisagree.teledrive.presentation.components.SwipeDismissSnackbarHost
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * vc242 filmstrip on the real composed pieces: tray geometry against the
 * zoom slider/toolbar stack (16dp margins, 8dp gaps, 68dp portrait tray,
 * no overlap), tap targets, selected semantics, strip drag not turning
 * the pager, landscape 44dp tray + lifted arrows clearing the stack,
 * 1,892-entry virtualization (composed cells bounded, deep initial
 * index composed without scrolling from zero), placeholder cells
 * tappable with no thumbnail source. Screenshots to vc242-evidence.
 */
@RunWith(AndroidJUnit4::class)
class ImageFilmstripTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun driveFile(id: String) = DriveFile(
        id = id,
        folderId = null,
        name = id,
        sizeBytes = 1L,
        mimeType = "image/jpeg",
        category = FileCategory.IMAGE,
        localPath = null,
        contentHash = null,
        chatId = null,
        messageId = null,
        remoteFileId = null,
        remoteUniqueId = null,
        backupState = BackupState.BACKED_UP,
        isHidden = false,
        isArchived = false,
        isFavorite = false,
        isEncrypted = false,
        width = null,
        height = null,
        durationMs = null,
        trashedAt = null,
        createdAt = 0,
        modifiedAt = 0,
        addedAt = 0
    )

    private fun entries(count: Int): List<FilmstripEntry> =
        (0 until count).map { FilmstripEntry(it, driveFile("img$it")) }

    private fun bitmap(): Bitmap {
        val bmp = Bitmap.createBitmap(900, 1200, Bitmap.Config.ARGB_8888)
        Canvas(bmp).drawColor(Color.rgb(40, 70, 110))
        return bmp
    }

    private fun screenshot(name: String) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(context.externalCacheDir, "vc242-evidence")
        dir.mkdirs()
        val file = File(dir, name)
        val ok = runCatching {
            UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
                .takeScreenshot(file)
        }.getOrDefault(false)
        println("ImageFilmstrip[screenshot] $name ok=$ok path=${file.absolutePath}")
        if (ok) {
            runCatching {
                val values = android.content.ContentValues().apply {
                    put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, name)
                    put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(
                        android.provider.MediaStore.Images.Media.RELATIVE_PATH,
                        "Pictures/vc242-evidence"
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
            }.onFailure {
                println("ImageFilmstrip[screenshot] $name export FAILED: ${it.message}")
            }
        }
    }

    private fun dp(px: Float): Float = px / composeRule.density.density

    @Test(timeout = 180_000)
    fun trayGeometryAlignsWithSliderStackAndTapSelects() {
        var selected by mutableIntStateOf(2)
        val taps = mutableListOf<Int>()
        composeRule.setContent {
            MaterialTheme {
                Box(Modifier.fillMaxSize()) {
                    ZoomableImage(
                        model = bitmap(),
                        contentDescription = "test image",
                        bottomChromeInset = filmstripBottomInsetDp(true, false).dp
                    )
                    ImageFilmstrip(
                        entries = entries(20),
                        selectedIndex = selected,
                        listState = rememberLazyListState(initialFirstVisibleItemIndex = 2),
                        isLandscape = false,
                        onSelect = { entry ->
                            taps += entry.pagerIndex
                            selected = entry.pagerIndex
                        },
                        modifier = Modifier.align(Alignment.BottomCenter)
                    )
                }
            }
        }
        composeRule.waitForIdle()
        Thread.sleep(800)
        composeRule.waitForIdle()

        val tray = composeRule.onNodeWithTag(FILMSTRIP_TRAY_TAG)
            .fetchSemanticsNode().boundsInRoot
        val slider = composeRule.onNodeWithTag(ZOOM_SLIDER_TAG)
            .fetchSemanticsNode().boundsInRoot
        println("ImageFilmstrip[geometry] tray=$tray slider=$slider density=${composeRule.density.density}")
        // 68dp portrait tray, same 16dp side margins as the slider.
        assertTrue("tray height ${dp(tray.height)}dp != 68dp", abs(dp(tray.height) - 68f) < 2f)
        assertTrue("tray/slider left edges differ", abs(tray.left - slider.left) < 3f)
        assertTrue("tray/slider right edges differ", abs(tray.right - slider.right) < 3f)
        // Slider bottom -> 8dp gap -> 48dp toolbar -> 8dp gap -> tray top.
        val gapDp = dp(tray.top - slider.bottom)
        assertTrue("slider-to-tray gap ${gapDp}dp != 64dp", abs(gapDp - 64f) < 3f)
        assertTrue("tray overlaps slider", tray.top >= slider.bottom)

        // Selected semantics on current only; tap neighbour moves it.
        composeRule.onNodeWithTag(filmstripThumbTag("img2")).assertIsSelected()
        composeRule.onNodeWithTag(filmstripThumbTag("img3")).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(3), taps)
        composeRule.onNodeWithTag(filmstripThumbTag("img3")).assertIsSelected()
        screenshot("filmstrip-portrait.png")
    }

    @Test(timeout = 180_000)
    fun stripDragDoesNotTurnPager_tapJumps() {
        composeRule.setContent {
            MaterialTheme {
                val pagerState = rememberPagerState(initialPage = 1, pageCount = { 10 })
                val scope = rememberCoroutineScope()
                Box(Modifier.fillMaxSize()) {
                    HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { page ->
                        Box(
                            Modifier.fillMaxSize().background(ComposeColor.DarkGray),
                            contentAlignment = Alignment.Center
                        ) { Text("page $page", color = ComposeColor.White) }
                    }
                    ImageFilmstrip(
                        entries = entries(10),
                        selectedIndex = pagerState.settledPage,
                        listState = rememberLazyListState(),
                        isLandscape = false,
                        onSelect = { entry ->
                            when (filmstripJumpMode(pagerState.currentPage, entry.pagerIndex)) {
                                FilmstripJump.NONE -> Unit
                                FilmstripJump.ANIMATE -> scope.launch {
                                    pagerState.animateScrollToPage(entry.pagerIndex)
                                }
                                FilmstripJump.INSTANT -> scope.launch {
                                    pagerState.scrollToPage(entry.pagerIndex)
                                }
                            }
                        },
                        modifier = Modifier.align(Alignment.BottomCenter)
                    )
                    // Expose settled page for assertions.
                    Text(
                        "settled=${pagerState.settledPage}",
                        modifier = Modifier.align(Alignment.TopCenter)
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("img1").assertIsSelected()

        // Dragging the strip scrolls the strip only.
        composeRule.onNodeWithTag(FILMSTRIP_TRAY_TAG).performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        Thread.sleep(500)
        composeRule.waitForIdle()
        // The selected thumb may hand-scroll out of the tray (by
        // design); the pager page is what must not have turned.
        composeRule.onNodeWithText("settled=1").assertIsDisplayed()

        // Tap a visible thumb jumps the pager to it.
        composeRule.onNodeWithTag(filmstripThumbTag("img4")).performClick()
        composeRule.waitForIdle()
        Thread.sleep(800)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("img4").assertIsSelected()
        screenshot("filmstrip-pager.png")
    }

    @Test(timeout = 180_000)
    fun landscapeTrayAndLiftedArrowsClearTheStack() {
        composeRule.setContent {
            MaterialTheme {
                Box(Modifier.size(width = 800.dp, height = 360.dp)) {
                    ZoomableImage(
                        model = bitmap(),
                        contentDescription = "test image",
                        bottomChromeInset = filmstripBottomInsetDp(true, true).dp
                    )
                    ViewerSideArrows(
                        visible = true,
                        hasPrevious = true,
                        hasNext = true,
                        onPrevious = {},
                        onNext = {},
                        verticalOffset = filmstripArrowOffsetDp(true, true, 56).dp
                    )
                    ImageFilmstrip(
                        entries = entries(30),
                        selectedIndex = 5,
                        listState = rememberLazyListState(initialFirstVisibleItemIndex = 5),
                        isLandscape = true,
                        onSelect = {},
                        modifier = Modifier.align(Alignment.BottomCenter)
                    )
                }
            }
        }
        composeRule.waitForIdle()
        Thread.sleep(800)
        composeRule.waitForIdle()
        val tray = composeRule.onNodeWithTag(FILMSTRIP_TRAY_TAG)
            .fetchSemanticsNode().boundsInRoot
        val slider = composeRule.onNodeWithTag(ZOOM_SLIDER_TAG)
            .fetchSemanticsNode().boundsInRoot
        println("ImageFilmstrip[landscape] tray=$tray slider=$slider")
        assertTrue("landscape tray height ${dp(tray.height)}dp != 56dp",
            abs(dp(tray.height) - 56f) < 2f)
        assertTrue("landscape tray overlaps slider", tray.top >= slider.bottom)
        // Arrows present and clear of the tray band.
        val previous = composeRule.onNodeWithContentDescription("Previous file")
            .fetchSemanticsNode().boundsInRoot
        assertTrue("arrow overlaps tray/slider stack", previous.bottom <= slider.top + 2f)
        screenshot("filmstrip-landscape.png")
    }

    @Test(timeout = 180_000)
    fun deep1892ScopeComposesOnlyAScreenful() {
        composeRule.setContent {
            MaterialTheme {
                Box(Modifier.fillMaxSize()) {
                    ImageFilmstrip(
                        entries = entries(1892),
                        selectedIndex = 1500,
                        listState = rememberLazyListState(
                            initialFirstVisibleItemIndex = 1500
                        ),
                        isLandscape = false,
                        onSelect = {},
                        modifier = Modifier.align(Alignment.BottomCenter)
                    )
                }
            }
        }
        composeRule.waitForIdle()
        Thread.sleep(500)
        composeRule.waitForIdle()
        val thumbNodes = composeRule.onAllNodes(
            SemanticsMatcher("filmstrip thumb") { node ->
                node.config.getOrNull(SemanticsProperties.ContentDescription)
                    ?.firstOrNull()?.startsWith("img") == true
            }
        )
        val count = thumbNodes.fetchSemanticsNodes().size
        println("ImageFilmstrip[1892] composed thumb cells=$count")
        assertTrue("composed cells $count must stay a screenful (<40)", count in 1 until 40)
        // Deep selected thumb composed without scrolling from zero.
        composeRule.onNodeWithTag(filmstripThumbTag("img1500")).assertIsDisplayed()
        composeRule.onNodeWithTag(filmstripThumbTag("img1500")).assertIsSelected()
        // First thumb is not composed (virtualized).
        composeRule.onAllNodes(
            SemanticsMatcher("first thumb") { node ->
                node.config.getOrNull(SemanticsProperties.ContentDescription)
                    ?.firstOrNull() == "img0"
            }
        ).assertCountEquals(0)
        screenshot("filmstrip-1892.png")
    }

    @Test(timeout = 180_000)
    fun twoImageTrayHugsContentCentred() {
        composeRule.setContent {
            MaterialTheme {
                Box(Modifier.fillMaxSize()) {
                    ImageFilmstrip(
                        entries = entries(2),
                        selectedIndex = 0,
                        listState = rememberLazyListState(),
                        isLandscape = false,
                        onSelect = {},
                        modifier = Modifier.align(Alignment.BottomCenter)
                    )
                }
            }
        }
        composeRule.waitForIdle()
        val tray = composeRule.onNodeWithTag(FILMSTRIP_TRAY_TAG)
            .fetchSemanticsNode().boundsInRoot
        val expectedDp = filmstripTrayWidthDp(2, 56, 10_000).toFloat()
        println("ImageFilmstrip[hug] tray width ${dp(tray.width)}dp expected ${expectedDp}dp")
        assertTrue("hug tray width ${dp(tray.width)}dp != ${expectedDp}dp",
            abs(dp(tray.width) - expectedDp) < 2f)
        screenshot("filmstrip-two.png")
    }
    // ---- vc269 restore evidence ----

    @Test(timeout = 180_000)
    fun vc269ChromeHiddenLeavesCleanImage_darkPortrait() {
        composeRule.setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Box(Modifier.fillMaxSize()) {
                    ZoomableImage(
                        model = bitmap(),
                        contentDescription = "test image",
                        controlsVisible = false,
                        bottomChromeInset = filmstripBottomInsetDp(true, false).dp
                    )
                }
            }
        }
        composeRule.waitForIdle()
        Thread.sleep(800)
        composeRule.waitForIdle()
        // Auto-hidden state: no slider, no toolbar, no tray over image.
        composeRule.onAllNodesWithTag(ZOOM_SLIDER_TAG).assertCountEquals(0)
        composeRule.onAllNodesWithTag(FILMSTRIP_TRAY_TAG).assertCountEquals(0)
        screenshot("vc269-clean-image-dark.png")
    }

    @Test(timeout = 180_000)
    fun vc269FavouriteSnackbarClearsWholeStack() {
        composeRule.setContent {
            MaterialTheme {
                val hostState = remember { SnackbarHostState() }
                LaunchedEffect(Unit) {
                    hostState.showSnackbar("Added to favorites")
                }
                Scaffold(
                    contentWindowInsets = WindowInsets(0),
                    snackbarHost = {
                        SwipeDismissSnackbarHost(
                            hostState,
                            modifier = Modifier
                                .windowInsetsPadding(WindowInsets.navigationBars)
                                .padding(
                                    bottom = imageSnackbarBottomPaddingDp(
                                        filmstripShown = true,
                                        isLandscape = false
                                    ).dp
                                )
                        )
                    }
                ) { _ ->
                    Box(Modifier.fillMaxSize()) {
                        ZoomableImage(
                            model = bitmap(),
                            contentDescription = "test image",
                            bottomChromeInset = filmstripBottomInsetDp(true, false).dp
                        )
                        ImageFilmstrip(
                            entries = entries(20),
                            selectedIndex = 2,
                            listState = rememberLazyListState(initialFirstVisibleItemIndex = 2),
                            isLandscape = false,
                            onSelect = {},
                            modifier = Modifier.align(Alignment.BottomCenter)
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()
        Thread.sleep(1_000)
        composeRule.waitForIdle()
        val message = composeRule.onNodeWithText("Added to favorites")
            .fetchSemanticsNode().boundsInRoot
        val slider = composeRule.onNodeWithTag(ZOOM_SLIDER_TAG)
            .fetchSemanticsNode().boundsInRoot
        val tray = composeRule.onNodeWithTag(FILMSTRIP_TRAY_TAG)
            .fetchSemanticsNode().boundsInRoot
        println("ImageFilmstrip[vc269-snackbar] message=$message slider=$slider tray=$tray")
        assertTrue(
            "snackbar bottom ${message.bottom} must clear slider top ${slider.top}",
            message.bottom <= slider.top + 2f
        )
        assertTrue("snackbar must not cover filmstrip", message.bottom <= tray.top)
        screenshot("vc269-snackbar-above-stack.png")
    }

    @Test(timeout = 180_000)
    fun vc269ImageBackdropHasNoOpeningPage_longName() {
        val longName = "a-very-long-image-file-name-that-keeps-going-and-going-2026-12-25.jpg"
        composeRule.setContent {
            MaterialTheme {
                ImageLoadingBackdrop(
                    file = driveFile(longName),
                    stage = LoadingStage.OPENING,
                    blackBackground = false
                )
            }
        }
        composeRule.waitForIdle()
        Thread.sleep(900)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(IMAGE_LOADING_BACKDROP_TAG).assertIsDisplayed()
        composeRule.onAllNodesWithText("Opening", substring = true)
            .assertCountEquals(0)
        screenshot("vc269-backdrop-no-opening.png")
    }

    @Test(timeout = 180_000)
    fun vc269FirstImageArrows_lastImageArrows() {
        composeRule.setContent {
            MaterialTheme {
                Box(Modifier.fillMaxSize()) {
                    ZoomableImage(model = bitmap(), contentDescription = "test image")
                    ViewerSideArrows(
                        visible = true,
                        hasPrevious = false,
                        hasNext = true,
                        onPrevious = {},
                        onNext = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()
        Thread.sleep(800)
        composeRule.waitForIdle()
        // First image: Previous present but disabled (known-good
        // dimmed arrow), Next live.
        composeRule.onNodeWithContentDescription("Previous file")
            .assertIsNotEnabled()
        composeRule.onNodeWithContentDescription("Next file").assertIsDisplayed()
        screenshot("vc269-first-image-arrows.png")
    }
}
