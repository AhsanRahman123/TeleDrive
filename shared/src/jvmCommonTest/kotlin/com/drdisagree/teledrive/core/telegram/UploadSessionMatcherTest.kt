package com.drdisagree.teledrive.core.telegram

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** vc275 Note 5: order-safe preliminary-upload matching.
 * Cases 1-2 are the vc273 dropped-completion race; case 3 is
 * Defect B (readiness must be by bytes, never by
 * isUploadingCompleted, which TDLib sets only after sending). */
class UploadSessionMatcherTest {

    private fun matcher() = UploadSessionMatcher<String>(chatId = 42L)

    @Test
    fun `vc273 race success before registration completes exactly once`() {
        val m = matcher()
        m.onEvent(UploadMatcherEvent.PreliminaryRegistered(9, 100L))
        val early = m.onEvent(
            UploadMatcherEvent.FileProgress(9, 100L, 100L, false)
        )
        assertTrue(early.any { it is UploadMatcherEffect.Ready })
        // Terminal update lands BEFORE MessageRegistered (vc273 dropped it).
        val buffered = m.onEvent(
            UploadMatcherEvent.SendSucceeded(42L, 7L, 70L, "doc")
        )
        assertTrue(buffered.none { it is UploadMatcherEffect.Completed })
        val effects = m.onEvent(UploadMatcherEvent.MessageRegistered(7L))
        assertEquals(
            listOf(UploadMatcherEffect.Completed("doc")),
            effects.filterIsInstance<UploadMatcherEffect.Completed<String>>()
        )
    }

    @Test
    fun `vc273 race failure before registration fails with its error`() {
        val m = matcher()
        m.onEvent(UploadMatcherEvent.PreliminaryRegistered(9, 100L))
        m.onEvent(UploadMatcherEvent.SendFailed(42L, 7L, 400, "bad"))
        val effects = m.onEvent(UploadMatcherEvent.MessageRegistered(7L))
        assertTrue(
            effects.any {
                it is UploadMatcherEffect.Failed && it.code == 400
            }
        )
    }

    @Test
    fun `readiness by bytes when isUploadingCompleted is false`() {
        val m = matcher()
        m.onEvent(UploadMatcherEvent.PreliminaryRegistered(9, 100L))
        val effects = m.onEvent(
            UploadMatcherEvent.FileProgress(9, 100L, 100L, false)
        )
        assertTrue(effects.any { it is UploadMatcherEffect.Ready })
    }

    @Test
    fun `already remote file is ready and zero byte is ready`() {
        val m = matcher()
        m.onEvent(UploadMatcherEvent.PreliminaryRegistered(9, 100L))
        assertTrue(
            m.onEvent(UploadMatcherEvent.FileProgress(9, 0L, 100L, true))
                .any { it is UploadMatcherEffect.Ready }
        )
        val z = matcher()
        assertTrue(
            z.onEvent(UploadMatcherEvent.PreliminaryRegistered(9, 0L))
                .any { it is UploadMatcherEffect.Ready }
        )
    }

    @Test
    fun `early progress before registration is replayed not lost`() {
        val m = matcher()
        m.onEvent(UploadMatcherEvent.FileProgress(9, 50L, 100L, false))
        val effects = m.onEvent(
            UploadMatcherEvent.PreliminaryRegistered(9, 100L)
        )
        assertTrue(
            effects.any {
                it is UploadMatcherEffect.Progress &&
                    it.transferredBytes == 50L
            }
        )
    }

    @Test
    fun `terminal for another chat is ignored`() {
        val m = matcher()
        m.onEvent(UploadMatcherEvent.PreliminaryRegistered(9, 100L))
        m.onEvent(UploadMatcherEvent.MessageRegistered(7L))
        val wrong = m.onEvent(
            UploadMatcherEvent.SendSucceeded(99L, 7L, 70L, "doc")
        )
        assertTrue(wrong.none { it is UploadMatcherEffect.Completed })
        val right = m.onEvent(
            UploadMatcherEvent.SendSucceeded(42L, 7L, 71L, "doc")
        )
        assertTrue(right.any { it is UploadMatcherEffect.Completed })
    }

    @Test
    fun `duplicate terminal outcomes are ignored`() {
        val m = matcher()
        m.onEvent(UploadMatcherEvent.MessageRegistered(7L))
        m.onEvent(UploadMatcherEvent.SendSucceeded(42L, 7L, 70L, "doc"))
        val second = m.onEvent(
            UploadMatcherEvent.SendFailed(42L, 7L, 500, "late")
        )
        assertTrue(second.isEmpty())
    }

    @Test
    fun `cancel before registration cancels preliminary`() {
        val m = matcher()
        m.onEvent(UploadMatcherEvent.PreliminaryRegistered(9, 100L))
        val effects = m.onEvent(UploadMatcherEvent.CancelRequested)
        assertTrue(
            effects.any { it is UploadMatcherEffect.CancelPreliminary }
        )
        assertTrue(effects.any { it is UploadMatcherEffect.Canceled })
    }

    @Test
    fun `cancel after registration deletes pending message`() {
        val m = matcher()
        m.onEvent(UploadMatcherEvent.MessageRegistered(7L))
        val effects = m.onEvent(UploadMatcherEvent.CancelRequested)
        assertTrue(
            effects.any {
                it is UploadMatcherEffect.DeleteMessage &&
                    it.messageId == 7L
            }
        )
    }

    @Test
    fun `success after cancel deletes landed message no duplicate`() {
        val m = matcher()
        m.onEvent(UploadMatcherEvent.MessageRegistered(7L))
        m.onEvent(UploadMatcherEvent.CancelRequested)
        val effects = m.onEvent(
            UploadMatcherEvent.SendSucceeded(42L, 7L, 70L, "doc")
        )
        assertTrue(
            effects.any {
                it is UploadMatcherEffect.DeleteLanded &&
                    it.messageId == 70L
            }
        )
        assertTrue(effects.none { it is UploadMatcherEffect.Completed })
    }

    @Test
    fun `preliminary refused falls back direct then completes`() {
        val m = matcher()
        val refused = m.onEvent(UploadMatcherEvent.PreliminaryRefused)
        assertTrue(refused.any { it is UploadMatcherEffect.FallbackDirect })
        m.onEvent(UploadMatcherEvent.MessageRegistered(7L))
        val done = m.onEvent(
            UploadMatcherEvent.SendSucceeded(42L, 7L, 70L, "doc")
        )
        assertTrue(done.any { it is UploadMatcherEffect.Completed })
    }

    @Test
    fun `progress is monotonic`() {
        val m = matcher()
        m.onEvent(UploadMatcherEvent.PreliminaryRegistered(9, 100L))
        m.onEvent(UploadMatcherEvent.FileProgress(9, 80L, 100L, false))
        val effects = m.onEvent(
            UploadMatcherEvent.FileProgress(9, 40L, 100L, false)
        )
        assertTrue(
            effects.filterIsInstance<UploadMatcherEffect.Progress>()
                .all { it.transferredBytes >= 80L }
        )
    }

    @Test
    fun `true cancel before any registration cancels late preliminary`() {
        val m = matcher()
        val cancel = m.onEvent(UploadMatcherEvent.CancelRequested)
        assertTrue(cancel.any { it is UploadMatcherEffect.Canceled })
        // PreliminaryUploadFile returns AFTER the cancel: the
        // late registration must cancel it, never emit Ready.
        val late = m.onEvent(
            UploadMatcherEvent.PreliminaryRegistered(9, 100L)
        )
        assertTrue(
            late.any {
                it is UploadMatcherEffect.CancelPreliminary &&
                    it.fileId == 9
            }
        )
        assertTrue(late.none { it is UploadMatcherEffect.Ready })
    }

    @Test
    fun `cancel during send deletes late registered message`() {
        val m = matcher()
        m.onEvent(UploadMatcherEvent.CancelRequested)
        // SendMessage returns after cancel (sentMessageId was 0
        // at cancel time): registration must delete it.
        val late = m.onEvent(UploadMatcherEvent.MessageRegistered(7L))
        assertTrue(
            late.any {
                it is UploadMatcherEffect.DeleteMessage &&
                    it.messageId == 7L
            }
        )
    }

    @Test
    fun `cancel then success before registration deletes landed`() {
        val m = matcher()
        m.onEvent(UploadMatcherEvent.CancelRequested)
        m.onEvent(
            UploadMatcherEvent.SendSucceeded(42L, 7L, 70L, "doc")
        )
        val late = m.onEvent(UploadMatcherEvent.MessageRegistered(7L))
        assertTrue(
            late.any {
                it is UploadMatcherEffect.DeleteLanded &&
                    it.messageId == 70L
            }
        )
        assertTrue(late.none { it is UploadMatcherEffect.Completed })
    }

    @Test
    fun `cancel then registration then success deletes landed`() {
        val m = matcher()
        m.onEvent(UploadMatcherEvent.CancelRequested)
        m.onEvent(UploadMatcherEvent.MessageRegistered(7L))
        val late = m.onEvent(
            UploadMatcherEvent.SendSucceeded(42L, 7L, 70L, "doc")
        )
        assertTrue(
            late.any {
                it is UploadMatcherEffect.DeleteLanded &&
                    it.messageId == 70L
            }
        )
        assertTrue(late.none { it is UploadMatcherEffect.Completed })
    }
}
