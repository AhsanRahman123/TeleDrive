package com.drdisagree.teledrive.core.common

import android.util.Log

// Logging must never throw into the caller: SafeLog is called from failure
// funnels and exception handlers (e.g. a thumbnail fetch marking its key
// Failed, the transfer executor converting a preparation failure to a Failed
// outcome), where a throw from the logger itself would replace the handled
// outcome and escape as a new failure. On a device Log.* succeeds and this
// changes nothing; in JVM unit tests android.util.Log is an unmocked stub
// whose methods throw RuntimeException, which is exactly how the vc189
// failure-logging calls broke the paths they were only meant to observe.
// The debug-log sink (SafeLog.sink) already guards itself the same way
// (DebugLogRecorder.write is runCatching); this actual now matches it.
internal actual fun logDebug(tag: String, message: String) {
    runCatching { Log.d(tag, message) }
}

internal actual fun logWarn(tag: String, message: String, throwable: Throwable?) {
    runCatching { Log.w(tag, message, throwable) }
}

internal actual fun logError(tag: String, message: String, throwable: Throwable?) {
    runCatching { Log.e(tag, message, throwable) }
}
