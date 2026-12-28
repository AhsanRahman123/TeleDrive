package com.drdisagree.teledrive.core.files

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.net.toUri
import com.drdisagree.teledrive.core.common.SafeLog
import com.drdisagree.teledrive.core.files.HashAccumulator
import com.drdisagree.teledrive.core.files.Hashing
import java.io.File
import java.io.InputStream

/**
 * Every import is copied into app-owned local storage. A selected external file or SAF source is
 * never recorded as a disposable local copy. Free up space only removes this managed copy.
 */
class AndroidFileImporter(
    private val context: Context
) : FileImporter {

    override fun import(reference: String): ImportedFile? {
        val direct = runCatching { File(reference) }.getOrNull()?.takeIf { it.isFile }
        if (direct != null) return copyIntoManagedStorage(direct)
        return import(reference.toUri())
    }

    private fun import(uri: Uri): ImportedFile? {
        if (uri.scheme == ContentResolver.SCHEME_FILE) {
            val direct = uri.path?.let(::File)?.takeIf { it.isFile }
            if (direct != null) return copyIntoManagedStorage(direct)
        }
        readablePath(uri)?.let { source ->
            return copyIntoManagedStorage(source)
        }

        val metadata = queryMetadata(uri) ?: run {
            SafeLog.w(TAG, "Provider returned no metadata; using the URI name and validating the copied stream")
            (uri.lastPathSegment ?: "file") to 0L
        }
        val displayName = FileNameUtils.sanitize(metadata.first)
        val target = newManagedTarget(displayName) ?: return null

        return runCatching {
            // vc260: hash during the copy when the provider size is
            // known and within the eager-hash limit; unknown size
            // (metadata 0) leaves hashing to the executor.
            val contentHash = context.contentResolver.openInputStream(uri)?.use { input ->
                copyHashing(input, target, metadata.second.takeIf { it > 0 })
            } ?: error("The provider refused to open the selected document")
            if (metadata.second > 0 && target.length() != metadata.second) {
                error("Imported copy size does not match the provider metadata")
            }
            ImportedFile(target.absolutePath, displayName, target.length(), contentHash)
        }.getOrElse {
            SafeLog.w(TAG, "Import failed", it)
            target.delete()
            null
        }
    }

    private fun copyIntoManagedStorage(source: File): ImportedFile? {
        val displayName = FileNameUtils.sanitize(source.name)
        val target = newManagedTarget(displayName) ?: return null
        return runCatching {
            val contentHash = source.inputStream().buffered().use { input ->
                copyHashing(input, target, source.length())
            }
            if (target.length() != source.length()) {
                error("Imported copy size does not match the selected source")
            }
            ImportedFile(target.absolutePath, displayName, target.length(), contentHash)
        }.getOrElse {
            SafeLog.w(TAG, "Import failed", it)
            target.delete()
            null
        }
    }

    /**
     * Copies [input] into [target], returning the SHA-256 of the bytes
     * copied when [expectedSize] is known and within
     * [IMPORT_HASH_LIMIT_BYTES] — the same bytes, read once. Larger or
     * unknown-size imports return null and hash later, in parallel
     * upload slots or while sealing parts.
     */
    private fun copyHashing(input: InputStream, target: File, expectedSize: Long?): String? {
        val accumulator = expectedSize
            ?.takeIf { it in 0..IMPORT_HASH_LIMIT_BYTES }
            ?.let { HashAccumulator() }
        target.outputStream().buffered().use { output ->
            input.copyTo(accumulator?.wrap(output) ?: output)
        }
        return accumulator?.result()
    }

    private fun newManagedTarget(displayName: String): File? {
        val directory = File(context.filesDir, LOCAL_COPY_DIR)
        if (!directory.exists() && !directory.mkdirs()) return null
        val existingNames = directory.list()?.toSet().orEmpty()
        val name = FileNameUtils.uniqueName(displayName) { it in existingNames }
        return File(directory, name)
    }

    override fun probe(reference: String): ImportedFile? {
        val direct = runCatching { File(reference) }.getOrNull()?.takeIf { it.isFile }
        if (direct != null) {
            return ImportedFile(
                reference,
                FileNameUtils.sanitize(direct.name),
                direct.length()
            )
        }
        val uri = runCatching { reference.toUri() }.getOrNull() ?: return null
        if (uri.scheme == ContentResolver.SCHEME_FILE) {
            val file = uri.path?.let(::File)?.takeIf { it.isFile } ?: return null
            return ImportedFile(reference, FileNameUtils.sanitize(file.name), file.length())
        }
        readablePath(uri)?.let { source ->
            return ImportedFile(
                reference,
                FileNameUtils.sanitize(source.name),
                source.length()
            )
        }
        val metadata = queryMetadata(uri) ?: return null
        if (metadata.second <= 0L) return null
        return ImportedFile(reference, FileNameUtils.sanitize(metadata.first), metadata.second)
    }

    override fun sha256(reference: String): String? {
        val direct = runCatching { File(reference) }.getOrNull()?.takeIf { it.isFile }
        if (direct != null) return Hashing.sha256(direct)
        val uri = runCatching { reference.toUri() }.getOrNull() ?: return null
        if (uri.scheme == ContentResolver.SCHEME_FILE) {
            val file = uri.path?.let(::File)?.takeIf { it.isFile } ?: return null
            return Hashing.sha256(file)
        }
        readablePath(uri)?.let { return Hashing.sha256(it) }
        return runCatching {
            context.contentResolver.openInputStream(uri)?.let { Hashing.sha256(it) }
        }.getOrNull()
    }

    override fun discard(imported: ImportedFile) {
        if (isManagedCopy(imported.path)) File(imported.path).delete()
    }

    override fun expand(reference: String): List<ImportSource> =
        expandDirectory(reference) ?: listOf(
            ImportSource(
                reference, "",
                // vc276: size at pick time for the pending
                // denominator (plain path, else provider size).
                sizeBytes = runCatching { File(reference) }
                    .getOrNull()?.takeIf { it.isFile }?.length()
                    ?: runCatching {
                        queryMetadata(reference.toUri())?.second
                    }.getOrNull() ?: 0L
            )
        )

    // Only old temporary imports are staged. New local-copies remain available until the user
    // explicitly removes them with Free up space.
    override fun isStaged(path: String): Boolean =
        File(path).parentFile == File(context.filesDir, LEGACY_IMPORT_DIR)

    override fun sweepOrphans(referencedPaths: Set<String>) {
        val legacyImports = File(context.filesDir, LEGACY_IMPORT_DIR).listFiles() ?: return
        legacyImports.filter { it.isFile && it.absolutePath !in referencedPaths }
            .forEach { orphan ->
                SafeLog.d(TAG, "Dropping a legacy staged import of ${orphan.length()} bytes")
                orphan.delete()
            }
    }

    private fun isManagedCopy(path: String): Boolean {
        val target = runCatching { File(path).canonicalFile }.getOrNull() ?: return false
        val root = runCatching {
            File(context.filesDir, LOCAL_COPY_DIR).canonicalFile
        }.getOrNull() ?: return false
        return target.toPath().startsWith(root.toPath())
    }

    private fun readablePath(uri: Uri): File? {
        val candidate = DocumentTreePaths.documentToFilePath(context, uri) ?: return null
        val file = File(candidate)
        return file.takeIf { it.isFile && it.canRead() && it.length() > 0 }
    }

    private fun queryMetadata(uri: Uri): Pair<String, Long>? =
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
            val name = if (nameIndex >= 0) cursor.getString(nameIndex) else null
            val size = if (sizeIndex >= 0) cursor.getLong(sizeIndex) else 0L
            (name ?: uri.lastPathSegment ?: "file") to size
        }

    companion object {
        private const val TAG = "FileImporter"
        private const val LOCAL_COPY_DIR = "local-copies"
        private const val LEGACY_IMPORT_DIR = "imports"
    }
}
