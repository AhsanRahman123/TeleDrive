package com.drdisagree.teledrive.presentation.preview

import android.content.Context
import java.security.MessageDigest

/**
 * Per-file playback checkpoints (vc280: audio and video resume where
 * left off). Writes use apply() so periodic checkpoints never block
 * playback. The key is derived from the stable database file ID, not
 * a temporary player/page instance. Every surface — full player,
 * alternate audio player, background advance, island, media
 * notification — shares this one checkpoint and the one player
 * instance, so positions agree everywhere. Keep/clear decisions are
 * [PlaybackResumePolicy]: under 5 s or near the end clears.
 */
internal object PlaybackResumeStore {
    private const val PREFS = "video_playback_resume"
    private const val PREFIX = "position_"

    fun load(context: Context, fileId: String): Long {
        val saved = preferences(context).getLong(key(fileId), 0L)
        // A stale sub-5 s checkpoint (written before vc280) never
        // resumes a hair past the start.
        return PlaybackResumePolicy.resumeTarget(saved, durationMs = 0L)
    }

    fun save(context: Context, fileId: String, positionMs: Long, durationMs: Long) {
        val prefs = preferences(context)
        val key = key(fileId)
        val safePosition = positionMs.coerceAtLeast(0L)
        if (!PlaybackResumePolicy.keep(safePosition, durationMs)) {
            prefs.edit().remove(key).apply()
            return
        }
        if (prefs.getLong(key, Long.MIN_VALUE) == safePosition) return
        prefs.edit().putLong(key, safePosition).apply()
    }

    fun clear(context: Context, fileId: String) {
        preferences(context).edit().remove(key(fileId)).apply()
    }

    private fun preferences(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun key(fileId: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(fileId.toByteArray(Charsets.UTF_8))
        val encoded = buildString(digest.size * 2) {
            digest.forEach { byte -> append("%02x".format(byte)) }
        }
        return PREFIX + encoded
    }
}
