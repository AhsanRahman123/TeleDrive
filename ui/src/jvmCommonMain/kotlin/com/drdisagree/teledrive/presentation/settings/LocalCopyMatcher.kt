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
    physicalHash: String?,
    hashPending: Boolean = false
): CopyMatch {
    val pathMatch = byPath[phys.absolutePath] ?: byPath[phys.path]
    val exact = byNameSize[phys.name.lowercase() to phys.length()].orEmpty()
    val normalized = byNormalizedNameSize[normalizedCopyName(phys.name) to phys.length()].orEmpty()
    fun contradicts(f: DriveFile): Boolean =
        f.sizeBytes != phys.length() ||
            (physicalHash != null && f.contentHash != null &&
                !f.contentHash.equals(physicalHash, ignoreCase = true))
    // Backed path identity, unless size/fingerprint proves edited bytes.
    if (pathMatch?.backupState?.name == "BACKED_UP" && !contradicts(pathMatch)) {
        return CopyMatch(pathMatch, true)
    }
    // Fingerprint proof.
    if (physicalHash != null) {
        val hashed = byHash[physicalHash.lowercase()].orEmpty()
            .filter { it.sizeBytes == phys.length() }
        hashed.firstOrNull { it.backupState.name == "BACKED_UP" }
            ?.let { return CopyMatch(it, true) }
        hashed.firstOrNull()?.let { return CopyMatch(it, false) }
    }
    // Non-backed path identity is never overridden by name hits.
    if (pathMatch != null) return CopyMatch(pathMatch, false)
    // While fingerprinting, nothing name-based is deletable yet.
    if (hashPending) {
        return CopyMatch(exact.firstOrNull() ?: normalized.firstOrNull(), false)
    }
    // Unique across ALL candidates (not just backed/no-hash subset),
    // backed, and stored hash does not contradict the physical hash.
    exact.singleOrNull()?.takeIf {
        it.backupState.name == "BACKED_UP" && !contradicts(it)
    }?.let { return CopyMatch(it, true) }
    normalized.singleOrNull()?.takeIf {
        it.backupState.name == "BACKED_UP" && !contradicts(it)
    }?.let { return CopyMatch(it, true) }
    return CopyMatch(exact.firstOrNull() ?: normalized.firstOrNull(), false)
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
    matched.backupState.name == "BACKED_UP" && hashPending -> CopyMatchReason.HASH_PENDING
    matched.backupState.name == "BACKED_UP" -> CopyMatchReason.NO_MATCH
    else -> CopyMatchReason.NOT_BACKED_UP
}
