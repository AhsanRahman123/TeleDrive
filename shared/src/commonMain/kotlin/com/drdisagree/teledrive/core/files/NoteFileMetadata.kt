package com.drdisagree.teledrive.core.files

import com.drdisagree.teledrive.domain.model.FileCategory

/**
 * vc189 (Note 5): the stored mime type / category a note file must carry for
 * the name it is saved under. Extracted as a pure function so the saveNote
 * recompute is host-testable: [FileRepositoryImpl.saveNote] renames an
 * existing file to the `.md` name [com.drdisagree.teledrive.core.files.NoteStore]
 * produces, and the row must be re-typed for that name — a `.txt`-origin note
 * kept `text/plain` before this fix, so the viewer never took its markdown
 * branch and showed literal `**` forever.
 */
object NoteFileMetadata {

    fun mimeType(fileName: String): String = MimeTypes.fromFileName(fileName)

    fun category(fileName: String): FileCategory =
        FileCategory.fromMimeType(mimeType(fileName))
}
