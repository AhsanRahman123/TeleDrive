package com.drdisagree.teledrive.presentation.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.drdisagree.teledrive.presentation.common.CollectSnackbarMessages
import com.drdisagree.teledrive.presentation.common.UiText
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * vc231 — swipe-dismissable message cards, app-wide.
 *
 * The complaint: "Added to favorites" / "Removed from favorites" and
 * their kin stayed for their whole timeout covering the viewer's
 * bottom bar, with no way to swipe them away (Material3's
 * SnackbarHost has no swipe-to-dismiss). Pinned here on the real
 * composed host every screen now uses:
 *
 *  - a plain card (the favorites shape: no action) dismisses on a
 *    horizontal swipe, well before its timeout;
 *  - an action card (the View/View-queue shape) also dismisses on
 *    swipe, and swiping does NOT fire its action;
 *  - a short drag snaps back and the card stays (two-way: drag out
 *    and back, nothing is lost);
 *  - a message arriving through [CollectSnackbarMessages] — the
 *    route the favorites message actually takes — shows on the
 *    swipeable host and swipes away.
 *
 * Durations in the direct-show legs are Indefinite so a dismissal can
 * only have come from the swipe, never the timeout.
 */
@RunWith(AndroidJUnit4::class)
class SwipeDismissSnackbarTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun plainCardDismissesOnSwipeRight() {
        val hostRef = AtomicReference<SnackbarHostState>()
        composeRule.setContent {
            MaterialTheme {
                val hostState = remember { SnackbarHostState() }
                hostRef.set(hostState)
                LaunchedEffect(hostState) {
                    launch {
                        hostState.showSnackbar(
                            message = "Removed from favorites",
                            duration = SnackbarDuration.Indefinite
                        )
                    }
                }
                Box(modifier = Modifier.fillMaxSize()) {
                    SwipeDismissSnackbarHost(
                        hostState = hostState,
                        modifier = Modifier.align(Alignment.BottomCenter)
                    )
                }
            }
        }
        composeRule.onNodeWithText("Removed from favorites").assertIsDisplayed()
        composeRule.onNodeWithText("Removed from favorites")
            .performTouchInput { swipeRight() }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Removed from favorites").assertDoesNotExist()
        assertNull(
            "swipe must dismiss the snackbar, not just move it",
            hostRef.get().currentSnackbarData
        )
    }

    @Test
    fun actionCardDismissesOnSwipeLeftWithoutFiringAction() {
        val hostRef = AtomicReference<SnackbarHostState>()
        val actionFired = AtomicBoolean(false)
        composeRule.setContent {
            MaterialTheme {
                val hostState = remember { SnackbarHostState() }
                hostRef.set(hostState)
                LaunchedEffect(hostState) {
                    launch {
                        val result = hostState.showSnackbar(
                            message = "Queued for download",
                            actionLabel = "View",
                            withDismissAction = true,
                            duration = SnackbarDuration.Indefinite
                        )
                        if (result.name == "ActionPerformed") actionFired.set(true)
                    }
                }
                Box(modifier = Modifier.fillMaxSize()) {
                    SwipeDismissSnackbarHost(
                        hostState = hostState,
                        modifier = Modifier.align(Alignment.BottomCenter)
                    )
                }
            }
        }
        composeRule.onNodeWithText("Queued for download").assertIsDisplayed()
        composeRule.onNodeWithText("View").assertIsDisplayed()
        composeRule.onNodeWithText("Queued for download")
            .performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Queued for download").assertDoesNotExist()
        assertNull(hostRef.get().currentSnackbarData)
        assertFalse("swiping away must not fire the card's action", actionFired.get())
    }

    @Test
    fun shortDragSnapsBackAndCardStays() {
        val hostRef = AtomicReference<SnackbarHostState>()
        composeRule.setContent {
            MaterialTheme {
                val hostState = remember { SnackbarHostState() }
                hostRef.set(hostState)
                LaunchedEffect(hostState) {
                    launch {
                        hostState.showSnackbar(
                            message = "Added to favorites",
                            duration = SnackbarDuration.Indefinite
                        )
                    }
                }
                Box(modifier = Modifier.fillMaxSize()) {
                    SwipeDismissSnackbarHost(
                        hostState = hostState,
                        modifier = Modifier.align(Alignment.BottomCenter)
                    )
                }
            }
        }
        val node = composeRule.onNodeWithText("Added to favorites")
        node.assertIsDisplayed()
        // A small drag, far below the 35%-of-width dismiss threshold.
        node.performTouchInput {
            swipeRight(startX = centerX, endX = centerX + width * 0.1f, durationMillis = 400)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Added to favorites").assertIsDisplayed()
        assertTrue(
            "a short drag must snap back, not dismiss",
            hostRef.get().currentSnackbarData != null
        )
    }

    @Test
    fun collectedMessageRouteShowsAndSwipesAway() {
        val messages = MutableSharedFlow<UiText>(extraBufferCapacity = 4)
        val hostRef = AtomicReference<SnackbarHostState>()
        composeRule.setContent {
            MaterialTheme {
                val hostState = remember { SnackbarHostState() }
                hostRef.set(hostState)
                CollectSnackbarMessages(messages, hostState)
                Box(modifier = Modifier.fillMaxSize()) {
                    SwipeDismissSnackbarHost(
                        hostState = hostState,
                        modifier = Modifier.align(Alignment.BottomCenter)
                    )
                }
            }
        }
        composeRule.runOnIdle {
            assertTrue(messages.tryEmit(UiText.Plain("Removed from favorites")))
        }
        composeRule.onNodeWithText("Removed from favorites").assertIsDisplayed()
        composeRule.onNodeWithText("Removed from favorites")
            .performTouchInput { swipeRight() }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Removed from favorites").assertDoesNotExist()
        assertNull(hostRef.get().currentSnackbarData)
    }
}
