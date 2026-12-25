package com.drdisagree.teledrive.presentation.transfers

import android.content.ContentValues
import android.graphics.Bitmap
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.platform.app.InstrumentationRegistry
import com.drdisagree.teledrive.presentation.platform.TransferWidgetStyle
import java.io.File
import java.io.FileOutputStream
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
 * vc264 screenshot matrix, rendered on the emulator at phone
 * width (360dp portrait, 800x360 landscape) over a fake list
 * with the bottom nav pill and + button drawn in, so overlap
 * or clipping is visible in the PNGs themselves. Saved to
 * Pictures/vc264-evidence for CI to pull.
 */
class TransferWidgetEvidenceTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val folder = TemporaryFolder()

    private data class Scene(
        val name: String,
        val style: TransferWidgetStyle,
        val summary: TransferBubbleSummary,
        val hidden: Boolean = false,
        val dark: Boolean = false,
        val landscape: Boolean = false,
        val viewerOpen: Boolean = false
    )

    private fun summary(
        running: Int = 0,
        queued: Int = 0,
        paused: Int = 0,
        failed: Int = 0,
        upDone: Int = 0,
        upLeft: Int = 0,
        downDone: Int = 0,
        downLeft: Int = 0,
        upSpeed: Long = 0,
        downSpeed: Long = 0,
        stageLabel: String? = null
    ): TransferBubbleSummary {
        val counts = TransferProgressCounts(
            uploading = TransferDirectionCounts(upDone, upLeft),
            downloading = TransferDirectionCounts(downDone, downLeft)
        )
        return TransferBubbleSummary(
            hasUnfinishedWork = running + queued + paused > 0,
            counts = counts,
            overallProgress = counts.overall.progress,
            uploadingActive = if (upLeft > 0) running else 0,
            uploadingSpeedBytesPerSecond = upSpeed,
            uploadingTransferredBytes = 0L,
            uploadingTotalBytes = 0L,
            downloadingActive = if (downLeft > 0) running else 0,
            downloadingSpeedBytesPerSecond = downSpeed,
            downloadingTransferredBytes = 0L,
            downloadingTotalBytes = 0L,
            queuedCount = queued,
            pausedCount = paused,
            uploadedTotalBytes = 0L,
            downloadedTotalBytes = 0L,
            anyRunning = running > 0,
            anyQueued = queued > 0,
            runningCount = running,
            failedCount = failed,
            stageLabel = stageLabel
        )
    }

    @Test
    fun captureWidgetMatrix() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dataStore = PreferenceDataStoreFactory.createWithPath(
            scope = scope,
            produceFile = {
                File(folder.root, "evidence.preferences_pb").toOkioPath()
            }
        )
        val store = AndroidTransferBubbleStore(dataStore, scope)
        runBlocking {
            withTimeout(5_000) { store.loaded.first { it } }
        }
        val idle = summary()
        val uploading = summary(
            running = 6, queued = 119, upDone = 12, upLeft = 119,
            upSpeed = 8_400_000
        )
        val downloading = summary(
            running = 3, queued = 40, downDone = 57, downLeft = 43,
            downSpeed = 12_000_000
        )
        val both = summary(
            running = 8, queued = 1234, upDone = 62, upLeft = 26,
            downDone = 9, downLeft = 41,
            upSpeed = 5_200_000, downSpeed = 9_800_000
        )
        val paused = summary(paused = 4, upDone = 20, upLeft = 4)
        val failed = summary(failed = 2)
        // Large counts must fit-scale inside the ring, whole.
        val pausedLarge = summary(paused = 1000, upDone = 20, upLeft = 1000)
        val failedLarge = summary(failed = 1000)
        // Stage word leads, exact counts follow.
        val stripStage = summary(
            running = 2, queued = 119, upDone = 12, upLeft = 119,
            stageLabel = "Preparing…"
        )
        val scenes = listOf(
            Scene("bubble-idle-tick", TransferWidgetStyle.BUBBLE, idle),
            Scene("bubble-uploading", TransferWidgetStyle.BUBBLE, uploading),
            Scene("bubble-downloading", TransferWidgetStyle.BUBBLE, downloading),
            Scene("bubble-both-badge-1242", TransferWidgetStyle.BUBBLE, both),
            Scene("bubble-paused", TransferWidgetStyle.BUBBLE, paused),
            Scene("bubble-failed", TransferWidgetStyle.BUBBLE, failed),
            Scene(
                "bubble-paused-1000", TransferWidgetStyle.BUBBLE, pausedLarge
            ),
            Scene(
                "bubble-failed-1000", TransferWidgetStyle.BUBBLE, failedLarge
            ),
            Scene(
                "bubble-hidden-show", TransferWidgetStyle.BUBBLE, uploading,
                hidden = true
            ),
            Scene(
                "bubble-uploading-dark", TransferWidgetStyle.BUBBLE, uploading,
                dark = true
            ),
            Scene(
                "bubble-landscape", TransferWidgetStyle.BUBBLE, uploading,
                landscape = true
            ),
            Scene(
                "bubble-viewer-open-absent", TransferWidgetStyle.BUBBLE,
                uploading, viewerOpen = true
            ),
            Scene("strip-idle", TransferWidgetStyle.BOTTOM_STRIP, idle),
            Scene("strip-uploading", TransferWidgetStyle.BOTTOM_STRIP, uploading),
            Scene(
                "strip-downloading", TransferWidgetStyle.BOTTOM_STRIP,
                downloading
            ),
            Scene("strip-both", TransferWidgetStyle.BOTTOM_STRIP, both),
            Scene("strip-stage", TransferWidgetStyle.BOTTOM_STRIP, stripStage),
            Scene("strip-paused", TransferWidgetStyle.BOTTOM_STRIP, paused),
            Scene("strip-failed", TransferWidgetStyle.BOTTOM_STRIP, failed),
            Scene(
                "strip-hidden-show", TransferWidgetStyle.BOTTOM_STRIP,
                uploading, hidden = true
            ),
            Scene(
                "strip-uploading-dark", TransferWidgetStyle.BOTTOM_STRIP,
                uploading, dark = true
            ),
            Scene(
                "strip-landscape", TransferWidgetStyle.BOTTOM_STRIP, uploading,
                landscape = true
            )
        )
        val portraitScenes = scenes.filter { !it.landscape }
        var scene by mutableStateOf(portraitScenes.first())
        composeRule.setContent {
            MaterialTheme(
                colorScheme = if (scene.dark) {
                    darkColorScheme()
                } else {
                    lightColorScheme()
                }
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.background,
                    modifier = Modifier.fillMaxSize()
                ) {
                    Box(Modifier.fillMaxSize()) {
                        FakeListWithChrome(viewerOpen = scene.viewerOpen)
                        TransferWidgetShell(
                            store = store,
                            summary = scene.summary,
                            mediaViewerOpen = scene.viewerOpen,
                            onOpenTransfers = {}
                        )
                    }
                }
            }
        }
        for (next in portraitScenes) {
            store.setWidgetStyle(next.style)
            store.setHidden(next.hidden)
            // Park the bubble at its default dock for every shot.
            store.savePosition(280f, 420f)
            scene = next
            composeRule.waitForIdle()
            Thread.sleep(150)
            saveEvidenceScreenshot("${next.name}.png")
        }
    }


    @Test
    fun captureShowPillTravel() {
        // Strip style hidden: the pill seeds centred (relative
        // position of the centred strip) and drags by its own
        // size to both screen edges — before the fix it was
        // clamped by the 328dp strip width and barely moved.
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dataStore = PreferenceDataStoreFactory.createWithPath(
            scope = scope,
            produceFile = {
                File(folder.root, "pill.preferences_pb").toOkioPath()
            }
        )
        val store = AndroidTransferBubbleStore(dataStore, scope)
        runBlocking {
            withTimeout(5_000) { store.loaded.first { it } }
        }
        store.setWidgetStyle(TransferWidgetStyle.BOTTOM_STRIP)
        store.setHidden(true)
        composeRule.setContent {
            MaterialTheme(colorScheme = lightColorScheme()) {
                Surface(
                    color = MaterialTheme.colorScheme.background,
                    modifier = Modifier.fillMaxSize()
                ) {
                    Box(Modifier.fillMaxSize()) {
                        FakeListWithChrome(viewerOpen = false)
                        TransferWidgetShell(
                            store = store,
                            summary = summary(
                                running = 6, queued = 119,
                                upDone = 12, upLeft = 119
                            ),
                            mediaViewerOpen = false,
                            onOpenTransfers = {}
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()
        Thread.sleep(300)
        saveEvidenceScreenshot("strip-hidden-show-centre.png")
        val pill = composeRule.onNodeWithContentDescription(
            "Show transfer widget", substring = true
        )
        val centre = pill.fetchSemanticsNode().boundsInRoot
        pill.performTouchInput {
            swipe(
                start = center,
                end = center + androidx.compose.ui.geometry.Offset(900f, 0f),
                durationMillis = 500
            )
        }
        composeRule.waitForIdle()
        Thread.sleep(200)
        val right = composeRule.onNodeWithContentDescription(
            "Show transfer widget", substring = true
        ).fetchSemanticsNode().boundsInRoot
        assertTrue(
            "pill must travel right: $centre -> $right",
            right.left > centre.left + 100f
        )
        saveEvidenceScreenshot("strip-hidden-show-right.png")
        composeRule.onNodeWithContentDescription(
            "Show transfer widget", substring = true
        ).performTouchInput {
            swipe(
                start = center,
                end = center + androidx.compose.ui.geometry.Offset(-1800f, 0f),
                durationMillis = 500
            )
        }
        composeRule.waitForIdle()
        Thread.sleep(200)
        val left = composeRule.onNodeWithContentDescription(
            "Show transfer widget", substring = true
        ).fetchSemanticsNode().boundsInRoot
        assertTrue(
            "pill must travel left: $right -> $left",
            left.left < centre.left - 100f
        )
        saveEvidenceScreenshot("strip-hidden-show-left.png")
    }

    @Test
    fun captureWidgetLandscape() {
        // Orientation before setContent: rotating mid-test
        // recreates the activity and drops the compose
        // hierarchy (seen in CI run 51713727828).
        composeRule.activity.requestedOrientation =
            android.content.pm.ActivityInfo
                .SCREEN_ORIENTATION_LANDSCAPE
        Thread.sleep(1200)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dataStore = PreferenceDataStoreFactory.createWithPath(
            scope = scope,
            produceFile = {
                File(folder.root, "landscape.preferences_pb")
                    .toOkioPath()
            }
        )
        val store = AndroidTransferBubbleStore(dataStore, scope)
        runBlocking {
            withTimeout(5_000) { store.loaded.first { it } }
        }
        val uploading = summary(
            running = 6, queued = 119,
            upDone = 12, upLeft = 119, upSpeed = 8_000_000
        )
        var style by mutableStateOf(TransferWidgetStyle.BUBBLE)
        composeRule.setContent {
            MaterialTheme(colorScheme = lightColorScheme()) {
                Surface(
                    color = MaterialTheme.colorScheme.background,
                    modifier = Modifier.fillMaxSize()
                ) {
                    Box(Modifier.fillMaxSize()) {
                        FakeListWithChrome(viewerOpen = false)
                        TransferWidgetShell(
                            store = store,
                            summary = uploading,
                            mediaViewerOpen = false,
                            onOpenTransfers = {}
                        )
                    }
                }
            }
        }
        for ((name, nextStyle) in listOf(
            "bubble-landscape" to TransferWidgetStyle.BUBBLE,
            "strip-landscape" to TransferWidgetStyle.BOTTOM_STRIP
        )) {
            store.setWidgetStyle(nextStyle)
            store.setHidden(false)
            store.savePosition(640f, 180f)
            style = nextStyle
            composeRule.waitForIdle()
            Thread.sleep(300)
            saveEvidenceScreenshot("$name.png")
        }
        composeRule.activity.requestedOrientation =
            android.content.pm.ActivityInfo
                .SCREEN_ORIENTATION_PORTRAIT
    }

    @androidx.compose.runtime.Composable
    private fun FakeListWithChrome(viewerOpen: Boolean) {
        Box(Modifier.fillMaxSize()) {
            if (viewerOpen) {
                Box(
                    Modifier.fillMaxSize()
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Viewer open — widget must be absent")
                }
                return@Box
            }
            Column(Modifier.fillMaxSize().padding(16.dp)) {
                Text(
                    "Files",
                    style = MaterialTheme.typography.headlineSmall
                )
                repeat(8) { index ->
                    Box(
                        Modifier.fillMaxWidth()
                            .padding(vertical = 6.dp)
                            .height(44.dp)
                            .background(
                                MaterialTheme.colorScheme.surfaceContainer,
                                RoundedCornerShape(12.dp)
                            )
                            .padding(12.dp)
                    ) {
                        Text("Folder or file ${index + 1}")
                    }
                }
            }
            // + button zone, bottom-end above the nav pill.
            Box(
                Modifier.align(Alignment.BottomEnd)
                    .offset(x = (-16).dp, y = (-100).dp)
                    .size(56.dp)
                    .background(
                        MaterialTheme.colorScheme.primaryContainer,
                        CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Filled.Add, contentDescription = null)
            }
            // Bottom nav pill.
            Box(
                Modifier.align(Alignment.BottomCenter)
                    .padding(bottom = 12.dp)
                    .width(300.dp)
                    .height(64.dp)
                    .background(
                        MaterialTheme.colorScheme.surfaceContainerHigh,
                        RoundedCornerShape(percent = 50)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text("Home    Files    Gallery    More")
            }
        }
    }

    private fun saveEvidenceScreenshot(name: String) {
        val bitmap: Bitmap =
            composeRule.onRoot().captureToImage().asAndroidBitmap()
        assertTrue("evidence $name captured", bitmap.width > 0)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(context.externalCacheDir, "vc264-evidence")
        dir.mkdirs()
        val file = File(dir, name)
        FileOutputStream(file).use { stream ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
        }
        assertTrue(file.exists() && file.length() > 0)
        runCatching {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(
                    MediaStore.Images.Media.RELATIVE_PATH,
                    "Pictures/vc264-evidence"
                )
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = context.contentResolver.insert(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values
            )
            if (uri != null) {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                context.contentResolver.update(uri, values, null, null)
            }
        }
        println("Vc264Evidence[screenshot] $name")
    }
}
