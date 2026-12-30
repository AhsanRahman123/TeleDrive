package com.drdisagree.teledrive.desktop.files

import com.drdisagree.teledrive.core.files.DownloadWriter
import com.drdisagree.teledrive.core.files.FileCopyFinder
import com.drdisagree.teledrive.core.files.FileNameUtils
import com.drdisagree.teledrive.core.files.FilePartialDownload
import com.drdisagree.teledrive.core.files.PartialDownload
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import java.io.File
import java.io.OutputStream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

class DesktopDownloadWriter(
    private val settingsRepository: SettingsRepository
) : DownloadWriter {

    override fun write(
        fileName: String,
        mimeType: String,
        folderPath: String?,
        body: (OutputStream) -> Unit
    ): String? {
        val destination = runCatching {
            val target = directoryFor(folderPath)
            target.mkdirs()
            val unique = FileNameUtils.uniqueName(FileNameUtils.sanitize(fileName)) { candidate ->
                File(target, candidate).exists()
            }
            File(target, unique)
        }.getOrNull() ?: return null
        // vc280: a failed body — verification included — must not leave a
        // partial copy that looks like a finished download.
        return runCatching {
            destination.outputStream().use(body)
            destination.absolutePath
        }.getOrElse {
            destination.delete()
            null
        }
    }

    override fun openPartial(
        fileName: String,
        mimeType: String,
        folderPath: String?,
        token: String?
    ): PartialDownload? = runCatching {
        FilePartialDownload.open(directoryFor(folderPath), fileName, token)
    }.getOrNull()

    override fun findCopy(
        fileName: String,
        folderPath: String?,
        sizeBytes: Long,
        contentHash: String
    ): String? = runCatching {
        FileCopyFinder.find(
            directoryFor(folderPath),
            FileNameUtils.sanitize(fileName),
            sizeBytes,
            contentHash
        )
    }.getOrNull()

    override fun freeBytes(folderPath: String?): Long? = runCatching {
        val target = directoryFor(folderPath)
        target.mkdirs()
        target.usableSpace.takeIf { it > 0 }
    }.getOrNull()

    private fun directoryFor(folderPath: String?): File {
        val configured = runBlocking { settingsRepository.preferences.first() }.downloadDirectory
        val base = configured?.let(::File)
            ?: File(System.getProperty("user.home"), "Downloads")
        val root = File(base, ROOT_DIR)
        // vc240 item 6: dot segments dropped + canonical containment.
        val resolved = FileNameUtils.safeRelativeSegments(folderPath)
            .fold(root) { parent, segment -> File(parent, segment) }
        val rootPath = root.canonicalFile.path
        val resolvedPath = resolved.canonicalFile.path
        return if (resolvedPath == rootPath ||
            resolvedPath.startsWith(rootPath + File.separator)
        ) {
            resolved
        } else {
            root
        }
    }

    private companion object {
        const val ROOT_DIR = "TeleDrive"
    }
}
