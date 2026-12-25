package com.drdisagree.teledrive.core.media

import java.util.concurrent.atomic.AtomicLong

// Bug-hunt H8: the shared LyricsClock that lived here was
// production-dead (the styles run their own clocks) and is removed
// rather than pinned by tests. GenerationCounter below is the part
// production actually uses (PreviewViewModel lyrics loads).

/**
 * vc265 generation counter: every new load/seek/identity bumps the
 * generation; work captured under an older generation is stale and
 * dropped by construction instead of racing the current one.
 */
class GenerationCounter {
    private val value = AtomicLong(0L)

    /** Start a new generation; returns its id. */
    fun next(): Long = value.incrementAndGet()

    fun current(): Long = value.get()

    fun isCurrent(generation: Long): Boolean = value.get() == generation
}
