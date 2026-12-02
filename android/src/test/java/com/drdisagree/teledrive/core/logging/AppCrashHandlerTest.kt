package com.drdisagree.teledrive.core.logging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * Pins the crash-capture contract: the stack is written first, the
 * previous default handler always receives the same thread and
 * throwable afterwards, and a failing write can never swallow or
 * replace the original crash.
 */
class AppCrashHandlerTest {

    private class RecordingHandler : Thread.UncaughtExceptionHandler {
        var thread: Thread? = null
        var throwable: Throwable? = null

        override fun uncaughtException(thread: Thread, throwable: Throwable) {
            this.thread = thread
            this.throwable = throwable
        }
    }

    @Test
    fun writesCrashWithThreadNameThenDelegates() {
        val events = mutableListOf<String>()
        val previous = RecordingHandler()
        val crash = IllegalStateException("boom", RuntimeException("root"))
        val handler = AppCrashHandler(previous) { threadName, throwable ->
            events += "write:$threadName"
            assertSame(crash, throwable)
        }
        val thread = Thread("preview-main")

        handler.uncaughtException(thread, crash)

        assertEquals(listOf("write:preview-main"), events)
        assertSame(thread, previous.thread)
        assertSame(crash, previous.throwable)
    }

    @Test
    fun failingWriteStillDelegatesAndDoesNotThrow() {
        val previous = RecordingHandler()
        val crash = IllegalStateException("boom")
        val handler = AppCrashHandler(previous) { _, _ ->
            throw RuntimeException("recorder unavailable")
        }
        val thread = Thread("main")

        // Must not throw: the delegate call in the finally block is the
        // only outward behaviour, exactly as without capture.
        handler.uncaughtException(thread, crash)

        assertSame(thread, previous.thread)
        assertSame(crash, previous.throwable)
    }
}
