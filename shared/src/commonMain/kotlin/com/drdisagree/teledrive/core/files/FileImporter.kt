package com.drdisagree.teledrive.core.files

/** References are platform URIs on Android and plain file paths on desktop. */
interface FileImporter {

    fun import(reference: String): ImportedFile?

    /** A folder yields one entry per file inside it; anything else yields the reference itself. */
    fun expand(reference: String): List<ImportSource>

    /**
     * vc255 duplicate pre-scan: name+size of a source WITHOUT copying it,
     * or null when it cannot be probed. Null never blocks an upload.
     */
    fun probe(reference: String): ImportedFile? = null

    /**
     * vc255 duplicate pre-scan: SHA-256 of a source read in place, without
     * copying it, or null when it cannot be read. Null never blocks.
     */
    fun sha256(reference: String): String? = null

    fun discard(imported: ImportedFile)

    fun isStaged(path: String): Boolean

    fun sweepOrphans(referencedPaths: Set<String>)
}
