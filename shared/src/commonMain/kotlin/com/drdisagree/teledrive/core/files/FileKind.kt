package com.drdisagree.teledrive.core.files

import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.domain.model.FileCategory

/**
 * vc235 browsing items 13/15/17/18: ONE kind vocabulary shared by the
 * thumbnail pill, the Files kind-filter chips, the non-viewable placeholder
 * and the viewer queue scope, so they can never disagree about what a file
 * is. [label] is the pill word (number first: "4 Video"), [pluralLabel] the
 * chip word with its count ("Videos 12"), [longLabel] the placeholder words
 * ("XAPK app package").
 *
 * Query mapping for the filter/queue: [categories] + [extensions] (any of,
 * case-insensitive, dotless) minus [excludeExtensions]. DOCUMENT excludes
 * pdf and OTHER excludes apk/xapk so chip counts never double-count a file.
 */
enum class FileKind(
    val label: String,
    val pluralLabel: String,
    val longLabel: String,
    val categories: List<FileCategory>,
    val extensions: List<String> = emptyList(),
    val excludeExtensions: List<String> = emptyList()
) {
    PHOTO("Photo", "Photos", "Photo", listOf(FileCategory.IMAGE)),
    VIDEO("Video", "Videos", "Video", listOf(FileCategory.VIDEO)),
    AUDIO("Audio", "Audio", "Audio", listOf(FileCategory.AUDIO)),
    PDF("PDF", "PDFs", "PDF document", listOf(FileCategory.DOCUMENT), listOf("pdf")),
    APK("APK", "APKs", "APK app package", emptyList(), listOf("apk")),
    XAPK("XAPK", "XAPKs", "XAPK app package", emptyList(), listOf("xapk")),
    ARCHIVE("Archive", "Archives", "Archive", listOf(FileCategory.ARCHIVE)),
    DOCUMENT(
        "Document", "Documents", "Document",
        listOf(FileCategory.DOCUMENT), emptyList(), listOf("pdf")
    ),
    OTHER(
        "File", "Other", "File",
        listOf(FileCategory.OTHER), emptyList(), listOf("apk", "xapk")
    );

    /** True when [file] belongs to this kind (the queue/filter predicate). */
    fun matches(file: DriveFile): Boolean = matches(file.name, file.mimeType, file.category)

    fun matches(name: String, mimeType: String, category: FileCategory): Boolean {
        val ext = extensionOf(name)
        if (ext != null && ext in excludeExtensions) return false
        if (extensions.isNotEmpty()) {
            if (ext != null && ext in extensions) return true
            // A PDF/APK whose name lost its extension still counts by mime.
            return when (this) {
                PDF -> MimeTypes.isPdf(mimeType)
                APK -> MimeTypes.isApk(mimeType, name)
                else -> false
            }
        }
        return category in categories
    }

    companion object {
        fun of(file: DriveFile): FileKind = of(file.name, file.mimeType, file.category)

        fun of(name: String, mimeType: String, category: FileCategory): FileKind {
            val ext = extensionOf(name)
            return when {
                ext == "xapk" -> XAPK
                ext == "apk" || MimeTypes.isApk(mimeType, name) -> APK
                ext == "pdf" || MimeTypes.isPdf(mimeType) -> PDF
                category == FileCategory.IMAGE || MimeTypes.isImage(mimeType) -> PHOTO
                category == FileCategory.VIDEO || MimeTypes.isVideo(mimeType) -> VIDEO
                category == FileCategory.AUDIO || MimeTypes.isAudio(mimeType) -> AUDIO
                category == FileCategory.ARCHIVE -> ARCHIVE
                category == FileCategory.DOCUMENT -> DOCUMENT
                else -> OTHER
            }
        }

        fun fromName(name: String?): FileKind? =
            name?.let { runCatching { valueOf(it) }.getOrNull() }

        /** Dotless lowercase extension, or null for ".hidden" / "name." / no dot. */
        fun extensionOf(name: String): String? {
            val base = name.substringAfterLast('/').substringAfterLast('\\').trim()
            val dot = base.lastIndexOf('.')
            if (dot <= 0 || dot == base.lastIndex) return null
            return base.substring(dot + 1).lowercase()
                .takeIf { it.length in 1..12 && it.all { c -> c.isLetterOrDigit() } }
        }

        /**
         * Placeholder headline for a non-viewable file (item 13): the kind in
         * words, with the archive flavour named ("ZIP archive", "7z archive")
         * and unknown kinds honest about their extension ("XYZ file").
         */
        fun placeholderTitle(name: String, mimeType: String, category: FileCategory): String {
            val kind = of(name, mimeType, category)
            val ext = extensionOf(name)
            return when {
                kind == ARCHIVE && ext != null -> "${ext.uppercase()} archive"
                kind == OTHER && ext != null -> "${ext.uppercase()} file"
                kind == OTHER -> "Unknown file"
                else -> kind.longLabel
            }
        }
    }
}

/** Kind counts for the Files chips (item 17), in chip order, zero kinds omitted. */
fun fileKindCounts(files: List<DriveFile>): List<Pair<FileKind, Int>> {
    val counts = files.groupingBy { FileKind.of(it) }.eachCount()
    return FileKind.entries.mapNotNull { kind ->
        counts[kind]?.takeIf { it > 0 }?.let { kind to it }
    }
}

/** vc235 items 14/18: where a thumbnail may come from — never the whole file. */
enum class ThumbnailSource {
    LOCAL_DECODE,
    TELEGRAM_THUMBNAIL,
    RANGED_REMOTE,
    NONE
}

/**
 * Cheap-source plan: local decode when a copy exists; Telegram's own
 * thumbnail / cached icon next (handled by the store); ranged head reads
 * only for remote video/audio frames and art; everything else keeps the
 * type placeholder rather than downloading for a picture.
 */
fun thumbnailPlan(
    kind: FileKind,
    hasLocalCopy: Boolean,
    hasRemoteCopy: Boolean,
    isEncrypted: Boolean
): ThumbnailSource = when {
    hasLocalCopy -> ThumbnailSource.LOCAL_DECODE
    !hasRemoteCopy || isEncrypted -> ThumbnailSource.NONE
    kind == FileKind.VIDEO || kind == FileKind.AUDIO -> ThumbnailSource.RANGED_REMOTE
    else -> ThumbnailSource.TELEGRAM_THUMBNAIL
}
