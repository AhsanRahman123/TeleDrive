package com.drdisagree.teledrive.presentation.preview

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import com.drdisagree.teledrive.core.common.SafeLog

/**
 * vc235 item 3: the bundled NextLib FFmpeg/dav1d extension renderers
 * (io.github.anilbeesetti:nextlib-media3ext, matching Media3 1.11.1).
 *
 * [preferExtension] false = EXTENSION_RENDERER_MODE_ON: platform
 * MediaCodec hardware first, FFmpeg software fallback only when the
 * platform cannot support the format — every video that plays today
 * keeps its exact hardware path. True = EXTENSION_RENDERER_MODE_PREFER:
 * the FFmpeg renderer wins, used only where the platform path is known
 * unable (Main 10 with no verified decoder) or has just failed
 * (runtime recovery rebuild).
 *
 * The factory class is reached reflectively on purpose: NextLib moved
 * NextRenderersFactory between packages across releases
 * (…media3ext → …media3ext.ffdecoder), and this round cannot compile
 * locally to pin the 0.19.0 package. Both known packages are tried;
 * if neither loads, the plain DefaultRenderersFactory is used and the
 * failure is logged — playback degrades to vc234 behaviour, never to
 * a crash. R8 keeps io.github.anilbeesetti.** (proguard-rules.pro).
 */
@OptIn(UnstableApi::class)
internal fun nextLibRenderersFactory(
    context: Context,
    preferExtension: Boolean
): DefaultRenderersFactory {
    val factory = instantiateNextRenderersFactory(context)
    if (factory == null) {
        SafeLog.e(
            PlayerPlaybackLog.TAG,
            "NextLib NextRenderersFactory not loadable; software fallback unavailable"
        )
    } else {
        SafeLog.w(
            PlayerPlaybackLog.TAG,
            "NextLib extension renderers active preferExtension=$preferExtension"
        )
    }
    return (factory ?: DefaultRenderersFactory(context))
        .setExtensionRendererMode(
            if (preferExtension) {
                DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
            } else {
                DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
            }
        )
        .setEnableDecoderFallback(true)
}

/** True when the bundled extension factory class is present at runtime. */
internal fun nextLibExtensionAvailable(): Boolean =
    NEXT_RENDERERS_FACTORY_CLASSES.any { className ->
        runCatching { Class.forName(className) }.isSuccess
    }

private val NEXT_RENDERERS_FACTORY_CLASSES = listOf(
    "io.github.anilbeesetti.nextlib.media3ext.ffdecoder.NextRenderersFactory",
    "io.github.anilbeesetti.nextlib.media3ext.NextRenderersFactory"
)

@OptIn(UnstableApi::class)
private fun instantiateNextRenderersFactory(context: Context): DefaultRenderersFactory? {
    for (className in NEXT_RENDERERS_FACTORY_CLASSES) {
        val instance = runCatching {
            val clazz = Class.forName(className)
            clazz.getConstructor(Context::class.java).newInstance(context)
        }.getOrNull()
        if (instance is DefaultRenderersFactory) return instance
    }
    return null
}
