package com.drdisagree.teledrive.presentation.settings

import com.drdisagree.teledrive.domain.model.DriveFile
import java.io.File
import java.security.MessageDigest

/** vc248: why a physical copy is or is not removable. */
internal enum class CopyMatchReason(val label: String) {
    REMOVABLE("Copy kept by this app"),
    OFFLINE("Available Offline"),
    NOT_BACKED_UP("Not backed up yet — kept safe"),
    NO_MATCH("No backed-up match — kept safe"),
    HASH_PENDING("Checking fingerprint…")
}

/** Strip decorations the app/phone add to a kept copy's name. */
internal fun normalizedCopyName(name: String): String {
    var n = name.trim().lowercase()
    n = n.removePrefix("edited_")
    // "file (1).mp4" / "file (2).mp4" duplicate suffixes
    n = n.replace(Regex("""\s*\(\d+\)(\.[^.]+)$"""), "$1")
    n = n.replace(Regex("""\s*-\s*copy(\.[^.]+)$"""), "$1")
    return n
}

internal fun sha256Hex(file: File): String? = runCatching {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            digest.update(buffer, 0, read)
        }
    }
    digest.digest().joinToString("") { "%02x".format(it) }
}.getOrNull()

/**
 * Match a physical copy to a drive file. Order, strongest first:
 * exact path, exact name+size, normalized name+size, content hash.
 * A hash match is proof of identical bytes even when the name was
 * changed by TDLib or an editor. Never guesses on size alone.
 */
internal data class CopyMatch(val file: DriveFile?, val verified: Boolean)

internal fun matchPhysicalCopyVerified(
    phys: File,
    byPath: Map<String, DriveFile>,
    byNameSize: Map<Pair<String, Long>, List<DriveFile>>,
    byNormalizedNameSize: Map<Pair<String, Long>, List<DriveFile>>,
    byHash: Map<String, List<DriveFile>>,
    physicalHash: String?
): CopyMatch {
    val pathMatch = byPath[phys.absolutePath] ?: byPath[phys.path]
    if (pathMatch?.backupState?.name == "BACKED_UP") return CopyMatch(pathMatch, true)
    // Guardian vc248: fingerprint first. When the physical hash is known,
    // only a hash-identical backed-up file is verified; a name+size hit
    // whose stored hash differs is different bytes and must stay safe.
    if (physicalHash != null) {
        val hashed = byHash[physicalHash.lowercase()].orEmpty()
            .filter { it.sizeBytes == phys.length() }
        hashed.firstOrNull { it.backupState.name == "BACKED_UP" }
            ?.let { return CopyMatch(it, true) }
        hashed.firstOrNull()?.let { return CopyMatch(it, false) }
        // Hash known, no hash match: name hits are unverified labels only.
        val exact = byNameSize[phys.name.lowercase() to phys.length()].orEmpty()
        val normalized = byNormalizedNameSize[normalizedCopyName(phys.name) to phys.length()].orEmpty()
        return CopyMatch(pathMatch ?: exact.firstOrNull() ?: normalized.firstOrNull(), false)
    }
    val exact = byNameSize[phys.name.lowercase() to phys.length()].orEmpty()
    // Exact name+size is verified only when unique backed candidate and
    // it carries no stored hash that still needs checking.
    exact.filter { it.backupState.name == "BACKED_UP" && it.contentHash == null }
        .singleOrNull()?.let { return CopyMatch(it, true) }
    val normalized = byNormalizedNameSize[normalizedCopyName(phys.name) to phys.length()].orEmpty()
    normalized.filter { it.backupState.name == "BACKED_UP" && it.contentHash == null }
        .singleOrNull()?.let { return CopyMatch(it, true) }
    return CopyMatch(
        pathMatch ?: exact.firstOrNull() ?: normalized.firstOrNull(), false
    )
}

internal fun matchPhysicalCopy(
    phys: File,
    byPath: Map<String, DriveFile>,
    byNameSize: Map<Pair<String, Long>, List<DriveFile>>,
    byNormalizedNameSize: Map<Pair<String, Long>, List<DriveFile>>,
    byHash: Map<String, List<DriveFile>>,
    physicalHash: String?
): DriveFile? = matchPhysicalCopyVerified(
    phys, byPath, byNameSize, byNormalizedNameSize, byHash, physicalHash
).file

internal fun copyMatchReason(
    matched: DriveFile?, hashPending: Boolean, verified: Boolean = true
): CopyMatchReason = when {
    matched == null && hashPending -> CopyMatchReason.HASH_PENDING
    matched == null -> CopyMatchReason.NO_MATCH
    matched.isAvailableOffline -> CopyMatchReason.OFFLINE
    matched.backupState.name == "BACKED_UP" && verified -> CopyMatchReason.REMOVABLE
    matched.backupState.name == "BACKED_UP" -> CopyMatchReason.NO_MATCH
    else -> CopyMatchReason.NOT_BACKED_UP
}
