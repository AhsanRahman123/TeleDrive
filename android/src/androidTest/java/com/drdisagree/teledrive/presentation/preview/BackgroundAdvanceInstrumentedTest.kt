package com.drdisagree.teledrive.presentation.preview

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.drdisagree.teledrive.core.media.TelegramDataSourceFactory
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.domain.model.FileCategory
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext

/**
 * vc260 slice D + vc265 instrumented proof: three short local
 * tracks, the real controller + real ExoPlayer + real
 * executeQueueAdvance swap, activity sent HOME and screen put to
 * sleep after track 1 starts. Track 1 ends, track 2 must start and
 * end, and track 3 must be playing — all with no pager frames and
 * no lifecycle collection (isStarted is false throughout, so the
 * pager target stays pending for the ON_START sync, exactly as in
 * production background).
 *
 * vc265: the player is PARKED (left-the-player / mini-bar shape)
 * and NO test listener reports ENDED — the vc260 version hand-added
 * a permanent ENDED listener here, which masked the production
 * bug (the only ENDED listeners lived in page compositions, so a
 * parked track's end advanced nothing on Pranto's phone). Advance
 * must come from the controller-owned watcher in parkedPlaybackFor.
 *
 * Run by CI's emulator job via connectedDebugAndroidTest with this
 * fully-qualified class name.
 */
@RunWith(AndroidJUnit4::class)
class BackgroundAdvanceInstrumentedTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Volatile
    private var lastTitle: String? = null

    @Volatile
    private var lastState: Int = Player.STATE_IDLE

    @Volatile
    private var lastPlaying: Boolean = false

    private fun writeWav(file: File, durationMs: Int, frequencyHz: Double) {
        val sampleRate = 8_000
        val samples = sampleRate * durationMs / 1_000
        val dataBytes = samples * 2
        val buffer = ByteBuffer.allocate(44 + dataBytes)
            .order(ByteOrder.LITTLE_ENDIAN)
        buffer.put("RIFF".toByteArray(Charsets.US_ASCII))
        buffer.putInt(36 + dataBytes)
        buffer.put("WAVE".toByteArray(Charsets.US_ASCII))
        buffer.put("fmt ".toByteArray(Charsets.US_ASCII))
        buffer.putInt(16)
        buffer.putShort(1) // PCM
        buffer.putShort(1) // mono
        buffer.putInt(sampleRate)
        buffer.putInt(sampleRate * 2)
        buffer.putShort(2)
        buffer.putShort(16)
        buffer.put("data".toByteArray(Charsets.US_ASCII))
        buffer.putInt(dataBytes)
        for (i in 0 until samples) {
            val value = (sin(2.0 * Math.PI * frequencyHz * i / sampleRate) * 8_000)
                .toInt()
            buffer.putShort(value.toShort())
        }
        FileOutputStream(file).use { it.write(buffer.array()) }
    }

    private fun driveFile(id: String, path: String) = DriveFile(
        id = id,
        folderId = null,
        name = "$id.wav",
        sizeBytes = File(path).length(),
        mimeType = "audio/wav",
        category = FileCategory.AUDIO,
        localPath = path,
        contentHash = null,
        chatId = null,
        messageId = null,
        remoteFileId = null,
        remoteUniqueId = null,
        backupState = BackupState.NONE,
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

    @Test
    fun backgroundAdvanceReachesThirdTrackAfterHomeAndScreenOff() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val device = UiDevice.getInstance(instrumentation)
        composeRule.setContent { Box(Modifier.fillMaxSize()) }

        val dir = File(context.cacheDir, "vc260-advance-test").apply { mkdirs() }
        val wavA = File(dir, "a.wav").also { writeWav(it, 800, 440.0) }
        val wavB = File(dir, "b.wav").also { writeWav(it, 800, 554.0) }
        val wavC = File(dir, "c.wav").also { writeWav(it, 6_000, 659.0) }
        val files = listOf(
            driveFile("a", wavA.absolutePath),
            driveFile("b", wavB.absolutePath),
            driveFile("c", wavC.absolutePath)
        )
        val factory = GlobalContext.get().get<TelegramDataSourceFactory>()
        val controller = BackgroundPlaybackController()
        val session = PlayerSession()
        val state = QueueAdvanceState(initialIndex = 0)
        var player: ExoPlayer? = null

        try {
            instrumentation.runOnMainSync {
                val exo = ExoPlayer.Builder(context).build()
                player = exo
                // Observation only — deliberately NOT an ENDED ->
                // advance reporter (see class doc).
                exo.addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        lastState = playbackState
                    }

                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        lastPlaying = isPlaying
                    }

                    override fun onMediaMetadataChanged(
                        mediaMetadata: androidx.media3.common.MediaMetadata
                    ) {
                        lastTitle = mediaMetadata.title?.toString()
                    }
                })
                controller.registerAdvanceHandler(
                    QueueAdvanceHandler(
                        queueFileIds = files.map { it.id }.toSet(),
                        currentFileId = { files[state.currentIndex].id },
                        advance = { direction ->
                            executeQueueAdvance(
                                direction = direction,
                                files = files,
                                state = state,
                                session = session,
                                controller = controller,
                                context = context,
                                dataSourceFactory = factory,
                                resolveContent = { file ->
                                    PreviewContent.LocalMedia(
                                        path = file.localPath!!,
                                        isAudio = true
                                    )
                                },
                                // Stopped activity: pager sync must
                                // stay pending, never frame-gated.
                                isStarted = { false },
                                syncPager = { _, _ -> }
                            )
                        },
                        hasNext = { state.currentIndex < files.lastIndex },
                        hasPrevious = { true }
                    )
                )
                controller.park(
                    parkedPlaybackFor(
                        context = context,
                        player = exo,
                        fileId = "a",
                        title = "a.wav",
                        isAudio = true,
                        session = session
                    )
                )
                exo.setMediaSource(
                    buildMediaSource(
                        context,
                        PreviewContent.LocalMedia(wavA.absolutePath, isAudio = true),
                        "a.wav",
                        factory
                    )!!
                )
                exo.prepare()
                exo.play()
            }

            // HOME, then screen off: no frames, no lifecycle STARTED.
            device.pressHome()
            runCatching { device.sleep() }

            val deadline = System.currentTimeMillis() + 20_000
            var reachedThird = false
            while (System.currentTimeMillis() < deadline) {
                val identity = controller.parked?.fileId
                    ?: controller.active?.fileId
                if (identity == "c" && lastTitle == "c.wav" && lastPlaying) {
                    reachedThird = true
                    break
                }
                Thread.sleep(100)
            }
            runCatching { device.wakeUp() }

            assertTrue(
                "track 3 playing after HOME/screen-off " +
                    "(identity=${controller.parked?.fileId ?: controller.active?.fileId}, " +
                    "title=$lastTitle, state=$lastState, playing=$lastPlaying)",
                reachedThird
            )
            assertEquals(2, state.currentIndex)
            // vc278: no full player claimed (parked/island
            // shape), so no pending pager target is recorded —
            // it only hid the island forever; opening the
            // player lands on the live file. Pending sync with
            // a claimed full player is pinned in unit tests.
            assertEquals(null, controller.pendingPagerFileId)
            assertTrue(controller.miniPlayerVisible(toggleOn = true))
        } finally {
            runCatching { device.wakeUp() }
            instrumentation.runOnMainSync { player?.release() }
            dir.deleteRecursively()
        }
    }
}
