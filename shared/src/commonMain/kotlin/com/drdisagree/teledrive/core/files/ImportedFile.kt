package com.drdisagree.teledrive.core.files

/**
 * vc260: files at or under this size are hashed while the import copy
 * streams past (no extra read), so the upload executor's eager hash —
 * the same limit — finds [ImportedFile.contentHash] already recorded
 * and preparation starts at the thumbnail instead of a full re-read.
 * Larger files keep the old paths: split uploads hash while sealing,
 * and a serial import loop must not SHA-256 gigabytes ahead of the
 * parallel upload slots.
 */
const val IMPORT_HASH_LIMIT_BYTES: Long = 512L * 1024 * 1024

/**
 * [name] is what the drive shows; [path] may carry a staging suffix.
 * [contentHash] is the SHA-256 computed during the import copy when
 * the size was known and within [IMPORT_HASH_LIMIT_BYTES], else null
 * (the executor hashes then, stage-labelled Preparing…).
 */
data class ImportedFile(
    val path: String,
    val name: String,
    val sizeBytes: Long,
    val contentHash: String? = null
)
