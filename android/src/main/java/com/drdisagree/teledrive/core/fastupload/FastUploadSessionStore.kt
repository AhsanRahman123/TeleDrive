package com.drdisagree.teledrive.core.fastupload

import android.content.Context
import com.drdisagree.teledrive.core.crypto.CredentialCipher
import java.io.File

/**
 * vc283: the second session's blob, bound account id, and per-file
 * resume state.
 *
 * Storage rules:
 * - filesDir/fastupload/ only. The app already excludes every
 *   domain from cloud backup and device transfer
 *   (res/xml/data_extraction_rules.xml + backup_rules.xml,
 *   allowBackup=false), so this session is backup-excluded by
 *   construction; it is also never uploaded to a drive channel,
 *   never copied, and dies with [wipe].
 * - The session blob (the raw login's own auth key) is stored
 *   only as Android Keystore AES-GCM ciphertext via
 *   [CredentialCipher], same standard as the TDLib database key.
 * - Resume state carries no secret (file_id, bitmap, random_id,
 *   identity) but is stored beside the session and wiped with it.
 */
class FastUploadSessionStore(
    context: Context,
    private val cipher: CredentialCipher
) {
    private val dir: File = File(context.filesDir, DIR).apply { mkdirs() }
    private val sessionFile = File(dir, "session.enc")
    private val bindingFile = File(dir, "binding.txt")
    private val resumeDir = File(dir, "resume").apply { mkdirs() }
    // vc284: parked 2FA marker (no secret, just "password
    // still needed") so a restart shows the prompt instead of
    // claiming Ready. Dies with wipe() like everything here.
    private val needsPasswordFile = File(dir, "needs-password.txt")

    fun hasSession(): Boolean = sessionFile.isFile && sessionFile.length() > 0

    fun loadSession(): ByteArray? {
        if (!hasSession()) return null
        return runCatching { cipher.decrypt(sessionFile.readBytes()) }
            .getOrNull()
    }

    fun saveSession(blob: ByteArray, boundUserId: Long) {
        writeAtomic(sessionFile, cipher.encrypt(blob))
        writeAtomic(bindingFile, boundUserId.toString().toByteArray())
    }

    fun setNeedsPassword(needed: Boolean) {
        if (needed) {
            writeAtomic(needsPasswordFile, "1".toByteArray())
        } else {
            needsPasswordFile.delete()
        }
    }

    fun needsPassword(): Boolean = needsPasswordFile.isFile

    fun boundUserId(): Long? =
        runCatching { bindingFile.readText().trim().toLong() }.getOrNull()

    /** Resume state keyed by a caller-stable upload key hash. */
    fun loadResume(key: String): String? {
        val file = resumeFile(key)
        return if (file.isFile) runCatching { file.readText() }.getOrNull() else null
    }

    fun saveResume(key: String, json: String) {
        writeAtomic(resumeFile(key), json.toByteArray())
    }

    fun clearResume(key: String) {
        resumeFile(key).delete()
    }

    /** Logout / revoke / account switch: everything dies together. */
    fun wipe() {
        // Include atomic-write tmp remnants: a crashed save must
        // not leave session ciphertext behind after wipe.
        dir.listFiles()?.forEach { file ->
            if (file.isFile) file.delete()
        }
        resumeDir.listFiles()?.forEach { it.delete() }
    }

    private fun resumeFile(key: String): File =
        File(resumeDir, key.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".json")

    private fun writeAtomic(target: File, bytes: ByteArray) {
        val tmp = File(target.parentFile, target.name + ".tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(target)) {
            target.writeBytes(bytes)
            tmp.delete()
        }
    }

    private companion object {
        const val DIR = "fastupload"
    }
}
