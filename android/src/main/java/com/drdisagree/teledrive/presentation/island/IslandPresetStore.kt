package com.drdisagree.teledrive.presentation.island

import android.content.Context
import java.io.File

/**
 * vc279 Note 63: island presets as real files, many of them.
 * Each preset is one JSON file in internal storage
 * (filesDir/island-presets/<name>.json) — the same JSON the
 * clipboard export writes, so a preset file can be copied out,
 * shared, and imported back through the file picker.
 */
class IslandPresetStore(private val dir: File) {

    // Guardian vc279: preset files are user-reachable storage;
    // every IO path is runCatching so a corrupt, unreadable or
    // vanished preset file can never crash Customize — it reads
    // as absent and the caller shows honest feedback.
    fun list(): List<String> = runCatching {
        dir.listFiles { file -> file.isFile && file.extension == "json" }
            ?.map { it.nameWithoutExtension }
            ?.sortedWith(String.CASE_INSENSITIVE_ORDER)
            ?: emptyList()
    }.getOrDefault(emptyList())

    /**
     * Saves [settings] under [name]; returns the stored name,
     * or null when the file could not be written.
     */
    fun save(name: String, settings: IslandSettings): String? {
        val clean = sanitize(name)
        return runCatching {
            dir.mkdirs()
            File(dir, "$clean.json")
                .writeText(settings.clamped().toJson())
            clean
        }.getOrNull()
    }

    /** Next free auto name: "Preset 1", "Preset 2", … */
    fun nextAutoName(): String {
        val taken = list().map { it.lowercase() }.toSet()
        var n = 1
        while ("preset $n" in taken) n++
        return "Preset $n"
    }

    fun load(name: String): IslandSettings? = runCatching {
        val file = File(dir, "${sanitize(name)}.json")
        if (!file.isFile) null
        else IslandSettings.tryFromJson(file.readText())
    }.getOrNull()

    fun delete(name: String): Boolean = runCatching {
        File(dir, "${sanitize(name)}.json").delete()
    }.getOrDefault(false)

    companion object {
        fun from(context: Context): IslandPresetStore = IslandPresetStore(
            File(context.applicationContext.filesDir, "island-presets")
        )

        /** A preset name is a file name: no separators, no dots-only. */
        fun sanitize(name: String): String {
            val clean = name.trim()
                .replace(Regex("[\\\\/:*?\"<>|]"), " ")
                .replace(Regex("\\s+"), " ")
                .trim(' ', '.')
                .take(48)
                .trim()
            return clean.ifEmpty { "Preset" }
        }
    }
}
