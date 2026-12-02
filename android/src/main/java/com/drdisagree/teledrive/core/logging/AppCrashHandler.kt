package com.drdisagree.teledrive.core.logging

/**
 * vc193 crash capture: records an uncaught exception into the app log
 * before the process dies, so the stack survives in the same store a
 * normal log export reads.
 *
 * The write is attempted first, then control always passes to the
 * previously installed default handler (on Android, the runtime's own
 * handler, captured by [install] before replacement), so the process
 * dies exactly as it would without this handler. A failure inside the
 * capture itself is swallowed for the same reason: capture must never
 * replace, suppress or loop the original crash.
 */
class AppCrashHandler(
    private val previous: Thread.UncaughtExceptionHandler?,
    private val writeCrash: (threadName: String, throwable: Throwable) -> Unit
) : Thread.UncaughtExceptionHandler {

    override fun uncaughtException(thread: Thread, throwable: Throwable) {
        try {
            writeCrash(thread.name, throwable)
        } catch (_: Throwable) {
            // Deliberately ignored: the original crash takes priority.
        } finally {
            previous?.uncaughtException(thread, throwable)
        }
    }

    companion object {
        const val TAG = "AppCrash"

        fun install(writeCrash: (threadName: String, throwable: Throwable) -> Unit) {
            Thread.setDefaultUncaughtExceptionHandler(
                AppCrashHandler(Thread.getDefaultUncaughtExceptionHandler(), writeCrash)
            )
        }
    }
}
