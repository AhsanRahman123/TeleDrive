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

    fun list(): List<String> =
        dir.listFiles { file -> file.isFile && file.extension == "json" }
            ?.map { it.nameWithoutExtension }
            ?.sortedWith(String.CASE_INSENSITIVE_ORDER)
            ?: emptyList()

    /** Saves [settings] under [name]; returns the stored name. */
    fun save(name: String, settings: IslandSettings): String {
        val clean = sanitize(name)
        dir.mkdirs()
        File(dir, "$clean.json").writeText(settings.clamped().toJson())
        return clean
    }

    /** Next free auto name: "Preset 1", "Preset 2", … */
    fun nextAutoName(): String {
        val taken = list().map { it.lowercase() }.toSet()
        var n = 1
        while ("preset $n" in taken) n++
        return "Preset $n"
    }

    fun load(name: String): IslandSettings? {
        val file = File(dir, "${sanitize(name)}.json")
        if (!file.isFile) return null
        return IslandSettings.tryFromJson(file.readText())
    }

    fun delete(name: String): Boolean =
        File(dir, "${sanitize(name)}.json").delete()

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
